package com.blockwatch.block;

import com.blockwatch.ClientHooks;
import com.blockwatch.block.entity.ScreenBlockEntity;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * A wall-mounted screen that spans several blocks. FACING is the direction the screen faces.
 * Each block stores its PART: index = row * width + column, columns counted from the viewer's left,
 * rows from the bottom. Only the main part holds the block entity and drops the item.
 */
public abstract class MultiblockScreenBlock extends HorizontalDirectionalBlock implements EntityBlock {
	/** Size of the screen in blocks, and which column of the bottom row is the block you click to place it. */
	public record Layout(int width, int height, int mainColumn) {
		public int mainPart() {
			return this.mainColumn;
		}

		public int parts() {
			return this.width * this.height;
		}
	}

	private final Map<Direction, VoxelShape> lowerShapes;
	private final Map<Direction, VoxelShape> upperShapes;

	protected MultiblockScreenBlock(BlockBehaviour.Properties properties, double depth, double topRowHeight) {
		super(properties);
		this.lowerShapes = Shapes.rotateHorizontal(Block.box(0.0, 0.0, 16.0 - depth, 16.0, 16.0, 16.0));
		this.upperShapes = Shapes.rotateHorizontal(Block.box(0.0, 0.0, 16.0 - depth, 16.0, topRowHeight, 16.0));
		this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(this.partProperty(), this.layout().mainPart()).setValue(ScreenLight.LIT, false));
	}

	/** Must return a static constant: it is used while the block is still being constructed. */
	public abstract Layout layout();

	/** Must return a static constant: it is used while the block is still being constructed. */
	public abstract IntegerProperty partProperty();

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, this.partProperty(), ScreenLight.LIT);
	}

	/** Offset from the main block to a part, for a screen facing the given way. */
	protected BlockPos offset(Direction facing, int part) {
		Layout layout = this.layout();
		int column = part % layout.width();
		int row = part / layout.width();
		Direction viewersRight = facing.getCounterClockWise();
		return BlockPos.ZERO.relative(viewersRight, column - layout.mainColumn()).above(row);
	}

	public BlockPos mainPos(BlockState state, BlockPos pos) {
		BlockPos fromMain = this.offset(state.getValue(FACING), state.getValue(this.partProperty()));
		return pos.subtract(fromMain);
	}

	/**
	 * False for a screen whose model hangs over the blocks beside it without taking them (the centred Wall TV).
	 * Then only the main block is placed, and the neighbours stay free for other blocks.
	 */
	protected boolean takesWholeFootprint() {
		return true;
	}

	/** How many cameras this screen can show at once: 1, or 4 for a screen split into quarters. */
	public int cameraSlots() {
		return 1;
	}

	/** Height of the middle of the picture above the main block's bottom, in blocks. */
	protected double pictureMiddleHeight() {
		return this.layout().height() / 2.0;
	}

	/**
	 * Which quarter of the picture a point on the screen is in: 0 top left, 1 top right, 2 bottom left,
	 * 3 bottom right, as the viewer sees it. Screens with a single slot always answer 0.
	 * The picture is centred on the main block's column.
	 */
	public int slotAt(BlockState state, BlockPos pos, Vec3 hit) {
		if (this.cameraSlots() < 4) {
			return 0;
		}
		BlockPos main = this.mainPos(state, pos);
		Direction viewersRight = state.getValue(FACING).getCounterClockWise();
		double across = (hit.x - (main.getX() + 0.5)) * viewersRight.getStepX() + (hit.z - (main.getZ() + 0.5)) * viewersRight.getStepZ();
		double up = hit.y - main.getY();
		boolean top = up >= this.pictureMiddleHeight();
		boolean right = across >= 0.0;
		return (top ? 0 : 2) + (right ? 1 : 0);
	}

	public boolean isMain(BlockState state) {
		return state.getValue(this.partProperty()) == this.layout().mainPart();
	}

	@Override
	public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
		Direction clicked = context.getClickedFace();
		Direction facing = clicked.getAxis().isHorizontal() ? clicked : context.getHorizontalDirection().getOpposite();
		Level level = context.getLevel();
		BlockPos main = context.getClickedPos();
		for (int part = 0; part < this.layout().parts() && this.takesWholeFootprint(); part++) {
			if (part == this.layout().mainPart()) {
				continue;
			}
			BlockPos pos = main.offset(this.offset(facing, part));
			if (!level.getWorldBorder().isWithinBounds(pos) || !level.isInsideBuildHeight(pos.getY()) || !level.getBlockState(pos).canBeReplaced(context)) {
				return null;
			}
		}
		return this.defaultBlockState().setValue(FACING, facing).setValue(this.partProperty(), this.layout().mainPart());
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack itemStack) {
		super.setPlacedBy(level, pos, state, by, itemStack);
		if (level.isClientSide() || !this.takesWholeFootprint()) {
			return;
		}
		Direction facing = state.getValue(FACING);
		for (int part = 0; part < this.layout().parts(); part++) {
			if (part != this.layout().mainPart()) {
				level.setBlock(pos.offset(this.offset(facing, part)), state.setValue(this.partProperty(), part), 3);
			}
		}
	}

	/** True if the neighbour position is another block of this same screen. */
	private boolean isInFootprint(BlockState state, BlockPos pos, BlockPos neighbourPos) {
		BlockPos main = this.mainPos(state, pos);
		Direction facing = state.getValue(FACING);
		for (int part = 0; part < this.layout().parts(); part++) {
			if (main.offset(this.offset(facing, part)).equals(neighbourPos)) {
				return true;
			}
		}
		return false;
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
		if ((this.takesWholeFootprint() || !this.isMain(state)) && this.isInFootprint(state, pos, neighbourPos)) {
			boolean intact = neighbourState.is(this)
				&& neighbourState.getValue(FACING) == state.getValue(FACING)
				&& this.mainPos(neighbourState, neighbourPos).equals(this.mainPos(state, pos));
			if (!intact) {
				return Blocks.AIR.defaultBlockState();
			}
		}
		return super.updateShape(state, level, ticks, pos, directionToNeighbour, neighbourPos, neighbourState, random);
	}

	@Override
	public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
		if (!level.isClientSide() && !this.isMain(state)) {
			// Only the main part drops the item, so breaking any other part breaks the main part properly.
			BlockPos main = this.mainPos(state, pos);
			BlockState mainState = level.getBlockState(main);
			if (mainState.is(this) && this.isMain(mainState)) {
				if (player.isCreative()) {
					level.setBlock(main, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
				} else {
					level.destroyBlock(main, true, player);
				}
			}
		}
		return super.playerWillDestroy(level, pos, state, player);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
		// Only with an empty hand, so the Camera Linker and block placing still work on this block.
		if (!player.getMainHandItem().isEmpty()) {
			return InteractionResult.PASS;
		}
		if (player.isSecondaryUseActive()) {
			return this.sneakUse(state, level, pos, player);
		}
		if (level.isClientSide()) {
			ClientHooks.openCameraView(this.mainPos(state, pos), this.slotAt(state, pos, hitResult.getLocation()));
		}
		return InteractionResult.SUCCESS;
	}

	/** Sneak-right-click with an empty hand. Nothing by default; the Large Wall TV changes its mount. */
	protected InteractionResult sneakUse(BlockState state, Level level, BlockPos pos, Player player) {
		return InteractionResult.PASS;
	}

	/** Every block of this screen, for changing a property on all of them at once. */
	protected java.util.List<BlockPos> footprint(BlockState state, BlockPos pos) {
		BlockPos main = this.mainPos(state, pos);
		Direction facing = state.getValue(FACING);
		java.util.List<BlockPos> blocks = new java.util.ArrayList<>();
		for (int part = 0; part < this.layout().parts(); part++) {
			blocks.add(main.offset(this.offset(facing, part)));
		}
		return blocks;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		boolean topRow = state.getValue(this.partProperty()) / this.layout().width() == this.layout().height() - 1 && this.layout().height() > 1;
		return this.partShape(state, (topRow ? this.upperShapes : this.lowerShapes).get(state.getValue(FACING)));
	}

	/** Lets a screen give some of its parts a smaller outline, such as a centred TV's half-covered side blocks. */
	protected VoxelShape partShape(BlockState state, VoxelShape fullShape) {
		return fullShape;
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return this.isMain(state) ? new ScreenBlockEntity(pos, state) : null;
	}
}
