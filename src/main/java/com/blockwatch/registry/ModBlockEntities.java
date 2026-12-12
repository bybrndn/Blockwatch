package com.blockwatch.registry;

import com.blockwatch.Blockwatch;
import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.block.entity.ConsoleBlockEntity;
import com.blockwatch.block.entity.ScreenBlockEntity;
import java.util.Set;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntityType;

public final class ModBlockEntities {
	public static final BlockEntityType<CameraBlockEntity> CAMERA = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE, Blockwatch.id("camera"), new BlockEntityType<>(CameraBlockEntity::new, Set.of(ModBlocks.DOME_CAMERA))
	);
	public static final BlockEntityType<ScreenBlockEntity> SCREEN = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE, Blockwatch.id("screen"), new BlockEntityType<>(ScreenBlockEntity::new, Set.of(ModBlocks.DESK_MONITOR, ModBlocks.WALL_TV, ModBlocks.LARGE_WALL_TV, ModBlocks.CORNER_WALL_TV, ModBlocks.CORNER_LARGE_WALL_TV))
	);

	public static final BlockEntityType<ConsoleBlockEntity> CONSOLE = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE, Blockwatch.id("console"), new BlockEntityType<>(ConsoleBlockEntity::new, Set.of(ModBlocks.CAMERA_CONSOLE))
	);

	public static final BlockEntityType<com.blockwatch.block.entity.SignalJammerBlockEntity> SIGNAL_JAMMER = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE, Blockwatch.id("signal_jammer"), new BlockEntityType<>(com.blockwatch.block.entity.SignalJammerBlockEntity::new, Set.of(ModBlocks.SIGNAL_JAMMER))
	);
	public static final BlockEntityType<com.blockwatch.block.entity.LockdownPanelBlockEntity> LOCKDOWN_PANEL = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE, Blockwatch.id("lockdown_panel"), new BlockEntityType<>(com.blockwatch.block.entity.LockdownPanelBlockEntity::new, Set.of(ModBlocks.LOCKDOWN_PANEL))
	);

	public static final BlockEntityType<com.blockwatch.block.entity.ElytraLauncherBlockEntity> ELYTRA_LAUNCHER = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE, Blockwatch.id("elytra_launcher"), new BlockEntityType<>(com.blockwatch.block.entity.ElytraLauncherBlockEntity::new, Set.of(ModBlocks.ELYTRA_LAUNCHER))
	);

	private ModBlockEntities() {
	}

	public static void init() {
	}
}
