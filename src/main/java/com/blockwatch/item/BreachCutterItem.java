package com.blockwatch.item;

import com.blockwatch.shield.BlastShieldEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Breach Cutter: hold right-click on a closed blast shield to cut through it. Sparks fly where the beam meets the
 * shutter; it wears down as it cuts. Does nothing to anything else.
 */
public class BreachCutterItem extends Item {
	/** Damage dealt to the shutter each tick of cutting. */
	public static final float CUT_PER_TICK = 1.0F;
	public static final double REACH = 4.0;

	public BreachCutterItem(Properties properties) {
		super(properties);
	}

	/** The closed shield the player is pointing at, and where the beam meets it. */
	public static @Nullable Target target(Player player) {
		Vec3 from = player.getEyePosition();
		Vec3 to = from.add(player.getViewVector(1.0F).scale(REACH));
		Target best = null;
		for (BlastShieldEntity shield : player.level().getEntitiesOfClass(BlastShieldEntity.class, new AABB(from, to).inflate(1.0))) {
			if (!shield.isClosing()) {
				continue;
			}
			var hit = shield.getBoundingBox().clip(from, to);
			if (hit.isPresent()) {
				double d = hit.get().distanceToSqr(from);
				if (best == null || d < best.distanceSqr()) {
					best = new Target(shield, hit.get(), d);
				}
			}
		}
		// Not through a wall.
		if (best != null) {
			var block = player.level().clip(new net.minecraft.world.level.ClipContext(from, best.at(), net.minecraft.world.level.ClipContext.Block.COLLIDER,
				net.minecraft.world.level.ClipContext.Fluid.NONE, player));
			if (block.getType() != net.minecraft.world.phys.HitResult.Type.MISS && block.getLocation().distanceToSqr(from) < best.distanceSqr() - 0.01) {
				var state = player.level().getBlockState(block.getBlockPos());
				if (!(state.getBlock() instanceof com.blockwatch.block.ShieldBarrierBlock)) {
					return null;
				}
			}
		}
		return best;
	}

	public record Target(BlastShieldEntity shield, Vec3 at, double distanceSqr) {
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (target(player) == null) {
			return InteractionResult.PASS;
		}
		player.startUsingItem(hand);
		return InteractionResult.CONSUME;
	}

	@Override
	public ItemUseAnimation getUseAnimation(ItemStack stack) {
		return ItemUseAnimation.BOW;
	}

	@Override
	public int getUseDuration(ItemStack stack, LivingEntity entity) {
		return 72000;
	}

	@Override
	public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
		if (!(entity instanceof Player player)) {
			return;
		}
		Target target = target(player);
		if (target == null) {
			player.stopUsingItem();
			return;
		}
		if (!(level instanceof ServerLevel server)) {
			return;
		}
		int used = this.getUseDuration(stack, entity) - remaining;
		Vec3 at = target.at();
		server.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 4, 0.05, 0.05, 0.05, 0.12);
		if (used % 3 == 0) {
			server.sendParticles(ParticleTypes.SMALL_FLAME, at.x, at.y, at.z, 1, 0.03, 0.03, 0.03, 0.01);
		}
		if (used % 4 == 0) {
			server.playSound(null, at.x, at.y, at.z, SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.25F, 1.6F + server.getRandom().nextFloat() * 0.3F);
		}
		if (used % 10 == 0) {
			server.playSound(null, at.x, at.y, at.z, SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, 0.35F, 1.5F);
		}
		target.shield().damage(server, CUT_PER_TICK, at);
		if (used % 4 == 0 && !player.getAbilities().instabuild) {
			stack.hurtAndBreak(1, player, player.getUsedItemHand());
		}
	}
}
