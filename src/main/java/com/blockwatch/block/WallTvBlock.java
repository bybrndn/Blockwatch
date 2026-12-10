package com.blockwatch.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * Flat-screen TV, 2 blocks wide and 1 tall, centred on the block you place it on. It only takes that one block:
 * the screen hangs half a block over each neighbour without using them. Two TVs placed one block apart meet edge to
 * edge; placing one directly beside another on the same wall is refused, because their screens would overlap.
 *
 * Layout and PART still describe 3 blocks (main = part 1) so TVs placed with 0.4.0, which did take 3 blocks,
 * keep working until they're re-placed.
 */
public class WallTvBlock extends MultiblockScreenBlock {
	public static final Layout LAYOUT = new Layout(3, 1, 1);
	public static final IntegerProperty PART = IntegerProperty.create("part", 0, 2);

	public WallTvBlock(BlockBehaviour.Properties properties) {
		super(properties, 1.25, 16.0);
	}

	@Override
	public Layout layout() {
		return LAYOUT;
	}

	@Override
	public IntegerProperty partProperty() {
		return PART;
	}

	@Override
	public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = super.getStateForPlacement(context);
		if (state == null) {
			return null;
		}
		Direction facing = state.getValue(FACING);
		BlockPos pos = context.getClickedPos();
		for (Direction side : new Direction[] {facing.getClockWise(), facing.getCounterClockWise()}) {
			BlockState beside = context.getLevel().getBlockState(pos.relative(side));
			if (beside.getBlock() instanceof WallTvBlock && beside.getValue(FACING) == facing) {
				return null;
			}
		}
		return state;
	}

	@Override
	protected net.minecraft.world.InteractionResult sneakUse(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, net.minecraft.world.entity.player.Player player) {
		if (level.getBlockEntity(this.mainPos(state, pos)) instanceof com.blockwatch.block.entity.ScreenBlockEntity screen && screen.isCycling()) {
			return DeskMonitorBlock.changeCycleSpeed(screen, level, player);
		}
		return net.minecraft.world.InteractionResult.PASS;
	}

	@Override
	protected boolean takesWholeFootprint() {
		return false;
	}
}
