package com.blockwatch.block;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Large wall TV, 3 blocks wide and 2 tall. The block you click is the bottom middle;
 * the TV spreads one block to each side and one block up. It can show up to four cameras in a 2x2 grid.
 * Sneak-right-click it with an empty hand to change its MOUNT: on its bracket, flush against the wall, or tilted down.
 */
public class LargeWallTvBlock extends MultiblockScreenBlock {
	public static final Layout LAYOUT = new Layout(3, 2, 1);
	public static final IntegerProperty PART = IntegerProperty.create("part", 0, 5);
	public static final EnumProperty<TvMount> MOUNT = EnumProperty.create("mount", TvMount.class);

	private static final Map<Direction, VoxelShape> FLUSH_LOWER = Shapes.rotateHorizontal(Block.box(0.0, 0.0, 15.0, 16.0, 16.0, 16.0));
	private static final Map<Direction, VoxelShape> FLUSH_UPPER = Shapes.rotateHorizontal(Block.box(0.0, 0.0, 15.0, 16.0, 10.0, 16.0));
	private static final Map<Direction, VoxelShape> TILTED_LOWER = Shapes.rotateHorizontal(Block.box(0.0, 0.0, 10.5, 16.0, 16.0, 16.0));
	private static final Map<Direction, VoxelShape> TILTED_UPPER = Shapes.rotateHorizontal(Block.box(0.0, 0.0, 8.5, 16.0, 10.0, 16.0));

	public LargeWallTvBlock(BlockBehaviour.Properties properties) {
		super(properties, 3.0, 10.0);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(MOUNT);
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
	public int cameraSlots() {
		return 4;
	}

	/** The picture on your TV model runs from 2 to 26 pixels above the bottom block. */
	@Override
	protected double pictureMiddleHeight() {
		return 14.0 / 16.0;
	}

	@Override
	protected VoxelShape partShape(BlockState state, VoxelShape fullShape) {
		boolean top = state.getValue(PART) >= LAYOUT.width();
		Direction facing = state.getValue(FACING);
		return switch (state.getValue(MOUNT)) {
			case STANDARD -> fullShape;
			case FLUSH -> (top ? FLUSH_UPPER : FLUSH_LOWER).get(facing);
			case TILTED -> (top ? TILTED_UPPER : TILTED_LOWER).get(facing);
		};
	}

	@Override
	protected InteractionResult sneakUse(BlockState state, Level level, BlockPos pos, Player player) {
		if (!level.isClientSide()) {
			TvMount next = state.getValue(MOUNT).next();
			for (BlockPos part : this.footprint(state, pos)) {
				BlockState partState = level.getBlockState(part);
				if (partState.is(this)) {
					level.setBlock(part, partState.setValue(MOUNT, next), Block.UPDATE_CLIENTS);
				}
			}
			player.sendOverlayMessage(Component.translatable("message.blockwatch.mount." + next.getSerializedName()));
		}
		return InteractionResult.SUCCESS;
	}
}
