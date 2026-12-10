package com.blockwatch.block;

import com.blockwatch.ClientHooks;
import com.blockwatch.block.entity.CameraBlockEntity;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * A small dome camera that mounts on walls, ceilings and floors. Right-click to aim it.
 * With motion detection on, POWER is the redstone strength while it sees a player or mob: 15 right in front of the
 * camera, down to 1 at the edge of its range, 0 when nothing is seen. Like a pressed button, it powers every side,
 * and strongly powers the block it's mounted on.
 */
public class DomeCameraBlock extends FaceAttachedHorizontalDirectionalBlock implements EntityBlock {
	/** The dome is 6x6 pixels wide and 3 pixels deep. This is the wall shape facing north. */
	private static final Map<AttachFace, Map<Direction, VoxelShape>> SHAPES = Shapes.rotateAttachFace(Block.boxZ(6.0, 6.0, 13.0, 16.0));

	public DomeCameraBlock(BlockBehaviour.Properties properties) {
		super(properties);
		this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(FACE, AttachFace.WALL).setValue(POWER, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, FACE, POWER);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPES.get(state.getValue(FACE)).get(state.getValue(FACING));
	}

	public static final net.minecraft.world.level.block.state.properties.IntegerProperty POWER =
		net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER;

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new CameraBlockEntity(pos, state);
	}

	@Override
	public <T extends BlockEntity> net.minecraft.world.level.block.entity.@Nullable BlockEntityTicker<T> getTicker(
		Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type
	) {
		if (level.isClientSide() || type != com.blockwatch.registry.ModBlockEntities.CAMERA) {
			return null;
		}
		return (tickLevel, tickPos, tickState, blockEntity) -> CameraBlockEntity.serverTick(tickLevel, tickPos, tickState, (CameraBlockEntity) blockEntity);
	}

	@Override
	protected boolean isSignalSource(BlockState state) {
		return true;
	}

	@Override
	protected int ownSignal(BlockState state, BlockGetter level, BlockPos pos) {
		return state.getValue(POWER);
	}

	@Override
	protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return state.getValue(POWER);
	}

	@Override
	protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return getConnectedDirection(state) == direction ? state.getValue(POWER) : 0;
	}

	/** Tells neighbours, and the block the camera is mounted on, that the signal changed. */
	public static void updateNeighbours(BlockState state, Level level, BlockPos pos) {
		Block block = state.getBlock();
		level.updateNeighborsAt(pos, block, null);
		level.updateNeighborsAt(pos.relative(getConnectedDirection(state).getOpposite()), block, null);
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, boolean movedByPiston) {
		if (!movedByPiston && state.getValue(POWER) > 0) {
			updateNeighbours(state, level, pos);
		}
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack itemStack) {
		super.setPlacedBy(level, pos, state, by, itemStack);
		if (level.getBlockEntity(pos) instanceof CameraBlockEntity camera) {
			camera.initDefaults(state, by);
		}
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
		// Only with an empty hand, so the Camera Linker and block placing still work on this block.
		if (!player.getMainHandItem().isEmpty()) {
			return InteractionResult.PASS;
		}
		if (level.isClientSide()) {
			ClientHooks.openCameraSettings(pos);
		}
		return InteractionResult.SUCCESS;
	}
}
