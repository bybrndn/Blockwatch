package com.blockwatch.block;

import com.blockwatch.ClientHooks;
import com.blockwatch.block.entity.ConsoleBlockEntity;
import com.blockwatch.registry.ModItems;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * A slim camera-control keyboard. Link cameras to it with the Camera Linker, then right-click it with an empty
 * hand to take control.
 *
 * It turns 16 ways like a Desk Monitor (ROTATION, 0 = the operator stands north). It takes the front half of its
 * block, so a Desk Monitor fits behind it: right-click the keyboard with a Desk Monitor, or a Desk Monitor with the
 * keyboard. The monitor keeps its angle and its HINGE, and leans on neighbouring monitors in a curved row just like
 * a Desk Monitor does, so a curved desk stays lined up. The monitor shows whichever camera the console is on.
 * Breaking the block drops both.
 */
public class CameraConsoleBlock extends Block implements EntityBlock {
	public static final IntegerProperty ROTATION = BlockStateProperties.ROTATION_16;
	public static final EnumProperty<MonitorHinge> HINGE = DeskMonitorBlock.HINGE;
	public static final BooleanProperty MONITOR = BooleanProperty.create("monitor");
	/** Keyboard deck plus joystick, for a console whose operator stands north. */
	/** The touchscreen slab (and its two little feet at the back). */
	private static final VoxelShape KEYBOARD = Shapes.or(Block.box(1.0, 0.0, 1.0, 15.0, 1.0, 8.5), Block.box(2.0, 0.0, 8.5, 14.0, 0.5, 9.25));
	/** The desk monitor's own outline, roughly. */
	private static final VoxelShape MONITOR_SHAPE = Shapes.or(Block.box(0.0, 2.5, 9.0, 16.0, 11.0, 10.5), Block.box(6.0, 0.0, 10.0, 10.0, 8.0, 15.0));
	private static final Map<Direction, VoxelShape> SHAPES = Shapes.rotateHorizontal(KEYBOARD);
	private static final Map<Direction, VoxelShape> SHAPES_WITH_MONITOR = Shapes.rotateHorizontal(Shapes.or(KEYBOARD, MONITOR_SHAPE));
	private static final VoxelShape ANGLED = Block.box(1.0, 0.0, 1.0, 15.0, 1.0, 15.0);
	private static final VoxelShape ANGLED_WITH_MONITOR = Block.box(1.0, 0.0, 1.0, 15.0, 11.0, 15.0);

	public CameraConsoleBlock(BlockBehaviour.Properties properties) {
		super(properties);
		this.registerDefaultState(this.stateDefinition.any().setValue(ROTATION, 0).setValue(HINGE, MonitorHinge.NONE).setValue(MONITOR, false).setValue(ScreenLight.LIT, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(ROTATION, HINGE, MONITOR, ScreenLight.LIT);
	}

	/** Degrees clockwise from north that the operator side (and the monitor's screen) faces. */
	public static float angle(BlockState state) {
		return state.getValue(ROTATION) * 22.5F;
	}

	@Override
	public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
		// Facing back at the player, like a Desk Monitor.
		return this.defaultBlockState().setValue(ROTATION, RotationSegment.convertToSegment(context.getRotation()));
	}

	@Override
	protected BlockState updateShape(
		BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction directionToNeighbour,
		BlockPos neighbourPos, BlockState neighbourState, RandomSource random
	) {
		if (state.getValue(MONITOR) && directionToNeighbour.getAxis().isHorizontal()) {
			state = state.setValue(HINGE, DeskMonitorBlock.chooseHinge(level, pos, state.getValue(ROTATION)));
		}
		return super.updateShape(state, level, ticks, pos, directionToNeighbour, neighbourPos, neighbourState, random);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		boolean monitor = state.getValue(MONITOR);
		return RotationSegment.convertToDirection(state.getValue(ROTATION))
			.map(direction -> (monitor ? SHAPES_WITH_MONITOR : SHAPES).get(direction))
			.orElse(monitor ? ANGLED_WITH_MONITOR : ANGLED);
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new ConsoleBlockEntity(pos, state);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		if (stack.is(ModItems.DESK_MONITOR) && !state.getValue(MONITOR)) {
			if (!level.isClientSide()) {
				BlockState fitted = state.setValue(MONITOR, true);
				fitted = fitted.setValue(HINGE, DeskMonitorBlock.chooseHinge(level, pos, fitted.getValue(ROTATION)));
				level.setBlock(pos, fitted, Block.UPDATE_ALL);
				if (level.getBlockEntity(pos) instanceof ConsoleBlockEntity console) {
					console.updateLight();
				}
				level.playSound(null, pos, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 1.0F, 1.0F);
				stack.consume(1, player);
			}
			return InteractionResult.SUCCESS;
		}
		com.blockwatch.block.entity.ConsoleModule module = com.blockwatch.block.entity.ConsoleModule.byItem(stack.getItem());
		if (module != null && level.getBlockEntity(pos) instanceof ConsoleBlockEntity console) {
			if (!level.isClientSide()) {
				String key = "item.blockwatch." + module.id() + "_module";
				if (console.hasModule(module)) {
					player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("message.blockwatch.module_already", net.minecraft.network.chat.Component.translatable(key)));
				} else if (!console.installModule(module, player)) {
					player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("message.blockwatch.modules_full", com.blockwatch.block.entity.ConsoleModule.MAX_PER_CONSOLE));
				} else {
					level.playSound(null, pos, SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 0.8F, 1.4F);
					stack.consume(1, player);
					player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("message.blockwatch.module_installed", net.minecraft.network.chat.Component.translatable(key)));
				}
			}
			return InteractionResult.SUCCESS;
		}
		return InteractionResult.TRY_WITH_EMPTY_HAND;
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.@Nullable LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (!level.isClientSide() && placer instanceof Player player && level.getBlockEntity(pos) instanceof ConsoleBlockEntity console) {
			console.claim(player);
		}
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
		// Only with an empty hand, so the Camera Linker and block placing still work on this block.
		if (!player.getMainHandItem().isEmpty()) {
			return InteractionResult.PASS;
		}
		if (level.getBlockEntity(pos) instanceof ConsoleBlockEntity owned) {
			if (!level.isClientSide()) {
				owned.claim(player);
			}
			if (!owned.hasAccess(player)) {
				if (level.isClientSide()) {
					player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("message.blockwatch.access_denied", owned.ownerName())
						.withStyle(net.minecraft.ChatFormatting.RED));
				} else {
					level.playSound(null, pos, net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BASS.value(), net.minecraft.sounds.SoundSource.BLOCKS, 0.7F, 0.5F);
				}
				return InteractionResult.SUCCESS;
			}
		}
		if (player.isSecondaryUseActive()) {
			// Sneak with an empty hand: the module menu.
			if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof ConsoleBlockEntity console) {
				com.blockwatch.menu.ConsoleModuleMenu.open(serverPlayer, console);
			}
			return InteractionResult.SUCCESS;
		}
		if (level.isClientSide()) {
			ClientHooks.openConsole(pos);
		}
		return InteractionResult.SUCCESS;
	}
}
