package com.blockwatch.item;

import com.blockwatch.shield.BlastShieldEntity;
import com.blockwatch.shield.ShieldDesign;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Right-click a glass pane, bars, a door or a trapdoor to hang a blast shield on that opening. It goes at the top of
 * the opening, with its shutter on the side you clicked from. For an empty opening, right-click the underside of its
 * top (each column you want covered); the shutter goes on your side.
 */
public class BlastShieldItem extends Item {
	private final ShieldDesign design;

	public BlastShieldItem(ShieldDesign design, Item.Properties properties) {
		super(properties);
		this.design = design;
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Level level = context.getLevel();
		BlockPos clicked = context.getClickedPos();
		BlockState state = level.getBlockState(clicked);
		Player player = context.getPlayer();
		Direction face = context.getClickedFace();
		BlockPos top;
		Direction facing;
		if (face == Direction.DOWN && BlastShieldEntity.underLintel(level, clicked.below())) {
			// The underside of the top of an empty opening: hang it there, shutter on your side.
			top = clicked.below();
			facing = context.getHorizontalDirection().getOpposite();
		} else {
			facing = face.getAxis().isHorizontal() ? face : context.getHorizontalDirection().getOpposite();
			if (!BlastShieldEntity.hangsOn(level, clicked, state, facing)) {
				return InteractionResult.PASS;
			}
			top = BlastShieldEntity.topOfOpening(level, clicked, facing);
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (BlastShieldEntity.at(level, top, facing, null) != null) {
			message(player, Component.translatable("message.blockwatch.shield_already_here"));
			return InteractionResult.FAIL;
		}
		BlastShieldEntity shield = BlastShieldEntity.create(level, top, facing, this.design);
		level.addFreshEntity(shield);
		level.playSound(null, top, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.8F, 0.8F);
		if (player == null || !player.getAbilities().instabuild) {
			context.getItemInHand().shrink(1);
		}
		return InteractionResult.SUCCESS;
	}

	private static void message(Player player, Component text) {
		if (player != null) {
			player.sendOverlayMessage(text);
		}
	}
}
