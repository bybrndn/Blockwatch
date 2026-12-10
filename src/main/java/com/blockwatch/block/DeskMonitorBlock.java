package com.blockwatch.block;

import com.blockwatch.ClientHooks;
import com.blockwatch.block.entity.ScreenBlockEntity;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * A desk monitor on a stand. Like a sign, it can face any of 16 directions:
 * ROTATION 0 faces north, 4 east, 8 south, 12 west, and each step is 22.5 degrees clockwise.
 *
 * An angled monitor next to another monitor swings on its shared edge, like a door on its hinge, so the
 * two screens meet. HINGE says which neighbour it leans on. In a curved row the side monitors come
 * forward and their inner edges touch the middle one. A monitor with no neighbour stays centred.
 */
public class DeskMonitorBlock extends Block implements EntityBlock {
	public static final IntegerProperty ROTATION = BlockStateProperties.ROTATION_16;
	public static final EnumProperty<MonitorHinge> HINGE = EnumProperty.create("hinge", MonitorHinge.class);
	/** The screen's front face sits this many pixels behind the block centre (z 9.1 in the north-facing model). */
	private static final float FRONT_DEPTH = 1.1F;
	/** Screen panel plus stand, for a monitor whose screen faces north. */
	private static final Map<Direction, VoxelShape> CARDINAL_SHAPES = Shapes.rotateHorizontal(
		Shapes.or(Block.box(0.0, 2.5, 9.0, 16.0, 11.0, 10.1), Block.box(6.0, 0.0, 10.0, 10.0, 8.0, 15.0))
	);
	/** In-between angles use one rounded-off box. */
	private static final VoxelShape ANGLED_SHAPE = Block.box(1.0, 0.0, 1.0, 15.0, 11.0, 15.0);

	public DeskMonitorBlock(BlockBehaviour.Properties properties) {
		super(properties);
		this.registerDefaultState(this.stateDefinition.any().setValue(ROTATION, 0).setValue(HINGE, MonitorHinge.NONE).setValue(ScreenLight.LIT, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(ROTATION, HINGE, ScreenLight.LIT);
	}

	/**
	 * How far, in model pixels (x east, z south), the monitor shifts from its centred position to swing on
	 * the hinged edge. Zero for straight or free-standing monitors. models/block/desk_monitor_*_hinge_*.json
	 * are generated from the same maths (scripts/hinge.py), so model and picture stay together.
	 */
	public static float[] hingeOffset(BlockState state) {
		return hingeOffset(state.getValue(ROTATION), state.getValue(HINGE));
	}

	/** The same, for any block carrying a monitor (a console with a monitor fitted uses it too). */
	public static float[] hingeOffset(int rotation, MonitorHinge hinge) {
		float[] none = {0.0F, 0.0F};
		if (hinge == MonitorHinge.NONE) {
			return none;
		}
		float[] offset = hingeOffset(rotation * 22.5F, hinge.compass());
		return offset == null ? none : offset;
	}

	/**
	 * The compass angle of the monitor in this block, or NaN if there isn't one. A Camera Console with a
	 * monitor fitted counts, so curved desks keep their hinges when the middle monitor gets a keyboard.
	 */
	public static float monitorAngle(BlockState state) {
		if (state.getBlock() instanceof DeskMonitorBlock) {
			return screenAngle(state);
		}
		if (state.getBlock() instanceof CameraConsoleBlock && state.getValue(CameraConsoleBlock.MONITOR)) {
			return state.getValue(CameraConsoleBlock.ROTATION) * 22.5F;
		}
		return Float.NaN;
	}

	/** The hinge offset for a monitor facing compass angle a, leaning on a neighbour at compass angle n. Null if it can't. */
	static float @Nullable [] hingeOffset(float a, float n) {
		float frame = 0.0F;
		float turn = 0.0F;
		boolean found = false;
		for (float f : new float[] {n - 90.0F, n + 90.0F}) {
			float d = Mth.wrapDegrees(a - f);
			if (Math.abs(d) <= 45.001F && Math.abs(d) > 0.001F && (!found || Math.abs(d) < Math.abs(turn))) {
				frame = f;
				turn = d;
				found = true;
			}
		}
		if (!found) {
			return null;
		}
		// The matching edge of a straight monitor facing the frame direction: the hinge point.
		float side = Mth.wrapDegrees(n - frame) > 0.0F ? 8.0F : -8.0F;
		float[] p = turnClockwise(frame, side, FRONT_DEPTH);
		float[] q = turnClockwise(turn, p[0], p[1]);
		return new float[] {p[0] - q[0], p[1] - q[1]};
	}

	/** Turns (x, z) clockwise seen from above by the given degrees: north (0, -1) becomes east (1, 0) at 90. */
	private static float[] turnClockwise(float degrees, float x, float z) {
		float c = Mth.cos(degrees * Mth.DEG_TO_RAD);
		float s = Mth.sin(degrees * Mth.DEG_TO_RAD);
		return new float[] {x * c - z * s, x * s + z * c};
	}

	/**
	 * Picks the neighbouring monitor this one should lean on. Prefers the edge a centre turn pushes back
	 * (the inner edge of a curved row), then a neighbour that faces straight.
	 */
	public static MonitorHinge chooseHinge(LevelReader level, BlockPos pos, int rotation) {
		if (rotation % 4 == 0) {
			return MonitorHinge.NONE;
		}
		float a = rotation * 22.5F;
		MonitorHinge best = MonitorHinge.NONE;
		int bestScore = -1;
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			MonitorHinge hinge = MonitorHinge.of(direction);
			float[] offset = hingeOffset(a, hinge.compass());
			if (offset == null) {
				continue;
			}
			float neighbourAngle = monitorAngle(level.getBlockState(pos.relative(direction)));
			if (Float.isNaN(neighbourAngle)) {
				continue;
			}
			float frame = frameFor(a, hinge.compass());
			float[] forward = turnClockwise(frame, 0.0F, -1.0F);
			boolean innerEdge = offset[0] * forward[0] + offset[1] * forward[1] > 0.0F;
			boolean neighbourStraight = Math.abs(Mth.wrapDegrees(neighbourAngle - frame)) < 0.001F;
			int score = (innerEdge ? 2 : 0) + (neighbourStraight ? 1 : 0);
			if (score > bestScore) {
				best = hinge;
				bestScore = score;
			}
		}
		return best;
	}

	private static float frameFor(float a, float n) {
		float d1 = Math.abs(Mth.wrapDegrees(a - (n - 90.0F)));
		float d2 = Math.abs(Mth.wrapDegrees(a - (n + 90.0F)));
		return d1 <= d2 ? n - 90.0F : n + 90.0F;
	}

	/** Degrees clockwise from north that the screen faces. */
	public static float screenAngle(BlockState state) {
		return state.getValue(ROTATION) * 22.5F;
	}

	@Override
	public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
		// Facing back at the player: a player looking south (yaw 0) gets a north-facing screen, rotation 0.
		int rotation = RotationSegment.convertToSegment(context.getRotation());
		return this.defaultBlockState()
			.setValue(ROTATION, rotation)
			.setValue(HINGE, chooseHinge(context.getLevel(), context.getClickedPos(), rotation));
	}

	@Override
	protected BlockState updateShape(
		BlockState state,
		LevelReader level,
		ScheduledTickAccess ticks,
		BlockPos pos,
		Direction directionToNeighbour,
		BlockPos neighbourPos,
		BlockState neighbourState,
		RandomSource random
	) {
		if (directionToNeighbour.getAxis().isHorizontal()) {
			// A monitor appeared or went away beside this one: lean on a neighbour again, or stand free.
			state = state.setValue(HINGE, chooseHinge(level, pos, state.getValue(ROTATION)));
		}
		return super.updateShape(state, level, ticks, pos, directionToNeighbour, neighbourPos, neighbourState, random);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return RotationSegment.convertToDirection(state.getValue(ROTATION)).map(CARDINAL_SHAPES::get).orElse(ANGLED_SHAPE);
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		MonitorHinge hinge = state.getValue(HINGE);
		Direction direction = hinge.direction();
		return state
			.setValue(ROTATION, rotation.rotate(state.getValue(ROTATION), 16))
			.setValue(HINGE, direction == null ? MonitorHinge.NONE : MonitorHinge.of(rotation.rotate(direction)));
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		MonitorHinge hinge = state.getValue(HINGE);
		Direction direction = hinge.direction();
		return state
			.setValue(ROTATION, mirror.mirror(state.getValue(ROTATION), 16))
			.setValue(HINGE, direction == null ? MonitorHinge.NONE : MonitorHinge.of(mirror.mirror(direction)));
	}

	/** Sneak-right-click with an empty hand on a screen with a rotation: how long each camera stays on. */
	public static InteractionResult changeCycleSpeed(com.blockwatch.block.entity.ScreenBlockEntity screen, Level level, Player player) {
		if (!level.isClientSide()) {
			int seconds = screen.nextCycleSeconds();
			player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("message.blockwatch.rotation_speed", seconds));
		}
		return InteractionResult.SUCCESS;
	}

	/** Right-clicking a monitor with a Camera Console puts the keyboard in front of it, in the same block. */
	@Override
	protected InteractionResult useItemOn(
		net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
		net.minecraft.world.InteractionHand hand, BlockHitResult hit
	) {
		if (!stack.is(com.blockwatch.registry.ModItems.CAMERA_CONSOLE)) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (!level.isClientSide()) {
			// Keep the monitor exactly as it was: same angle, same hinge.
			net.minecraft.core.BlockPos camera = level.getBlockEntity(pos) instanceof com.blockwatch.block.entity.ScreenBlockEntity screen ? screen.firstCamera() : null;
			level.setBlock(pos, com.blockwatch.registry.ModBlocks.CAMERA_CONSOLE.defaultBlockState()
				.setValue(CameraConsoleBlock.ROTATION, state.getValue(ROTATION))
				.setValue(CameraConsoleBlock.HINGE, state.getValue(HINGE))
				.setValue(CameraConsoleBlock.MONITOR, true), Block.UPDATE_ALL);
			if (camera != null && level.getBlockEntity(pos) instanceof com.blockwatch.block.entity.ConsoleBlockEntity console) {
				// Keep the camera the monitor was showing.
				console.addCamera(camera);
			}
			level.playSound(null, pos, net.minecraft.sounds.SoundEvents.METAL_PLACE, net.minecraft.sounds.SoundSource.BLOCKS, 1.0F, 1.0F);
			stack.consume(1, player);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
		// Only with an empty hand, so the Camera Linker and block placing still work on this block.
		if (!player.getMainHandItem().isEmpty()) {
			return InteractionResult.PASS;
		}
		if (player.isSecondaryUseActive() && level.getBlockEntity(pos) instanceof com.blockwatch.block.entity.ScreenBlockEntity screen && screen.isCycling()) {
			return changeCycleSpeed(screen, level, player);
		}
		if (level.isClientSide()) {
			ClientHooks.openCameraView(pos, 0);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new ScreenBlockEntity(pos, state);
	}
}
