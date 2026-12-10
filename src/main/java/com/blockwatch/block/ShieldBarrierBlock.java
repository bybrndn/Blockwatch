package com.blockwatch.block;

import com.blockwatch.shield.BlastShieldEntity;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The solid part of a closed shutter in an open gap (air). Invisible (the shield draws the shutter) and can't be
 * targeted or broken; only its collision is real. INNER is where the shutter's back face is, in pixels from the
 * wall side. It goes away by itself if no closed shield is above it any more.
 */
public class ShieldBarrierBlock extends HorizontalDirectionalBlock {
	public static final IntegerProperty INNER = IntegerProperty.create("inner", 0, 12);
	private static final Map<Integer, Map<Direction, VoxelShape>> SHAPES = new java.util.HashMap<>();

	public ShieldBarrierBlock(BlockBehaviour.Properties properties) {
		super(properties);
		this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(INNER, 9));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, INNER);
	}

	/** The shutter slab: 4 pixels thick, INNER pixels out from the wall side, for a shutter facing north. */
	private static VoxelShape shape(BlockState state) {
		int inner = state.getValue(INNER);
		return SHAPES.computeIfAbsent(inner, i -> Shapes.rotateHorizontal(Block.box(0.0, 0.0, 16.0 - Math.min(16, i + 4), 16.0, 16.0, 16.0 - i)))
			.get(state.getValue(FACING));
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return Shapes.empty();
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return shape(state);
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return RenderShape.INVISIBLE;
	}

	@Override
	protected boolean propagatesSkylightDown(BlockState state) {
		return true;
	}

	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean movedByPiston) {
		super.onPlace(state, level, pos, old, movedByPiston);
		level.scheduleTick(pos, this, 100);
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		// Just after a world loads, blocks can tick before the shield (an entity) is back: wait for it.
		if (!level.isPositionEntityTicking(pos) || hasClosedShieldAbove(level, pos, state.getValue(FACING))) {
			level.scheduleTick(pos, this, 100);
		} else {
			level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
		}
	}

	private static boolean hasClosedShieldAbove(Level level, BlockPos pos, Direction facing) {
		net.minecraft.world.phys.AABB column = new net.minecraft.world.phys.AABB(pos).expandTowards(0.0, BlastShieldEntity.MAX_DROP, 0.0);
		for (BlastShieldEntity shield : level.getEntitiesOfClass(BlastShieldEntity.class, column)) {
			if (shield.facing() == facing && shield.covers(pos)) {
				return true;
			}
		}
		return false;
	}
}
