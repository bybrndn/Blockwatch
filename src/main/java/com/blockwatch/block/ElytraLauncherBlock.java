package com.blockwatch.block;

import com.blockwatch.block.entity.ElytraLauncherBlockEntity;
import com.blockwatch.registry.ModComponents;
import com.blockwatch.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * Elytra Launcher: a pad that holds up to four elytras and a stock of firework rockets. Right-click it with an Elytra
 * Tracker to bind the tracker to it. Right-click with an elytra or rockets to load it. When a bound tracker's
 * owner falls in range, the hatch opens and an elytra shoots out to catch them (see ElytraRedeploy).
 * It needs open sky above it. Right-click with an empty hand to see what it holds; sneak-click to take an elytra out.
 */
public class ElytraLauncherBlock extends Block implements EntityBlock {
	/** The hatch is open: an elytra has just gone out. Shuts again by itself. */
	public static final BooleanProperty OPEN = BooleanProperty.create("open");
	private static final VoxelShape SHAPE = Block.box(0.0, 0.0, 0.0, 16.0, 10.0, 16.0);
	private static final int CLOSE_AFTER_TICKS = 50;

	public ElytraLauncherBlock(BlockBehaviour.Properties properties) {
		super(properties);
		this.registerDefaultState(this.stateDefinition.any().setValue(OPEN, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(OPEN);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new ElytraLauncherBlockEntity(pos, state);
	}

	/** Opens the hatch for a launch; it shuts again after a couple of seconds. */
	public static void openHatch(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.getBlock() instanceof ElytraLauncherBlock block) {
			level.setBlock(pos, state.setValue(OPEN, true), Block.UPDATE_ALL);
			level.scheduleTick(pos, block, CLOSE_AFTER_TICKS);
			level.playSound(null, pos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 1.0F, 1.4F);
		}
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (state.getValue(OPEN)) {
			level.setBlock(pos, state.setValue(OPEN, false), Block.UPDATE_ALL);
			level.playSound(null, pos, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.8F, 1.5F);
		}
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		boolean tracker = stack.is(ModItems.ELYTRA_TRACKER);
		boolean rockets = stack.is(Items.FIREWORK_ROCKET);
		boolean elytra = !stack.isEmpty() && (stack.is(Items.ELYTRA) || LivingEntity.canGlideUsing(stack, EquipmentSlot.CHEST));
		if (!tracker && !rockets && !elytra) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (tracker) {
			stack.set(ModComponents.LINKED_LAUNCHER, GlobalPos.of(level.dimension(), pos.immutable()));
			level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.8F, 1.6F);
			player.sendOverlayMessage(Component.translatable("message.blockwatch.tracker_bound", pos.getX(), pos.getY(), pos.getZ()));
			return InteractionResult.SUCCESS;
		}
		if (!(level.getBlockEntity(pos) instanceof ElytraLauncherBlockEntity launcher)) {
			return InteractionResult.SUCCESS;
		}
		if (rockets) {
			int wanted = player.isSecondaryUseActive() ? 1 : stack.getCount();
			int added = launcher.addRockets(wanted);
			if (added == 0) {
				player.sendOverlayMessage(Component.translatable("message.blockwatch.launcher_rockets_full", ElytraLauncherBlockEntity.MAX_ROCKETS));
			} else {
				stack.consume(added, player);
				level.playSound(null, pos, SoundEvents.CHISELED_BOOKSHELF_INSERT, SoundSource.BLOCKS, 0.8F, 1.2F);
				player.sendOverlayMessage(Component.translatable("message.blockwatch.launcher_rockets", launcher.rockets(), ElytraLauncherBlockEntity.MAX_ROCKETS));
			}
			return InteractionResult.SUCCESS;
		}
		if (!LivingEntity.canGlideUsing(stack, EquipmentSlot.CHEST)) {
			player.sendOverlayMessage(Component.translatable("message.blockwatch.launcher_broken_elytra"));
		} else if (!launcher.addElytra(stack)) {
			player.sendOverlayMessage(Component.translatable("message.blockwatch.launcher_elytra_full", ElytraLauncherBlockEntity.MAX_ELYTRAS));
		} else {
			stack.consume(1, player);
			level.playSound(null, pos, SoundEvents.ARMOR_EQUIP_ELYTRA.value(), SoundSource.BLOCKS, 0.9F, 1.0F);
			player.sendOverlayMessage(Component.translatable("message.blockwatch.launcher_elytra", launcher.elytraCount(), ElytraLauncherBlockEntity.MAX_ELYTRAS));
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (!player.getMainHandItem().isEmpty()) {
			return InteractionResult.PASS;
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (!(level.getBlockEntity(pos) instanceof ElytraLauncherBlockEntity launcher)) {
			return InteractionResult.SUCCESS;
		}
		if (player.isSecondaryUseActive()) {
			ItemStack out = launcher.takeLastElytra();
			if (out.isEmpty()) {
				player.sendOverlayMessage(Component.translatable("message.blockwatch.launcher_no_elytra_to_take"));
			} else if (!player.getInventory().add(out)) {
				player.spawnAtLocation((ServerLevel) level, out);
			}
			return InteractionResult.SUCCESS;
		}
		Component status = Component.translatable("message.blockwatch.launcher_status." + launcher.status().name().toLowerCase(java.util.Locale.ROOT));
		player.sendOverlayMessage(Component.translatable("message.blockwatch.launcher_status", launcher.elytraCount(), ElytraLauncherBlockEntity.MAX_ELYTRAS, launcher.rockets(), status));
		return InteractionResult.SUCCESS;
	}
}
