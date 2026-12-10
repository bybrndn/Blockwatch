package com.blockwatch.block;

import com.blockwatch.ClientHooks;
import com.blockwatch.block.entity.SignalJammerBlockEntity;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * Signal Jammer: a hacker laptop. Right-click to open it and bring up its terminal: scan for cameras within range and
 * jam them (their feeds turn to static). Sneak-right-click to open or shut the lid; it stays how you leave it.
 */
public class SignalJammerBlock extends HorizontalDirectionalBlock implements EntityBlock {
	public static final BooleanProperty OPEN = BooleanProperty.create("open");
	private static final Map<Direction, VoxelShape> CLOSED = Shapes.rotateHorizontal(Block.box(1.5, 0.0, 2.0, 14.5, 1.5, 12.0));
	private static final Map<Direction, VoxelShape> OPENED = Shapes.rotateHorizontal(
		Shapes.or(Block.box(1.5, 0.0, 2.0, 14.5, 0.75, 12.0), Block.box(1.5, 0.5, 11.5, 14.5, 9.5, 15.5)));

	public SignalJammerBlock(BlockBehaviour.Properties properties) {
		super(properties);
		this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(OPEN, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, OPEN);
	}

	@Override
	public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
		// The screen faces the player.
		return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return (state.getValue(OPEN) ? OPENED : CLOSED).get(state.getValue(FACING));
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		boolean open = state.getValue(OPEN);
		if (player.isSecondaryUseActive()) {
			// Sneak: just open or shut the lid.
			if (!level.isClientSide()) {
				level.setBlock(pos, state.setValue(OPEN, !open), 3);
				level.playSound(null, pos, open ? SoundEvents.CHISELED_BOOKSHELF_INSERT : SoundEvents.CHISELED_BOOKSHELF_PICKUP, SoundSource.BLOCKS, 0.8F, open ? 1.2F : 1.3F);
			}
			return InteractionResult.SUCCESS;
		}
		if (level.isClientSide()) {
			ClientHooks.openJammer(pos);
		} else if (level.getBlockEntity(pos) instanceof SignalJammerBlockEntity jammer) {
			jammer.used();
			if (!open) {
				level.setBlock(pos, state.setValue(OPEN, true), 3);
				level.playSound(null, pos, SoundEvents.CHISELED_BOOKSHELF_PICKUP, SoundSource.BLOCKS, 0.8F, 1.3F);
			}
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new SignalJammerBlockEntity(pos, state);
	}

	@Override
	public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		if (level.isClientSide() || type != com.blockwatch.registry.ModBlockEntities.SIGNAL_JAMMER) {
			return null;
		}
		return (tickLevel, tickPos, tickState, blockEntity) -> SignalJammerBlockEntity.serverTick(tickLevel, tickPos, tickState, (SignalJammerBlockEntity) blockEntity);
	}
}
