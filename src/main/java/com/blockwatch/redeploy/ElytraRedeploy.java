package com.blockwatch.redeploy;

import com.blockwatch.Blockwatch;
import com.blockwatch.BlockwatchServerConfig;
import com.blockwatch.block.ElytraLauncherBlock;
import com.blockwatch.block.entity.ElytraLauncherBlockEntity;
import com.blockwatch.registry.ModComponents;
import com.blockwatch.registry.ModItems;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Watches players for a dangerous fall and, once they've fallen a fifth of the way (configurable), sets off their
 * Elytra Tracker and sends the bound launcher's elytra after them. A "dangerous" fall is one where the drop to the
 * ground, from where the fall began, is at least {@code redeployDangerHeight} blocks.
 *
 * The tracker is single-use, like an epi pen: it is "active" (greyed out, soft falling on) only while the elytra is on
 * its way. When the elytra reaches you, the tracker is used up. If the rescue falls through (you land first, the elytra
 * can't reach you), the tracker is given back at once.
 */
public final class ElytraRedeploy {
	/** Not worth rescuing with less than this left to fall. */
	private static final double MIN_REMAINING = 4.0;
	/** The longest a tracker stays active: the same as the elytra's longest flight. */
	private static final int ACTIVE_TICKS = 600;
	private static final Map<UUID, Fall> FALLS = new HashMap<>();
	/** Players who can't take fall damage until this game time (just after a rescue). */
	private static final Map<UUID, Long> FALL_PROTECTED = new HashMap<>();
	/** Players just let go of by an elytra: ticks left to check that their glide took hold. */
	private static final Map<UUID, Integer> GLIDE_CHECKS = new HashMap<>();
	/** When each player last had a working elytra open (game time). */
	private static final Map<UUID, Long> LAST_GLIDING = new HashMap<>();
	/** A fall counts as "after gliding" if they were gliding this recently (ticks). */
	private static final int GLIDE_MEMORY = 100;

	private static final class Fall {
		final double startY;
		final double groundY;
		/** Already decided for this fall (rescued, failed, or not dangerous): don't look again until they land. */
		boolean handled;

		Fall(double startY, double groundY) {
			this.startY = startY;
			this.groundY = groundY;
		}
	}

	private ElytraRedeploy() {
	}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				check(player);
			}
			tickGlideChecks(server);
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			UUID id = handler.getPlayer().getUUID();
			FALLS.remove(id);
			FALL_PROTECTED.remove(id);
			GLIDE_CHECKS.remove(id);
			LAST_GLIDING.remove(id);
		});
		// Just after a rescue, landing is safe whatever happens with the glide.
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (entity instanceof ServerPlayer player && source.is(DamageTypeTags.IS_FALL)) {
				Long until = FALL_PROTECTED.get(player.getUUID());
				if (until != null) {
					if (player.level().getGameTime() <= until) {
						return false;
					}
					FALL_PROTECTED.remove(player.getUUID());
				}
			}
			return true;
		});
	}

	// ---- Spotting the fall ----

	private static void check(ServerPlayer player) {
		UUID id = player.getUUID();
		if (player.isFallFlying()) {
			LAST_GLIDING.put(id, player.level().getGameTime());
		}
		if (!player.isAlive() || player.isSpectator() || player.isCreative() || player.onGround() || player.isInWater() || player.isInLava()
			|| player.isPassenger() || player.onClimbable() || player.getAbilities().flying || player.isFallFlying()) {
			FALLS.remove(id);
			return;
		}
		Vec3 motion = player.getKnownMovement();
		Fall fall = FALLS.get(id);
		if (fall == null) {
			if (motion.y > -0.35) {
				return;
			}
			fall = new Fall(player.getY(), groundBelow(player));
			FALLS.put(id, fall);
			if (BlockwatchServerConfig.get().redeployOnlyAfterGliding
				&& player.level().getGameTime() - LAST_GLIDING.getOrDefault(id, Long.MIN_VALUE / 2) > GLIDE_MEMORY) {
				fall.handled = true;
			}
		}
		if (fall.handled) {
			return;
		}
		if (motion.y > 0.0) {
			// Bounced or got a boost: that fall is over.
			FALLS.remove(id);
			return;
		}
		BlockwatchServerConfig config = BlockwatchServerConfig.get();
		double plan = fall.startY - fall.groundY;
		if (plan < config.redeployDangerHeight) {
			fall.handled = true;
			return;
		}
		if (fall.startY - player.getY() < plan * config.redeployTriggerPercent / 100.0) {
			return;
		}
		fall.handled = true;
		if (player.getY() - fall.groundY < MIN_REMAINING) {
			return;
		}
		tryDeploy(player, config, fall.groundY);
	}

	/** The y of whatever they'd land on (water counts: it's a soft landing), or far below if there's nothing. */
	static double groundBelow(ServerPlayer player) {
		ServerLevel level = player.level();
		Vec3 from = player.position();
		double floor = level.getMinY() - 64.0;
		Vec3 to = new Vec3(from.x, Math.max(floor, from.y - 512.0), from.z);
		var hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player));
		return hit.getType() == HitResult.Type.MISS ? floor : hit.getLocation().y;
	}

	private static void tryDeploy(ServerPlayer player, BlockwatchServerConfig config, double groundY) {
		ServerLevel level = player.level();
		long now = level.getGameTime();
		int simulation = level.getServer().getPlayerList().getSimulationDistance();
		double reach = Math.min(config.redeployRadius, Math.max(32, (simulation - 1) * 16));

		ItemStack tracker = ItemStack.EMPTY;
		GlobalPos bound = null;
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (!stack.is(ModItems.ELYTRA_TRACKER)) {
				continue;
			}
			GlobalPos pos = stack.get(ModComponents.LINKED_LAUNCHER);
			if (pos == null || pos.dimension() != level.dimension() || stack.getOrDefault(ModComponents.TRACKER_COOLDOWN, 0L) > now
				|| player.position().distanceTo(Vec3.atCenterOf(pos.pos())) > reach) {
				continue;
			}
			tracker = stack;
			bound = pos;
			break;
		}
		if (bound == null) {
			return;
		}
		BlockPos pos = bound.pos();
		if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof ElytraLauncherBlockEntity launcher)) {
			player.sendOverlayMessage(Component.translatable("message.blockwatch.redeploy_failed.gone"));
			return;
		}
		ElytraLauncherBlockEntity.Status status = launcher.status();
		if (status != ElytraLauncherBlockEntity.Status.READY) {
			player.sendOverlayMessage(Component.translatable("message.blockwatch.redeploy_failed." + status.name().toLowerCase(Locale.ROOT)));
			return;
		}
		ItemStack elytra = launcher.consumeForRescue();
		ElytraDroneEntity.launch(level, pos, elytra, player, groundY);
		ElytraLauncherBlock.openHatch(level, pos);

		// The tracker goes active: greyed out while the elytra is on its way. Used up if it arrives, given back if not.
		tracker.set(ModComponents.TRACKER_COOLDOWN, now + ACTIVE_TICKS);
		player.getCooldowns().addCooldown(tracker, ACTIVE_TICKS);
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.0F, 1.6F);
		level.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.getX(), player.getY() + 1.0, player.getZ(), 20, 0.3, 0.4, 0.3, 0.2);
		player.sendOverlayMessage(Component.translatable("message.blockwatch.redeploy_called"));
		Blockwatch.LOGGER.info("Elytra redeploy: {} called an elytra from {} ({} blocks away, left to fall: {})", player.getName().getString(), pos.toShortString(),
			(int) player.position().distanceTo(Vec3.atCenterOf(pos)), groundY < level.getMinY() ? "void below" : String.valueOf((int) (player.getY() - groundY)));
	}

	// ---- How a rescue ends ----

	/** The active tracker in this player's inventory, if any. */
	private static ItemStack activeTracker(ServerPlayer player) {
		long now = player.level().getGameTime();
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			ItemStack stack = player.getInventory().getItem(i);
			if (stack.is(ModItems.ELYTRA_TRACKER) && stack.getOrDefault(ModComponents.TRACKER_COOLDOWN, 0L) > now) {
				return stack;
			}
		}
		return ItemStack.EMPTY;
	}

	/** The elytra has got to them: the tracker is used up. */
	public static void rescued(ServerPlayer player) {
		ItemStack tracker = activeTracker(player);
		if (!tracker.isEmpty()) {
			player.getCooldowns().removeCooldown(player.getCooldowns().getCooldownGroup(tracker));
			tracker.shrink(1);
			player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_BREAK.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
			player.sendOverlayMessage(Component.translatable("message.blockwatch.redeploy_used_up"));
		}
	}

	/** The rescue didn't happen (they landed first, the elytra couldn't reach them): the tracker is good again. */
	public static void failed(ServerPlayer player) {
		ItemStack tracker = activeTracker(player);
		if (!tracker.isEmpty()) {
			tracker.remove(ModComponents.TRACKER_COOLDOWN);
			player.getCooldowns().removeCooldown(player.getCooldowns().getCooldownGroup(tracker));
		}
	}

	/** No fall damage for a few seconds, whatever the glide does. */
	public static void protectFromFall(ServerPlayer player, int ticks) {
		FALL_PROTECTED.put(player.getUUID(), player.level().getGameTime() + ticks);
	}

	/** Checks a couple of times after a release that the glide took hold, and starts it if it didn't. */
	public static void scheduleGlideCheck(ServerPlayer player) {
		GLIDE_CHECKS.put(player.getUUID(), 12);
	}

	private static void tickGlideChecks(net.minecraft.server.MinecraftServer server) {
		Iterator<Map.Entry<UUID, Integer>> it = GLIDE_CHECKS.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, Integer> entry = it.next();
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			int left = entry.getValue() - 1;
			if (player == null || left <= 0 || player.isFallFlying() && left < 8) {
				it.remove();
				continue;
			}
			if (!player.isFallFlying() && !player.onGround() && !player.isPassenger() && left % 3 == 0) {
				if (!player.tryToStartFallFlying()) {
					player.startFallFlying();
				}
			}
			entry.setValue(left);
		}
	}
}
