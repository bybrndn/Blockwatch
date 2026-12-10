package com.blockwatch.block;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * A Wall TV or Large Wall TV hung diagonally across an inside corner, turned 45° so both ends touch the walls.
 * Placed by sneaking while placing the normal TV item; it faces you.
 *
 * Geometry is worked out for one orientation (FACING east: the corner is the north-west corner of the main block,
 * the screen faces south-east) and turned for the others. The main block (part 0) is the corner block; the other
 * parts are the blocks the diagonal screen passes through, so every bit of the screen can be clicked.
 * The TV itself (frame and picture) is drawn by ScreenRenderer; these blocks' models are invisible.
 */
public class CornerTvBlock extends MultiblockScreenBlock {
	/** Sizes, in model pixels, of the TV this corner version is made from (its north-facing frame). */
	public record Size(
		float width, float bottom, float top, float back, float thickness, int layers, int cameraSlots, IntegerProperty part,
		float[] layerBottoms, float[] layerTops
	) {
		/** The back of the screen runs along x + z = backLine (from the corner, in pixels): its ends then touch both walls. */
		public float backLine() {
			return this.width / Mth.SQRT_OF_TWO;
		}
	}

	/** The Large Wall TV's screen: 48 wide, 1 to 26 pixels up, back at z 14.1. Two layers of blocks. */
	public static final Size LARGE = new Size(48.0F, 1.0F, 26.0F, 14.1F, 1.0F, 2, 4, IntegerProperty.create("part", 0, 11),
		new float[] {1.0F, 0.0F}, new float[] {16.0F, 10.0F});
	/** The Wall TV: 32 wide, 0.5 to 15.5 up, back at z 16. One layer. */
	public static final Size SMALL = new Size(32.0F, 0.5F, 15.5F, 16.0F, 1.0F, 1, 1, IntegerProperty.create("part", 0, 2),
		new float[] {0.5F}, new float[] {15.5F});

	public static final EnumProperty<TvMount> MOUNT = LargeWallTvBlock.MOUNT;
	/** How far the TV tilts forward, like the Large Wall TV's tilted mount. */
	private static final float TILT = TvMount.TILT_DEGREES;

	private final Size size;
	private final IntegerProperty partProperty;
	/** Cells (dx, dz) in the reference orientation; index 0 is the main block. */
	private final List<int[]> cells;
	private final Layout layout;
	/** Shapes by facing, part and tilted. */
	private final Map<Direction, VoxelShape[][]> shapes = new EnumMap<>(Direction.class);

	/** Size must be passed through a static so the parent constructor can read it. */
	private static Size constructing;

	public static CornerTvBlock large(BlockBehaviour.Properties properties) {
		constructing = LARGE;
		return new CornerTvBlock(properties);
	}

	public static CornerTvBlock small(BlockBehaviour.Properties properties) {
		constructing = SMALL;
		return new CornerTvBlock(properties);
	}

	private CornerTvBlock(BlockBehaviour.Properties properties) {
		super(properties, 1.0, 16.0);
		this.size = constructing;
		this.partProperty = this.size.part();
		this.cells = cellsFor(this.size);
		this.layout = new Layout(this.cells.size(), this.size.layers(), 0);
		for (Direction facing : Direction.Plane.HORIZONTAL) {
			VoxelShape[][] byPart = new VoxelShape[this.layout.parts()][2];
			for (int part = 0; part < this.layout.parts(); part++) {
				for (int tilted = 0; tilted < 2; tilted++) {
					byPart[part][tilted] = this.buildShape(facing, part, tilted == 1);
				}
			}
			this.shapes.put(facing, byPart);
		}
	}

	public Size size() {
		return this.size;
	}

	@Override
	public Layout layout() {
		// Read while the parent constructor runs too, before the fields are set.
		return this.layout != null ? this.layout : new Layout(cellsFor(constructing).size(), constructing.layers(), 0);
	}

	@Override
	public IntegerProperty partProperty() {
		return this.partProperty != null ? this.partProperty : constructing.part();
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(MOUNT);
	}

	@Override
	public int cameraSlots() {
		return this.size.cameraSlots();
	}

	/** The blocks the screen passes through, plus the corner block, in the reference orientation. */
	private static List<int[]> cellsFor(Size size) {
		List<int[]> cells = new ArrayList<>();
		cells.add(new int[] {0, 0});
		float min = size.backLine() - 0.5F;
		float max = size.backLine() + size.thickness() * Mth.SQRT_OF_TWO + 7.0F;
		for (int dx = 0; dx <= 2; dx++) {
			for (int dz = 0; dz <= 2; dz++) {
				if (dx == 0 && dz == 0) {
					continue;
				}
				float lo = 16.0F * (dx + dz);
				float hi = lo + 32.0F;
				// Only cells on the screen's side of the line, within the stretch between the two walls.
				if (hi >= min && lo <= max) {
					cells.add(new int[] {dx, dz});
				}
			}
		}
		return cells;
	}

	/** Turns the reference orientation (FACING east) to this facing: quarter turns clockwise seen from above. */
	public static int turns(Direction facing) {
		return switch (facing) {
			case SOUTH -> 1;
			case WEST -> 2;
			case NORTH -> 3;
			default -> 0;
		};
	}

	@Override
	protected BlockPos offset(Direction facing, int part) {
		int[] cell = this.cellsOrBuilding().get(part % this.cellsOrBuilding().size());
		int layer = part / this.cellsOrBuilding().size();
		int x = cell[0];
		int z = cell[1];
		for (int i = 0; i < turns(facing); i++) {
			int t = x;
			x = -z;
			z = t;
		}
		return new BlockPos(x, layer, z);
	}

	private List<int[]> cellsOrBuilding() {
		return this.cells != null ? this.cells : cellsFor(constructing);
	}

	/** The diagonal slab of screen inside one part's block, built from thin steps. */
	private VoxelShape buildShape(Direction facing, int part, boolean tilted) {
		int[] cell = this.cells.get(part % this.cells.size());
		int layer = part / this.cells.size();
		float bottom = this.size.layerBottoms()[layer];
		float top = this.size.layerTops()[layer];
		float line = this.size.backLine();
		float front = line + this.size.thickness() * Mth.SQRT_OF_TWO;
		if (tilted) {
			// The tilted TV leans out at the top; give the upper part of the outline room for that.
			front += (layer == 0 ? 2.6F : 4.5F) * Mth.SQRT_OF_TWO;
		}
		VoxelShape shape = Shapes.empty();
		float cellX = 16.0F * cell[0];
		float cellZ = 16.0F * cell[1];
		for (float x0 = 0.0F; x0 < 16.0F; x0 += 2.0F) {
			float x1 = x0 + 2.0F;
			float worldX0 = cellX + x0;
			float worldX1 = cellX + x1;
			float z0 = Math.max(0.0F, line - 0.5F - worldX1 - cellZ);
			float z1 = Math.min(16.0F, front + 0.5F - worldX0 - cellZ);
			if (z1 - z0 > 0.01F) {
				shape = Shapes.or(shape, turnedBox(x0, bottom, z0, x1, top, z1, turns(facing)));
			}
		}
		// The corner block behind a large TV has no screen in it: no outline, nothing to bump into.
		return shape.isEmpty() ? Shapes.empty() : shape.optimize();
	}

	/** A box in block pixels, turned clockwise about the block's centre. */
	private static VoxelShape turnedBox(float x0, float y0, float z0, float x1, float y1, float z1, int turns) {
		for (int i = 0; i < turns; i++) {
			float nx0 = 16.0F - z1;
			float nx1 = 16.0F - z0;
			z0 = x0;
			z1 = x1;
			x0 = nx0;
			x1 = nx1;
		}
		return Block.box(x0, y0, z0, x1, y1, z1);
	}

	@Override
	protected VoxelShape partShape(BlockState state, VoxelShape fullShape) {
		VoxelShape[][] byPart = this.shapes.get(state.getValue(FACING));
		return byPart[state.getValue(this.partProperty)][state.getValue(MOUNT) == TvMount.TILTED ? 1 : 0];
	}

	@Override
	public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
		// Face the player: of the four diagonals, the one closest to pointing back at them. The player's yaw, read as a
		// compass angle (clockwise from north), already points from where they look back towards them.
		float towardPlayer = context.getRotation();
		int k = Math.floorMod(Math.round((towardPlayer - 45.0F) / 90.0F), 4);
		// k: 0 faces north-east, 1 south-east (the reference, FACING east), 2 south-west, 3 north-west.
		Direction facing = switch (k) {
			case 0 -> Direction.NORTH;
			case 1 -> Direction.EAST;
			case 2 -> Direction.SOUTH;
			default -> Direction.WEST;
		};
		BlockPos main = context.getClickedPos();
		Level level = context.getLevel();
		for (int part = 1; part < this.layout.parts(); part++) {
			BlockPos pos = main.offset(this.offset(facing, part));
			if (!level.getWorldBorder().isWithinBounds(pos) || !level.isInsideBuildHeight(pos.getY()) || !level.getBlockState(pos).canBeReplaced(context)) {
				return null;
			}
		}
		return this.defaultBlockState().setValue(FACING, facing).setValue(this.partProperty, 0).setValue(MOUNT, TvMount.STANDARD);
	}

	/**
	 * Which quarter of the screen a click is in. The hit point is turned back into the TV's own frame
	 * (across the screen and up), ignoring the tilt, which moves it very little.
	 */
	@Override
	public int slotAt(BlockState state, BlockPos pos, Vec3 hit) {
		if (this.cameraSlots() < 4) {
			return 0;
		}
		BlockPos main = this.mainPos(state, pos);
		// Into the main block's pixels, then turned back to the reference orientation.
		double x = (hit.x - main.getX()) * 16.0;
		double z = (hit.z - main.getZ()) * 16.0;
		for (int i = 0; i < turns(state.getValue(FACING)); i++) {
			double nx = z;
			double nz = 16.0 - x;
			x = nx;
			z = nz;
		}
		// Across the screen: the viewer faces north-west, so their right is north-east (x up, z down).
		double across = (x - z) / Mth.SQRT_OF_TWO;
		double up = (hit.y - main.getY()) * 16.0;
		boolean top = up >= (this.size.bottom() + this.size.top()) / 2.0;
		boolean right = across >= 0.0;
		return (top ? 0 : 2) + (right ? 1 : 0);
	}

	@Override
	protected InteractionResult sneakUse(BlockState state, Level level, BlockPos pos, Player player) {
		if (!level.isClientSide()) {
			TvMount next = state.getValue(MOUNT) == TvMount.TILTED ? TvMount.STANDARD : TvMount.TILTED;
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
