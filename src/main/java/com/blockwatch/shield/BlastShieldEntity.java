package com.blockwatch.shield;

import com.blockwatch.ClientHooks;
import com.blockwatch.block.ShieldBarrierBlock;
import com.blockwatch.registry.ModBlocks;
import com.blockwatch.registry.ModEntities;
import com.blockwatch.registry.ModItems;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * A blast shield hung on a door or window. It's an entity (like an item frame), so it shares the opening's blocks
 * instead of needing a block of its own. Its shutter comes down out of the block above the opening to the sill, flat
 * against the panes or door, and goes back up out of sight. Its (invisible) box, for hitting and linking it, is
 * the top few pixels of the opening. TOP is the opening's top block; FACING is the side
 * the shutter is on. Shields side by side, same facing, same height and design, join into one wide shutter.
 *
 * Motion is worked out from game time on both sides: from one position to another (0 = up, 1 = down), starting at a
 * game time, over some ticks. Closing falls and bounces once; then any open gaps become solid. Opening clears the
 * gaps first, then hauls it up.
 */
public class BlastShieldEntity extends Entity {
	public static final int MAX_DROP = 8;
	public static final int GROUP_MAX = 16;
	/** Most shields moved together through corners. */
	public static final int CONNECTED_MAX = 48;
	/** Where the shutter sits when nothing in the opening sets it: flush with the wall face. */
	public static final int DEFAULT_INNER = 12;
	/** Height of the clickable box at the top of the opening, in pixels. */
	public static final float HOUSING = 4.0F;
	private static final float LAND_AT = 0.82F;

	private static final EntityDataAccessor<BlockPos> TOP = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.BLOCK_POS);
	private static final EntityDataAccessor<Direction> FACING = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.DIRECTION);
	private static final EntityDataAccessor<Integer> DESIGN = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Float> FROM = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Float> TO = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Long> START = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.LONG);
	private static final EntityDataAccessor<Integer> DURATION = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Integer> DROP = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Integer> INNER = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.INT);
	/** Damage taken while closed (cutting, blasts). Cleared once it's fully open again. */
	private static final EntityDataAccessor<Float> DAMAGE = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.FLOAT);
	/** Breached: forced open and jammed until this game time. */
	private static final EntityDataAccessor<Long> BREACHED_UNTIL = SynchedEntityData.defineId(BlastShieldEntity.class, EntityDataSerializers.LONG);
	/** How long a breached shutter stays jammed open, in ticks. */
	public static final int BREACH_TICKS = 600;

	/** Server bookkeeping for the current motion. */
	private boolean started = true;
	private boolean impacted = true;
	private boolean finished = true;
	private final List<BlockPos> barriers = new ArrayList<>();
	private final List<BlockPos> guarded = new ArrayList<>();
	private boolean registered;

	public BlastShieldEntity(EntityType<? extends BlastShieldEntity> type, Level level) {
		super(type, level);
		this.noPhysics = true;
		this.setNoGravity(true);
	}

	/** A new shield on the opening whose top block is top, shutter on the facing side. */
	public static BlastShieldEntity create(Level level, BlockPos top, Direction facing, ShieldDesign design) {
		BlastShieldEntity shield = new BlastShieldEntity(ModEntities.BLAST_SHIELD, level);
		shield.entityData.set(TOP, top.immutable());
		shield.entityData.set(FACING, facing);
		shield.entityData.set(DESIGN, design.ordinal());
		int[] measured = shield.measure();
		shield.entityData.set(DROP, measured[0]);
		shield.entityData.set(INNER, measured[1] < 0 ? DEFAULT_INNER : Mth.clamp(measured[1], 0, 16));
		shield.placeAtTop();
		return shield;
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		builder.define(TOP, BlockPos.ZERO);
		builder.define(FACING, Direction.NORTH);
		builder.define(DESIGN, 0);
		builder.define(FROM, 0.0F);
		builder.define(TO, 0.0F);
		builder.define(START, 0L);
		builder.define(DURATION, 0);
		builder.define(DROP, 1);
		builder.define(INNER, DEFAULT_INNER);
		builder.define(DAMAGE, 0.0F);
		builder.define(BREACHED_UNTIL, 0L);
	}

	@Override
	public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
		super.onSyncedDataUpdated(accessor);
		if (TOP.equals(accessor) || FACING.equals(accessor) || INNER.equals(accessor) || TO.equals(accessor) || DROP.equals(accessor)) {
			this.placeAtTop();
		}
	}

	// ---- Accessors ----

	public BlockPos top() {
		return this.entityData.get(TOP);
	}

	public Direction facing() {
		return this.entityData.get(FACING);
	}

	public ShieldDesign design() {
		ShieldDesign[] designs = ShieldDesign.values();
		return designs[Mth.clamp(this.entityData.get(DESIGN), 0, designs.length - 1)];
	}

	public int drop() {
		return this.entityData.get(DROP);
	}

	public int inner() {
		return this.entityData.get(INNER);
	}

	/** True while it's closed or on its way down. */
	public boolean isClosing() {
		return this.entityData.get(TO) >= 1.0F;
	}

	public boolean isFullyOpen() {
		return !this.isClosing() && this.progress(this.level().getGameTime()) <= 0.0F;
	}

	/** 0 = fully up, 1 = fully down, at a game time (with partial ticks). */
	public float progress(double time) {
		float from = this.entityData.get(FROM);
		float to = this.entityData.get(TO);
		int duration = this.entityData.get(DURATION);
		if (duration <= 0) {
			return to;
		}
		double t = (time - this.entityData.get(START)) / duration;
		if (t <= 0.0) {
			return from;
		}
		if (t >= 1.0) {
			return to;
		}
		if (this.design().segmented) {
			// Each panel has its own slide (see ShieldDesign.panelSlide); the shutter's progress runs steadily.
			return from + (to - from) * (float) t;
		}
		return from + (to - from) * curve((float) t, to > from);
	}

	public int duration() {
		return this.entityData.get(DURATION);
	}

	/** The game time the current (or last) move ends. */
	public long moveEnd() {
		return this.entityData.get(START) + this.entityData.get(DURATION);
	}

	/** Closing falls under gravity and bounces once on landing; opening is a steady haul that eases at both ends. */
	private static float curve(float t, boolean closing) {
		if (closing) {
			if (t < LAND_AT) {
				float f = t / LAND_AT;
				return f * f;
			}
			return 1.0F - 0.05F * Mth.sin(Mth.PI * (t - LAND_AT) / (1.0F - LAND_AT));
		}
		return t * t * (3.0F - 2.0F * t);
	}

	// ---- Position and shape ----

	/** The entity sits at the top block's centre; its box is a slim strip at the top of the opening, to click. */
	private void placeAtTop() {
		BlockPos top = this.top();
		this.setPosRaw(top.getX() + 0.5, top.getY(), top.getZ() + 0.5);
		this.setBoundingBox(this.housingBox());
	}

	@Override
	protected AABB makeBoundingBox(Vec3 position) {
		return this.housingBox();
	}

	/**
	 * Up: a slim strip at the top of the opening (to hit or link it). Closed or moving: the whole shutter, so it's
	 * what you hit, and nothing behind it can be reached through it.
	 */
	private AABB housingBox() {
		BlockPos top = this.top();
		Direction facing = this.facing();
		double inner = (this.inner() - 0.5) / 16.0;
		double outer = (this.inner() + this.design().thickness + 1.5) / 16.0;
		boolean down = this.isClosing() || this.progress(this.level().getGameTime()) > 0.0F;
		double y0 = down ? top.getY() - Math.max(1, this.drop()) + 1.0 : top.getY() + (16.0 - HOUSING) / 16.0;
		double y1 = top.getY() + 1.0;
		// From the wall side (the back of the block, opposite FACING) out.
		double a = facing.getAxisDirection() == Direction.AxisDirection.POSITIVE ? inner : 1.0 - outer;
		double b = facing.getAxisDirection() == Direction.AxisDirection.POSITIVE ? outer : 1.0 - inner;
		if (facing.getAxis() == Direction.Axis.Z) {
			return new AABB(top.getX(), y0, top.getZ() + a, top.getX() + 1.0, y1, top.getZ() + b);
		}
		return new AABB(top.getX() + a, y0, top.getZ(), top.getX() + b, y1, top.getZ() + 1.0);
	}

	/** The whole column the shutter can cover, for drawing it even when the housing is off-screen. */
	public AABB columnBox() {
		BlockPos top = this.top();
		int drop = Math.max(1, Math.max(this.drop(), this.measure()[0]));
		return new AABB(top.getX(), top.getY() - drop + 1, top.getZ(), top.getX() + 1.0, top.getY() + 1.0, top.getZ() + 1.0);
	}

	@Override
	public void setPos(double x, double y, double z) {
		// It never moves off its opening.
		this.placeAtTop();
	}

	@Override
	public void move(net.minecraft.world.entity.MoverType type, Vec3 delta) {
	}

	/**
	 * Down or moving, the shutter is what you hit. Up, it's invisible, so it only gets in the way of your clicks
	 * (at the top of the window) while you're holding a linker or a shield: then you can link it or take it down.
	 */
	@Override
	public boolean isPickable() {
		if (!this.isFullyOpen() || !this.level().isClientSide()) {
			return true;
		}
		return ClientHooks.shieldToolHeld();
	}

	@Override
	public boolean isAttackable() {
		return true;
	}

	@Override
	public boolean ignoreExplosion(Explosion explosion) {
		// A closed shutter takes the blast (and the blocks behind it are spared); an open one is out of the way.
		return !this.isClosing() || !this.started || !com.blockwatch.BlockwatchServerConfig.get().explosionsDamageShields;
	}

	@Override
	public boolean isPushable() {
		return false;
	}

	@Override
	public ItemStack getPickResult() {
		return new ItemStack(ModItems.blastShield(this.design()));
	}

	// ---- Breaking and interacting ----

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		if (source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)) {
			if (this.isClosing() && com.blockwatch.BlockwatchServerConfig.get().explosionsDamageShields) {
				this.damage(level, amount * 2.0F, null);
				return true;
			}
			return false;
		}
		if (!(source.getEntity() instanceof Player player)) {
			return false;
		}
		if (!this.isFullyOpen()) {
			player.sendOverlayMessage(Component.translatable(this.isClosing() ? "message.blockwatch.shield_tough" : "message.blockwatch.shield_busy"));
			return false;
		}
		this.breakOff(level, !player.getAbilities().instabuild);
		return true;
	}

	/** Comes off the opening: drops its item (unless told not to) and tidies up. */
	public void breakOff(ServerLevel level, boolean drop) {
		if (this.isRemoved()) {
			return;
		}
		level.playSound(null, this.top(), SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.8F, 0.7F);
		if (drop) {
			this.spawnAtLocation(level, new ItemStack(ModItems.blastShield(this.design())));
		}
		this.discard();
	}

	@Override
	public InteractionResult interact(Player player, InteractionHand hand, Vec3 location) {
		ItemStack stack = player.getItemInHand(hand);
		if (stack.getItem() instanceof com.blockwatch.item.BreachCutterItem && this.isClosing()) {
			player.startUsingItem(hand);
			return InteractionResult.CONSUME;
		}
		if (stack.getItem() instanceof com.blockwatch.item.CameraLinkerItem) {
			if (this.level() instanceof ServerLevel) {
				com.blockwatch.item.CameraLinkerItem.linkShield(this.level(), this, player, stack);
			}
			return InteractionResult.SUCCESS;
		}
		return InteractionResult.PASS;
	}

	@Override
	public void remove(Entity.RemovalReason reason) {
		if (!this.level().isClientSide()) {
			if (reason.shouldDestroy()) {
				this.removeBarriers(this.level());
			}
			this.unguard(this.level(), reason.shouldDestroy());
		}
		super.remove(reason);
	}

	// ---- Moving ----

	/** Server: begin moving up or down at startTick, carrying on smoothly from wherever it is now. */
	public void startMove(boolean close, long startTick, int drop, int inner) {
		if (close && this.isBreached()) {
			return;
		}
		float now = this.progress(this.level().getGameTime());
		float target = close ? 1.0F : 0.0F;
		if (target == this.entityData.get(TO) && this.finished) {
			return;
		}
		int full = (close ? this.design().closeTicks : this.design().openTicks) + this.design().perPanelTicks * Math.max(1, close ? drop : this.drop());
		this.entityData.set(FROM, now);
		this.entityData.set(TO, target);
		this.entityData.set(START, startTick);
		this.entityData.set(DURATION, Math.max(6, Math.round(full * Math.max(0.25F, Math.abs(target - now)))));
		if (close) {
			this.entityData.set(DROP, drop);
			this.entityData.set(INNER, inner);
		}
		this.started = false;
		this.finished = false;
		this.impacted = !close;
		// Segmented: panels that are already home (closing again from part way) don't land twice.
		this.landedPanels = 0;
		if (close && this.design().segmented) {
			int panels = this.design().panels(drop);
			while (this.landedPanels < panels && ShieldDesign.panelLocksAt(this.landedPanels, panels) <= now) {
				this.landedPanels++;
			}
		}
	}

	/** Segmented designs: how many panels have hit home in the current close. */
	private int landedPanels;

	@Override
	public void tick() {
		super.tick();
		// The box follows the shutter (up: a strip at the top; down or moving: the whole shutter).
		AABB box = this.housingBox();
		if (!box.equals(this.getBoundingBox())) {
			this.setBoundingBox(box);
		}
		if (!(this.level() instanceof ServerLevel level)) {
			return;
		}
		if (!this.registered && !this.guarded.isEmpty()) {
			ShieldProtection.add(level, this.guarded);
			this.registered = true;
		}
		long now = level.getGameTime();
		long start = this.entityData.get(START);
		int duration = this.entityData.get(DURATION);
		if (!this.started && now >= start) {
			this.started = true;
			this.onStart(level);
		}
		if (this.design().segmented) {
			if (this.started && this.isClosing() && !this.impacted) {
				float p = this.progress(now);
				int n = this.design().panels(Math.max(1, this.drop()));
				while (this.landedPanels < n && p >= ShieldDesign.panelLocksAt(this.landedPanels, n)) {
					this.onPanelLand(level, this.landedPanels, n);
					this.landedPanels++;
				}
				if (this.landedPanels >= n) {
					this.impacted = true;
				}
			}
		} else if (this.started && !this.impacted && now >= start + (long) Math.floor(duration * LAND_AT)) {
			this.impacted = true;
			this.onImpact(level);
		}
		if (this.started && !this.finished && now >= start + duration) {
			this.finished = true;
			this.onFinish(level);
		}
		// Closed: a pane or door broken from inside leaves a hole; the shutter still stops anyone getting through.
		if (this.finished && this.isClosing() && this.tickCount % 10 == 0) {
			BlockState barrier = ModBlocks.SHIELD_BARRIER.defaultBlockState()
				.setValue(HorizontalDirectionalBlock.FACING, this.facing())
				.setValue(ShieldBarrierBlock.INNER, Mth.clamp(this.inner(), 0, 12));
			for (int i = 0; i < this.drop(); i++) {
				BlockPos cell = this.top().below(i);
				if (level.getBlockState(cell).isAir()) {
					level.setBlock(cell, barrier, 3);
					this.barriers.add(cell.immutable());
				}
			}
		}
		// Breached: the jammed housing spits sparks now and then.
		if (this.isBreached() && this.tickCount % 12 == 0) {
			double out = (this.inner() + this.design().thickness) / 16.0 - 0.5;
			Direction facing = this.facing();
			level.sendParticles(ParticleTypes.ELECTRIC_SPARK, this.top().getX() + 0.5 + facing.getStepX() * out, this.top().getY() + 0.9,
				this.top().getZ() + 0.5 + facing.getStepZ() * out, 3, 0.3, 0.05, 0.3, 0.05);
		}
		// Nothing left to hang on (something solid put in the opening, or the panes or door gone with nothing
		// solid above) while it's up: it falls off.
		if (this.tickCount % 20 == 0 && this.isFullyOpen()) {
			BlockState state = level.getBlockState(this.top());
			boolean hanging = state.isAir() ? underLintel(level, this.top()) : passable(level, this.top(), state, this.facing());
			if (!hanging) {
				this.breakOff(level, true);
			}
		}
	}

	private void onStart(ServerLevel level) {
		BlockPos top = this.top();
		if (this.isClosing()) {
			// Shut anything that opens in the way, and lock it (and the panes) until the shutter is back up.
			this.unguard(level, true);
			for (int i = 0; i < this.drop(); i++) {
				BlockPos cell = top.below(i);
				BlockState state = level.getBlockState(cell);
				if (state.getBlock() instanceof DoorBlock door) {
					if (door.isOpen(state)) {
						door.setOpen(null, level, state, cell, false);
					}
				} else if ((state.getBlock() instanceof TrapDoorBlock || state.getBlock() instanceof FenceGateBlock) && state.getValue(BlockStateProperties.OPEN)) {
					level.setBlock(cell, state.setValue(BlockStateProperties.OPEN, false), 3);
				}
				if (!state.isAir()) {
					this.guarded.add(cell.immutable());
				}
			}
			// Reaching over into a corner cell: that cell's pane is behind this shutter too.
			for (Direction side : new Direction[] {this.facing().getClockWise(), this.facing().getCounterClockWise()}) {
				Corner corner = this.corner(side);
				if (corner != null && corner.offset() == 16) {
					for (int i = 0; i < this.drop(); i++) {
						BlockPos cell = top.relative(side).below(i);
						if (!level.getBlockState(cell).isAir() && !this.guarded.contains(cell)) {
							this.guarded.add(cell.immutable());
						}
					}
				}
			}
			ShieldProtection.add(level, this.guarded);
			this.registered = true;
			if (this.soundLeader()) {
				level.playSound(null, top, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.7F, 0.55F);
				level.playSound(null, top, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 0.6F, 0.6F);
			}
		} else {
			this.removeBarriers(level);
			this.unguard(level, true);
			if (this.soundLeader()) {
				level.playSound(null, top, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.7F, 0.5F);
				level.playSound(null, top, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 0.6F, 0.6F);
			}
		}
	}

	/** Dust and campfire smoke along the bottom edge, and the heavy thud, right as it hits. */
	private void onImpact(ServerLevel level) {
		if (this.drop() <= 0) {
			return;
		}
		BlockPos bottom = this.top().below(this.drop() - 1);
		Direction facing = this.facing();
		Direction across = facing.getCounterClockWise();
		// Puffed out from under the bottom edge: most out the front, some out the back, fanning along the shutter.
		double front = (this.inner() + this.design().thickness) / 16.0 - 0.5 + 0.04;
		double back = this.inner() / 16.0 - 0.5 - 0.04;
		double cx = bottom.getX() + 0.5;
		double cz = bottom.getZ() + 0.5;
		double y = bottom.getY() + 0.06;
		var random = level.getRandom();
		BlockParticleOption dust = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState());
		for (int i = 0; i < 18; i++) {
			int way = i % 3 == 2 ? -1 : 1;
			double out = way > 0 ? front : back;
			double along = (random.nextDouble() - 0.5) * 0.9;
			double px = cx + facing.getStepX() * out + across.getStepX() * along;
			double pz = cz + facing.getStepZ() * out + across.getStepZ() * along;
			double push = 0.6 + random.nextDouble() * 0.5;
			double fan = (random.nextDouble() - 0.5) * 0.7;
			double vx = facing.getStepX() * way * push + across.getStepX() * fan;
			double vz = facing.getStepZ() * way * push + across.getStepZ() * fan;
			if (i < 10) {
				level.sendParticles(dust, px, y, pz, 0, vx, 0.15, vz, 0.18);
			} else {
				level.sendParticles(ParticleTypes.POOF, px, y + 0.05, pz, 0, vx, 0.05, vz, 0.11);
			}
		}
		for (int i = 0; i < 4; i++) {
			int way = i == 3 ? -1 : 1;
			double out = way > 0 ? front : back;
			double along = (random.nextDouble() - 0.5) * 0.8;
			double px = cx + facing.getStepX() * out + across.getStepX() * along;
			double pz = cz + facing.getStepZ() * out + across.getStepZ() * along;
			// Velocity given straight (count 0, speed 1): a gentle nudge off the edge, then it drifts up. Campfire smoke
			// lives a long time, so even a small push carries it a long way.
			level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, px, y + 0.1, pz, 0, facing.getStepX() * way * 0.008, 0.02,
				facing.getStepZ() * way * 0.008, 1.0);
		}
		if (this.soundLeader()) {
			level.playSound(null, bottom, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.35F, 0.5F);
			level.playSound(null, bottom, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.9F, 0.5F);
		}
	}

	/**
	 * A Sentinel panel locking into place. The last (bottom) one meets the sill with dust and smoke like a full
	 * shutter; the ones above lock with a clank and a few sparks along their bottom seam.
	 */
	private void onPanelLand(ServerLevel level, int k, int n) {
		if (k >= n - 1) {
			this.onImpact(level);
			return;
		}
		// Panel k's bottom edge, in blocks below the top of the opening.
		double below = (k + 1) * this.design().panelHeight(this.drop()) / 16.0;
		BlockPos cell = this.top().below((int) Math.floor(below - 0.001));
		Direction facing = this.facing();
		Direction across = facing.getCounterClockWise();
		double out = (this.inner() + this.design().thickness) / 16.0 - 0.5;
		double x = cell.getX() + 0.5 + facing.getStepX() * out;
		double y = this.top().getY() + 1.0 - below + 0.02;
		double z = cell.getZ() + 0.5 + facing.getStepZ() * out;
		double spreadX = Math.abs(across.getStepX()) * 0.45 + 0.02;
		double spreadZ = Math.abs(across.getStepZ()) * 0.45 + 0.02;
		level.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y, z, 5, spreadX, 0.02, spreadZ, 0.04);
		if (this.soundLeader()) {
			level.playSound(null, cell, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.45F, 1.1F + 0.05F * (k % 4));
			level.playSound(null, cell, SoundEvents.NETHERITE_BLOCK_PLACE, SoundSource.BLOCKS, 0.6F, 0.7F);
		}
	}

	/** Settled after its bounce: the open gaps become solid. */
	private void onFinish(ServerLevel level) {
		if (!this.isClosing()) {
			// Back up: patched up again.
			this.entityData.set(DAMAGE, 0.0F);
			return;
		}
		BlockState barrier = ModBlocks.SHIELD_BARRIER.defaultBlockState()
			.setValue(HorizontalDirectionalBlock.FACING, this.facing())
			.setValue(ShieldBarrierBlock.INNER, Mth.clamp(this.inner(), 0, 12));
		for (int i = 0; i < this.drop(); i++) {
			BlockPos cell = this.top().below(i);
			if (level.getBlockState(cell).isAir()) {
				level.setBlock(cell, barrier, 3);
				this.barriers.add(cell.immutable());
			}
		}
	}

	private void removeBarriers(Level level) {
		for (BlockPos cell : this.barriers) {
			if (level.getBlockState(cell).getBlock() instanceof ShieldBarrierBlock) {
				level.setBlock(cell, Blocks.AIR.defaultBlockState(), 3);
			}
		}
		this.barriers.clear();
	}

	/** Stops protecting the column; forget it too when the shield goes for good (not on a chunk unload). */
	private void unguard(Level level, boolean forget) {
		if (this.registered) {
			ShieldProtection.remove(level, this.guarded);
			this.registered = false;
		}
		if (forget) {
			this.guarded.clear();
		}
	}

	/** One shield per row makes the sounds (the end on its clockwise side), so a wide shutter isn't deafening. */
	private boolean soundLeader() {
		return at(this.level(), this.top().relative(this.facing().getClockWise()), this.facing(), this.design()) == null;
	}

	// ---- Measuring the opening ----

	/**
	 * Whether the shutter can pass down through a block: anything that leaves the front 4 pixels free, or anything
	 * thin (a door or trapdoor flush with the front: the shutter then sits just outside the block, against it).
	 */
	public static boolean passable(BlockGetter level, BlockPos pos, BlockState state, Direction facing) {
		if (state.isAir() || state.getBlock() instanceof ShieldBarrierBlock) {
			return true;
		}
		if (!state.getFluidState().isEmpty()) {
			return false;
		}
		if (depth(level, pos, state, facing) <= 12) {
			return true;
		}
		BlockState shut = state.hasProperty(BlockStateProperties.OPEN) ? state.setValue(BlockStateProperties.OPEN, false) : state;
		VoxelShape shape = shut.getShape(level, pos);
		Direction.Axis axis = facing.getAxis();
		return shape.max(axis) - shape.min(axis) <= 4.0 / 16.0 + 0.001;
	}

	/** Blocks a shield can be hung on: panes, bars, doors, trapdoors and the like (not air, not full blocks). */
	public static boolean hangsOn(BlockGetter level, BlockPos pos, BlockState state, Direction facing) {
		return !state.isAir() && !(state.getBlock() instanceof ShieldBarrierBlock) && passable(level, pos, state, facing);
	}

	/** How far out from the wall side a block reaches, in pixels (doors and the like counted as shut). */
	public static int depth(BlockGetter level, BlockPos pos, BlockState state, Direction facing) {
		BlockState shut = state.hasProperty(BlockStateProperties.OPEN) ? state.setValue(BlockStateProperties.OPEN, false) : state;
		VoxelShape shape = shut.getShape(level, pos);
		if (shape.isEmpty()) {
			return 0;
		}
		Direction.Axis axis = facing.getAxis();
		double reach = facing.getAxisDirection() == Direction.AxisDirection.POSITIVE ? shape.max(axis) : 1.0 - shape.min(axis);
		return (int) Math.ceil(reach * 16.0 - 0.001);
	}

	/** {drop, depth} of this shield's column, from its top block down. depth is -1 if nothing in it has a shape. */
	public int[] measure() {
		Level level = this.level();
		Direction facing = this.facing();
		int drop = 0;
		int depth = -1;
		for (int i = 0; i < MAX_DROP; i++) {
			BlockPos cell = this.top().below(i);
			BlockState state = level.getBlockState(cell);
			if (!passable(level, cell, state, facing)) {
				break;
			}
			drop++;
			if (!state.isAir() && !(state.getBlock() instanceof ShieldBarrierBlock)) {
				depth = Math.max(depth, depth(level, cell, state, facing));
			}
		}
		return new int[] {drop, depth};
	}

	/** An empty top-of-opening: an air block with something solid right above it to hang from. */
	public static boolean underLintel(BlockGetter level, BlockPos pos) {
		BlockPos above = pos.above();
		return level.getBlockState(pos).isAir() && level.getBlockState(above).isFaceSturdy(level, above, Direction.DOWN);
	}

	/** The top of the opening a clicked block is part of: up through the panes or door until something solid. */
	public static BlockPos topOfOpening(BlockGetter level, BlockPos clicked, Direction facing) {
		BlockPos top = clicked;
		for (int i = 0; i < MAX_DROP - 1; i++) {
			BlockPos above = top.above();
			if (!hangsOn(level, above, level.getBlockState(above), facing)) {
				break;
			}
			top = above;
		}
		return top;
	}

	public boolean coversDoor() {
		int drop = this.measure()[0];
		for (int i = 0; i < drop; i++) {
			if (this.level().getBlockState(this.top().below(i)).getBlock() instanceof DoorBlock) {
				return true;
			}
		}
		return false;
	}

	/** True if a closed (or closing) shutter covers this block. */
	public boolean covers(BlockPos pos) {
		BlockPos top = this.top();
		return this.isClosing() && pos.getX() == top.getX() && pos.getZ() == top.getZ() && pos.getY() <= top.getY() && pos.getY() > top.getY() - this.drop();
	}

	// ---- Finding shields and rows ----

	/** The shield hung at this opening top with this facing (and design, if given), or null. */
	public static @Nullable BlastShieldEntity at(Level level, BlockPos top, Direction facing, @Nullable ShieldDesign design) {
		for (BlastShieldEntity shield : level.getEntitiesOfClass(BlastShieldEntity.class, new AABB(top))) {
			if (!shield.isRemoved() && shield.top().equals(top) && shield.facing() == facing && (design == null || shield.design() == design)) {
				return shield;
			}
		}
		return null;
	}

	/**
	 * How this shield's row meets another row at one of its ends. {@code side} is the direction of that end (the
	 * facing's clockwise or counter-clockwise side). {@code offset} and {@code base} place the partner's shutter in
	 * this shield's frame: its near face sits at {@code offset + base} pixels along that side (offset 0 = in this
	 * cell, 16 = in the next cell over), and it is {@code partner.design().thickness} thick from there.
	 *
	 * <ul>
	 * <li>outside: both shutters on the outside of an L, in the same corner cell. This shutter stops at the
	 * partner's inner face.</li>
	 * <li>inside, trim: the partner's shutter runs through this cell. This shutter stops at its outer face.</li>
	 * <li>inside, extend: the partner's shutter runs through the corner cell next door. This shutter reaches over to
	 * its outer face.</li>
	 * </ul>
	 */
	public record Corner(BlastShieldEntity partner, boolean outside, int offset, int base) {
		/** Where this shutter ends on that side, in pixels from the side's own edge (can pass 16 to reach over). */
		public int end() {
			return this.offset + this.base;
		}
	}

	/** The corner at one end of this shield, if its row meets another row of the same design there. */
	public @Nullable Corner corner(Direction side) {
		Level level = this.level();
		Direction facing = this.facing();
		ShieldDesign design = this.design();
		BlockPos top = this.top();
		// The row has to end here: a row that carries on is a T, not a corner.
		if (at(level, top.relative(side), facing, design) != null) {
			return null;
		}
		BlastShieldEntity partner = at(level, top, side, design);
		if (partner != null && at(level, top.relative(facing), side, design) == null) {
			return new Corner(partner, true, 0, partner.inner());
		}
		Direction back = side.getOpposite();
		partner = at(level, top, back, design);
		if (partner == null) {
			partner = at(level, top.relative(facing), back, design);
		}
		if (partner != null) {
			return new Corner(partner, false, 0, 16 - partner.inner() - partner.design().thickness);
		}
		partner = at(level, top.relative(side), back, design);
		if (partner == null) {
			partner = at(level, top.relative(side).relative(facing), back, design);
		}
		if (partner != null) {
			return new Corner(partner, false, 16, 16 - partner.inner() - partner.design().thickness);
		}
		return null;
	}

	/**
	 * Every shield joined to this one: its row, and any rows meeting it at a corner (and theirs), so an L or a ring
	 * of windows moves as one.
	 */
	public List<BlastShieldEntity> connected() {
		List<BlastShieldEntity> all = new ArrayList<>();
		java.util.ArrayDeque<BlastShieldEntity> rows = new java.util.ArrayDeque<>();
		rows.add(this);
		while (!rows.isEmpty() && all.size() < CONNECTED_MAX) {
			BlastShieldEntity start = rows.poll();
			if (all.contains(start)) {
				continue;
			}
			List<BlastShieldEntity> row = start.group();
			all.addAll(row);
			BlastShieldEntity[] ends = {row.get(0), row.get(row.size() - 1)};
			for (BlastShieldEntity end : ends) {
				for (Direction side : new Direction[] {end.facing().getClockWise(), end.facing().getCounterClockWise()}) {
					Corner corner = end.corner(side);
					if (corner != null && !all.contains(corner.partner())) {
						rows.add(corner.partner());
					}
				}
			}
		}
		return all;
	}

	/** Every shield joined to this one in its row, from the clockwise end. */
	public List<BlastShieldEntity> group() {
		Level level = this.level();
		Direction facing = this.facing();
		BlastShieldEntity end = this;
		for (int i = 0; i < GROUP_MAX; i++) {
			BlastShieldEntity next = at(level, end.top().relative(facing.getClockWise()), facing, this.design());
			if (next == null) {
				break;
			}
			end = next;
		}
		List<BlastShieldEntity> group = new ArrayList<>();
		BlastShieldEntity cursor = end;
		while (cursor != null && group.size() < GROUP_MAX) {
			group.add(cursor);
			cursor = at(level, cursor.top().relative(facing.getCounterClockWise()), facing, this.design());
		}
		return group;
	}

	/**
	 * Moves shields together, starting on the same tick. Each row inside the list is measured as one, with one shared
	 * depth so its shutter is flat; rows meeting at a corner can sit at different depths.
	 */
	public static void moveGroup(List<BlastShieldEntity> group, boolean close, long startTick) {
		List<BlastShieldEntity> left = new ArrayList<>(group);
		while (!left.isEmpty()) {
			List<BlastShieldEntity> row = new ArrayList<>();
			for (BlastShieldEntity member : left.get(0).group()) {
				if (left.contains(member)) {
					row.add(member);
				}
			}
			if (row.isEmpty()) {
				row.add(left.get(0));
			}
			left.removeAll(row);
			int depth = -1;
			int[][] measures = new int[row.size()][];
			for (int i = 0; i < row.size(); i++) {
				measures[i] = row.get(i).measure();
				depth = Math.max(depth, measures[i][1]);
			}
			int inner = depth < 0 ? DEFAULT_INNER : Mth.clamp(depth, 0, 16);
			for (int i = 0; i < row.size(); i++) {
				row.get(i).startMove(close, startTick, measures[i][0], inner);
			}
		}
	}

	// ---- Health and breaching ----

	public float damageTaken() {
		return this.entityData.get(DAMAGE);
	}

	/** 0 = untouched, 1 = about to give. */
	public float damageFraction() {
		return Mth.clamp(this.damageTaken() / this.design().health(), 0.0F, 1.0F);
	}

	public boolean isBreached() {
		return this.level().getGameTime() < this.entityData.get(BREACHED_UNTIL);
	}

	/** Server: cut or blasted while closed. Gives way (breached) at full damage. */
	public void damage(ServerLevel level, float amount, @Nullable Vec3 at) {
		if (!this.isClosing() || this.isBreached() || amount <= 0.0F) {
			return;
		}
		float before = this.damageTaken();
		float after = before + amount;
		this.entityData.set(DAMAGE, after);
		int health = this.design().health();
		// A groan from the metal every quarter of the way.
		if ((int) (before * 4 / health) != (int) (after * 4 / health) && after < health) {
			level.playSound(null, this.top(), SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.4F, 0.6F + 0.2F * (after / health));
		}
		if (after >= health) {
			this.breach(level);
		}
	}

	/** Torn open: bursts up, sparks, and stays jammed open for a while. */
	private void breach(ServerLevel level) {
		long now = level.getGameTime();
		this.entityData.set(BREACHED_UNTIL, now + BREACH_TICKS);
		this.startMove(false, now, this.drop(), this.inner());
		this.entityData.set(DURATION, 6);
		double out = (this.inner() + this.design().thickness) / 16.0 - 0.5;
		Direction facing = this.facing();
		for (int i = 0; i < this.drop(); i++) {
			BlockPos cell = this.top().below(i);
			double x = cell.getX() + 0.5 + facing.getStepX() * out;
			double z = cell.getZ() + 0.5 + facing.getStepZ() * out;
			level.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, cell.getY() + 0.5, z, 14, 0.35, 0.4, 0.35, 0.25);
			level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.IRON_BLOCK.defaultBlockState()), x, cell.getY() + 0.5, z, 10, 0.3, 0.4, 0.3, 0.15);
			level.sendParticles(ParticleTypes.LARGE_SMOKE, x, cell.getY() + 0.5, z, 3, 0.2, 0.3, 0.2, 0.02);
		}
		level.playSound(null, this.top(), SoundEvents.ANVIL_BREAK, SoundSource.BLOCKS, 1.0F, 0.6F);
		level.playSound(null, this.top(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.5F, 1.4F);
	}

	// ---- Saving ----

	@Override
	protected void readAdditionalSaveData(ValueInput input) {
		input.read("top", BlockPos.CODEC).ifPresent(pos -> this.entityData.set(TOP, pos));
		this.entityData.set(FACING, Direction.from3DDataValue(input.getIntOr("facing", Direction.NORTH.get3DDataValue())));
		this.entityData.set(DESIGN, input.getIntOr("design", 0));
		this.entityData.set(FROM, input.getFloatOr("from", 0.0F));
		this.entityData.set(TO, input.getFloatOr("to", 0.0F));
		this.entityData.set(START, input.getLongOr("start", 0L));
		this.entityData.set(DAMAGE, input.getFloatOr("damage", 0.0F));
		this.entityData.set(BREACHED_UNTIL, input.getLongOr("breached_until", 0L));
		this.entityData.set(DURATION, input.getIntOr("duration", 0));
		this.entityData.set(DROP, input.getIntOr("drop", 1));
		this.entityData.set(INNER, input.getIntOr("inner", DEFAULT_INNER));
		this.started = input.getBooleanOr("started", true);
		this.impacted = input.getBooleanOr("impacted", true);
		this.finished = input.getBooleanOr("finished", true);
		this.barriers.clear();
		this.guarded.clear();
		for (int i = 0; i < MAX_DROP; i++) {
			input.read("barrier" + i, BlockPos.CODEC).ifPresent(this.barriers::add);
			input.read("guard" + i, BlockPos.CODEC).ifPresent(this.guarded::add);
		}
		this.placeAtTop();
	}

	@Override
	protected void addAdditionalSaveData(ValueOutput output) {
		output.store("top", BlockPos.CODEC, this.top());
		output.putInt("facing", this.facing().get3DDataValue());
		output.putInt("design", this.entityData.get(DESIGN));
		output.putFloat("from", this.entityData.get(FROM));
		output.putFloat("damage", this.entityData.get(DAMAGE));
		output.putLong("breached_until", this.entityData.get(BREACHED_UNTIL));
		output.putFloat("to", this.entityData.get(TO));
		output.putLong("start", this.entityData.get(START));
		output.putInt("duration", this.entityData.get(DURATION));
		output.putInt("drop", this.drop());
		output.putInt("inner", this.inner());
		output.putBoolean("started", this.started);
		output.putBoolean("impacted", this.impacted);
		output.putBoolean("finished", this.finished);
		for (int i = 0; i < this.barriers.size() && i < MAX_DROP; i++) {
			output.store("barrier" + i, BlockPos.CODEC, this.barriers.get(i));
		}
		for (int i = 0; i < this.guarded.size() && i < MAX_DROP; i++) {
			output.store("guard" + i, BlockPos.CODEC, this.guarded.get(i));
		}
	}
}
