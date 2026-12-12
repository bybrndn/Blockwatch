package com.blockwatch.redeploy;

import com.blockwatch.Blockwatch;
import com.blockwatch.block.entity.ElytraLauncherBlockEntity;
import net.minecraft.network.chat.Component;
import com.blockwatch.registry.ModEntities;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The elytra on its way to a falling player. It shoots up out of its launcher, curves round and homes in on the
 * player (aiming a little ahead of where they're heading), catches them (they ride it for a moment while it puts
 * itself on their back, swapping out their chestplate), swoops them back up and lets go
 * into a glide. If the rescue falls through (they land first, die, leave...) it flies back to its launcher.
 * All of it runs on the server; the client just draws it. It ignores blocks: it's a drone, not a mob.
 */
public class ElytraDroneEntity extends Entity {
	public static final int PHASE_LAUNCH = 0;
	public static final int PHASE_CRUISE = 1;
	public static final int PHASE_CARRY = 2;
	public static final int PHASE_RETURN = 3;

	private static final EntityDataAccessor<Integer> PHASE = SynchedEntityData.defineId(ElytraDroneEntity.class, EntityDataSerializers.INT);

	/** Blocks per tick at full speed. */
	private static final double CRUISE_SPEED = 3.0;
	/** Over void, the player drifts down at this (blocks per tick); over ground, the fall speed adapts (see assist). */
	private static final double BRAKE_FALL = 0.1;
	/** Over ground, the fastest they're allowed to drift down even when there's plenty of time. */
	private static final double MAX_DRIFT = 0.25;
	private static final int LAUNCH_TICKS = 10;
	private static final int CARRY_TICKS = 24;
	/** Gives up and flies home after this long. */
	private static final int MAX_FLIGHT_TICKS = 600;
	private static final double GRAB_DISTANCE = 2.3;

	private @Nullable UUID target;
	private BlockPos home = BlockPos.ZERO;
	private ItemStack elytra = ItemStack.EMPTY;
	private int phaseTicks;
	private int totalTicks;
	private Vec3 heading = new Vec3(0.0, 0.0, 1.0);
	/** Where the player would land (or far below the world if it's void), kept up to date while it flies. */
	private double groundY = Double.NEGATIVE_INFINITY;

	public ElytraDroneEntity(EntityType<? extends ElytraDroneEntity> type, Level level) {
		super(type, level);
		this.noPhysics = true;
		this.setNoGravity(true);
	}

	/** An elytra shooting out of the launcher at home, for this player. */
	public static ElytraDroneEntity launch(ServerLevel level, BlockPos home, ItemStack elytra, ServerPlayer player, double groundY) {
		ElytraDroneEntity drone = new ElytraDroneEntity(ModEntities.ELYTRA_DRONE, level);
		drone.home = home.immutable();
		drone.elytra = elytra;
		drone.target = player.getUUID();
		drone.groundY = groundY;
		drone.setPos(home.getX() + 0.5, home.getY() + 0.8, home.getZ() + 0.5);
		drone.setDeltaMovement(0.0, 0.3, 0.0);
		drone.setXRot(-90.0F);
		level.addFreshEntity(drone);
		level.playSound(null, drone.getX(), drone.getY(), drone.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.BLOCKS, 2.0F, 0.8F);
		level.playSound(null, drone.getX(), drone.getY(), drone.getZ(), SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.BLOCKS, 1.5F, 0.7F);
		return drone;
	}

	public int phase() {
		return this.entityData.get(PHASE);
	}

	private void setPhase(int phase) {
		this.entityData.set(PHASE, phase);
		this.phaseTicks = 0;
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		builder.define(PHASE, PHASE_LAUNCH);
	}

	@Override
	protected void readAdditionalSaveData(ValueInput input) {
		this.target = input.read("target", UUIDUtil.CODEC).orElse(null);
		this.home = input.read("home", BlockPos.CODEC).orElse(BlockPos.ZERO);
		this.elytra = input.read("elytra", ItemStack.CODEC).orElse(ItemStack.EMPTY);
		this.totalTicks = input.getIntOr("total", 0);
		// After a reload the rescue is over: it just goes home.
		this.entityData.set(PHASE, PHASE_RETURN);
	}

	@Override
	protected void addAdditionalSaveData(ValueOutput output) {
		if (this.target != null) {
			output.store("target", UUIDUtil.CODEC, this.target);
		}
		output.store("home", BlockPos.CODEC, this.home);
		if (!this.elytra.isEmpty()) {
			output.store("elytra", ItemStack.CODEC, this.elytra);
		}
		output.putInt("total", this.totalTicks);
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		return false;
	}

	@Override
	public boolean isAttackable() {
		return false;
	}

	@Override
	public boolean isPushable() {
		return false;
	}

	@Override
	public boolean ignoreExplosion(net.minecraft.world.level.Explosion explosion) {
		return true;
	}

	@Override
	public void tick() {
		super.tick();
		if (!(this.level() instanceof ServerLevel server)) {
			return;
		}
		this.totalTicks++;
		this.phaseTicks++;
		int phase = this.phase();
		if (this.elytra.isEmpty() && phase != PHASE_CARRY) {
			this.discard();
			return;
		}
		switch (phase) {
			case PHASE_LAUNCH -> this.tickLaunch(server);
			case PHASE_CRUISE -> this.tickCruise(server);
			case PHASE_CARRY -> this.tickCarry(server);
			default -> this.tickReturn(server);
		}
	}

	// ---- Phases ----

	private void tickLaunch(ServerLevel server) {
		ServerPlayer player = this.targetPlayer(server);
		if (player != null) {
			this.assist(player);
		}
		this.setDeltaMovement(0.0, Math.min(2.2, 0.4 + 0.2 * this.phaseTicks), 0.0);
		this.step();
		this.exhaust(server, 3);
		if (this.phaseTicks >= LAUNCH_TICKS) {
			this.setPhase(PHASE_CRUISE);
		}
	}

	private void tickCruise(ServerLevel server) {
		ServerPlayer player = this.targetPlayer(server);
		if (player == null || !needsRescue(player) || this.totalTicks > MAX_FLIGHT_TICKS) {
			this.abort(player, player == null ? "player gone" : this.totalTicks > MAX_FLIGHT_TICKS ? "took too long" : "player landed, flying or in water");
			return;
		}
		this.assist(player);
		Vec3 aim = player.position().add(0.0, 0.6, 0.0);
		Vec3 here = this.position();
		double dist = here.distanceTo(aim);
		Vec3 playerMotion = player.getKnownMovement();
		double current = Math.max(0.6, this.getDeltaMovement().length());
		// Aim where they'll be by the time it gets there.
		Vec3 lead = playerMotion.scale(Math.min(12.0, dist / current) * 0.7);
		Vec3 to = aim.add(lead).subtract(here);
		double wanted = Math.min(CRUISE_SPEED, Math.max(0.5 + playerMotion.length(), dist * 0.35));
		Vec3 desired = to.lengthSqr() < 1.0E-4 ? Vec3.ZERO : to.normalize().scale(wanted);
		this.setDeltaMovement(this.getDeltaMovement().lerp(desired, 0.16));
		this.step();
		this.exhaust(server, 2);
		if (this.totalTicks % 8 == 0) {
			server.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.ELYTRA_FLYING, SoundSource.NEUTRAL, 1.6F, 1.3F);
		}
		if (this.position().distanceTo(player.position().add(0.0, 0.9, 0.0)) < GRAB_DISTANCE) {
			this.grab(server, player);
		}
	}

	/** Catches the player: puts the elytra on them (their chestplate goes to the inventory) and carries them. */
	private void grab(ServerLevel server, ServerPlayer player) {
		ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST).copy();
		player.setItemSlot(EquipmentSlot.CHEST, this.elytra);
		this.elytra = ItemStack.EMPTY;
		if (!chest.isEmpty() && !player.getInventory().add(chest)) {
			player.spawnAtLocation(server, chest);
		}
		player.resetFallDistance();
		// It's got them: the soft falling ends, the tracker is used up, and landing is safe for a few seconds.
		player.removeEffect(MobEffects.SLOW_FALLING);
		ElytraRedeploy.rescued(player);
		ElytraRedeploy.protectFromFall(player, 160);
		Blockwatch.LOGGER.info("Elytra redeploy: elytra reached {} after {} ticks", player.getName().getString(), this.totalTicks);

		Vec3 flat = new Vec3(this.getDeltaMovement().x, 0.0, this.getDeltaMovement().z);
		if (flat.lengthSqr() < 0.04) {
			Vec3 look = player.getLookAngle();
			flat = new Vec3(look.x, 0.0, look.z);
		}
		this.heading = flat.lengthSqr() < 1.0E-4 ? new Vec3(0.0, 0.0, 1.0) : flat.normalize();

		server.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ARMOR_EQUIP_ELYTRA.value(), SoundSource.PLAYERS, 1.4F, 1.0F);
		server.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.PLAYERS, 1.2F, 1.4F);
		server.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.0, player.getZ(), 24, 0.4, 0.6, 0.4, 0.12);
		server.sendParticles(ParticleTypes.FIREWORK, player.getX(), player.getY() + 1.0, player.getZ(), 20, 0.3, 0.5, 0.3, 0.15);

		// It carries them for a moment; if riding somehow fails it lets go straight away.
		if (player.startRiding(this, true, false)) {
			this.setPhase(PHASE_CARRY);
		} else {
			this.release(server, player);
		}
	}

	private void tickCarry(ServerLevel server) {
		ServerPlayer player = this.targetPlayer(server);
		if (player == null || !this.getPassengers().contains(player)) {
			// They hopped off (or left): let go now.
			this.release(server, player);
			return;
		}
		player.resetFallDistance();
		double t = Math.min(1.0, this.phaseTicks / (double) CARRY_TICKS);
		// Level out at their speed, then pull up into a swoop.
		this.setDeltaMovement(this.heading.x * 1.1, -0.05 + 0.95 * t * t, this.heading.z * 1.1);
		this.step();
		this.exhaust(server, 3);
		if (this.phaseTicks >= CARRY_TICKS) {
			this.release(server, player);
		}
	}

	/** Lets go: they are gliding, carried up and away by the swoop. The drone's job is done. */
	private void release(ServerLevel server, @Nullable ServerPlayer player) {
		if (player != null) {
			player.stopRiding();
			// Carries on the way the swoop was going (up and forward), then it's the elytra's own glide: no extra boost.
			player.setDeltaMovement(this.heading.x * 1.1, 0.8, this.heading.z * 1.1);
			player.syncVelocity = true;
			player.resetFallDistance();
			if (!player.tryToStartFallFlying()) {
				player.startFallFlying();
			}
			ElytraRedeploy.scheduleGlideCheck(player);
			server.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS, 1.6F, 1.0F);
			server.sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 0.5, player.getZ(), 12, 0.3, 0.2, 0.3, 0.05);
		}
		this.discard();
	}

	private void tickReturn(ServerLevel server) {
		Vec3 to = Vec3.atCenterOf(this.home).add(0.0, 0.6, 0.0).subtract(this.position());
		double dist = to.length();
		if (dist < 1.4 || this.phaseTicks > 400) {
			this.arriveHome(server);
			return;
		}
		Vec3 desired = to.normalize().scale(Math.min(1.8, Math.max(0.4, dist * 0.3)));
		this.setDeltaMovement(this.getDeltaMovement().lerp(desired, 0.15));
		this.step();
		this.exhaust(server, 1);
	}

	/** Back at the launcher: it goes back in (or drops here if the launcher is gone or full). */
	private void arriveHome(ServerLevel server) {
		ItemStack stack = this.elytra;
		this.elytra = ItemStack.EMPTY;
		if (!stack.isEmpty()) {
			if (server.isLoaded(this.home) && server.getBlockEntity(this.home) instanceof ElytraLauncherBlockEntity launcher && launcher.returnElytra(stack)) {
				server.playSound(null, this.home, SoundEvents.ARMOR_EQUIP_ELYTRA.value(), SoundSource.BLOCKS, 0.9F, 1.0F);
			} else {
				this.spawnAtLocation(server, stack);
			}
		}
		this.discard();
	}

	@Override
	public void remove(Entity.RemovalReason reason) {
		// If it's removed with the elytra still on board (unloaded, killed), the elytra isn't lost.
		if (!this.level().isClientSide() && !this.elytra.isEmpty() && reason == Entity.RemovalReason.KILLED && this.level() instanceof ServerLevel server) {
			this.spawnAtLocation(server, this.elytra);
			this.elytra = ItemStack.EMPTY;
		}
		super.remove(reason);
	}

	// ---- Helpers ----

	private @Nullable ServerPlayer targetPlayer(ServerLevel server) {
		if (this.target == null) {
			return null;
		}
		ServerPlayer player = server.getServer().getPlayerList().getPlayer(this.target);
		return player != null && player.level() == server && player.isAlive() && !player.hasDisconnected() ? player : null;
	}

	/** Still worth rescuing: in the air, not already gliding, not flying in creative. */
	private static boolean needsRescue(ServerPlayer player) {
		return !player.onGround() && !player.isInWater() && !player.isInLava() && !player.isFallFlying()
			&& !player.getAbilities().flying && !player.isSpectator();
	}

	/**
	 * While the elytra is on its way: no fall damage, sideways drift killed, and the drop held to what the time allows.
	 * Over ground, they may only fall as fast as keeps them off the ground until the elytra's estimated arrival (down
	 * to a hover when it's close to the ground), so a rescue is never lost to the clock. Over void they drift down at a
	 * fixed gentle speed, and are held up well before the depth where the void hurts.
	 */
	private void assist(ServerPlayer player) {
		if (this.totalTicks % 5 == 0) {
			player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 20, 0, false, false, false));
		}
		if (this.totalTicks % 4 == 0) {
			this.groundY = ElytraRedeploy.groundBelow(player);
		}
		double minY = player.level().getMinY();
		double limit;
		if (this.groundY < minY) {
			// Void below: the default drift, but never down to where the void hurts: hover, then lift.
			limit = BRAKE_FALL;
			if (player.getY() < minY + 4.0) {
				limit = player.getY() < minY ? -0.3 : 0.0;
			}
		} else {
			double room = player.getY() - this.groundY - 1.5;
			limit = Mth.clamp(room * 0.7 / this.arrivalTicks(player), 0.0, MAX_DRIFT);
		}
		Vec3 v = player.getKnownMovement();
		double vy = Math.max(v.y, -limit);
		if (vy > v.y + 1.0E-6 || v.x * v.x + v.z * v.z > 0.01) {
			Vec3 braked = new Vec3(v.x * 0.85, vy, v.z * 0.85);
			player.setDeltaMovement(braked);
			player.setKnownMovement(braked);
			player.syncVelocity = true;
		}
		player.resetFallDistance();
	}

	/** A cautious estimate of how many ticks until it has hold of them (never less than one). */
	private double arrivalTicks(ServerPlayer player) {
		double travel = this.position().distanceTo(player.position()) / CRUISE_SPEED * 1.5;
		double launch = this.phase() == PHASE_LAUNCH ? (LAUNCH_TICKS - this.phaseTicks) + 6.0 : 0.0;
		return Math.max(1.0, travel + launch + 8.0);
	}

	/** The rescue didn't work out: the tracker is given back and the elytra goes home. */
	private void abort(@Nullable ServerPlayer player, String reason) {
		Blockwatch.LOGGER.info("Elytra redeploy: elytra gave up ({}) after {} ticks", reason, this.totalTicks);
		if (player != null) {
			ElytraRedeploy.failed(player);
			player.sendOverlayMessage(Component.translatable("message.blockwatch.redeploy_missed"));
		}
		this.setPhase(PHASE_RETURN);
	}

	/** Moves by its velocity, ignoring blocks, and turns to face where it's heading. */
	private void step() {
		Vec3 velocity = this.getDeltaMovement();
		this.setPos(this.position().add(velocity));
		double length = velocity.length();
		if (length > 1.0E-3) {
			this.setYRot((float) (Mth.atan2(-velocity.x, velocity.z) * Mth.RAD_TO_DEG));
			this.setXRot((float) -(Math.asin(Mth.clamp(velocity.y / length, -1.0, 1.0)) * Mth.RAD_TO_DEG));
		}
	}

	/** Smoke and sparks out of its back. */
	private void exhaust(ServerLevel server, int amount) {
		Vec3 velocity = this.getDeltaMovement();
		Vec3 back = velocity.lengthSqr() < 1.0E-4 ? Vec3.ZERO : velocity.normalize().scale(-0.9);
		double x = this.getX() + back.x;
		double y = this.getY() + 0.2 + back.y;
		double z = this.getZ() + back.z;
		server.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, y, z, amount, 0.08, 0.08, 0.08, 0.01);
		server.sendParticles(ParticleTypes.FIREWORK, x, y, z, 1, 0.05, 0.05, 0.05, 0.03);
		if (this.totalTicks % 2 == 0) {
			server.sendParticles(ParticleTypes.FLAME, x, y, z, 1, 0.05, 0.05, 0.05, 0.02);
		}
	}
}
