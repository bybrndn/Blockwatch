package com.blockwatch.registry;

import com.blockwatch.Blockwatch;
import com.blockwatch.block.CameraConsoleBlock;
import com.blockwatch.block.DeskMonitorBlock;
import com.blockwatch.block.DomeCameraBlock;
import com.blockwatch.block.LargeWallTvBlock;
import com.blockwatch.block.WallTvBlock;
import java.util.function.Function;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

public final class ModBlocks {
	public static final Block DOME_CAMERA = register("dome_camera", DomeCameraBlock::new, deviceProperties().strength(0.8F));
	public static final Block DESK_MONITOR = register("desk_monitor", DeskMonitorBlock::new, screenProperties().strength(1.0F));
	public static final Block WALL_TV = register("wall_tv", WallTvBlock::new, screenProperties().strength(1.0F));
	public static final Block LARGE_WALL_TV = register("large_wall_tv", LargeWallTvBlock::new, screenProperties().strength(1.0F));
	/** Corner versions of the two TVs; placed by sneaking with the normal TV item, which they drop. */
	public static final Block CORNER_WALL_TV = register("corner_wall_tv", com.blockwatch.block.CornerTvBlock::small, screenProperties().strength(1.0F));
	public static final Block CORNER_LARGE_WALL_TV = register("corner_large_wall_tv", com.blockwatch.block.CornerTvBlock::large, screenProperties().strength(1.0F));
	public static final Block CAMERA_CONSOLE = register("camera_console", CameraConsoleBlock::new, screenProperties().strength(1.5F));

	private ModBlocks() {
	}

	public static final Block LOCKDOWN_PANEL = register("lockdown_panel", com.blockwatch.block.LockdownPanelBlock::new,
		BlockBehaviour.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.METAL).strength(1.5F).noOcclusion()
			.sound(net.minecraft.world.level.block.SoundType.METAL).lightLevel(state -> state.getValue(com.blockwatch.block.LockdownPanelBlock.ACTIVE) ? 7 : 2));
	public static final Block SIGNAL_JAMMER = register("signal_jammer", com.blockwatch.block.SignalJammerBlock::new,
		BlockBehaviour.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.COLOR_BLACK).strength(1.0F).noOcclusion()
			.sound(net.minecraft.world.level.block.SoundType.METAL).lightLevel(state -> state.getValue(com.blockwatch.block.SignalJammerBlock.OPEN) ? 6 : 0));
	/** Holds elytras and rockets; sends an elytra after a falling player who carries a bound Elytra Tracker. */
	public static final Block ELYTRA_LAUNCHER = register("elytra_launcher", com.blockwatch.block.ElytraLauncherBlock::new,
		BlockBehaviour.Properties.of().mapColor(net.minecraft.world.level.material.MapColor.METAL).strength(3.0F, 6.0F).noOcclusion()
			.sound(net.minecraft.world.level.block.SoundType.METAL).lightLevel(state -> state.getValue(com.blockwatch.block.ElytraLauncherBlock.OPEN) ? 8 : 0));
	/** The invisible solid part of a closed shutter, placed in open gaps. Not an item. */
	public static final Block SHIELD_BARRIER = register("shield_barrier", com.blockwatch.block.ShieldBarrierBlock::new,
		BlockBehaviour.Properties.of().strength(-1.0F, 3600000.0F).noLootTable().noOcclusion().pushReaction(net.minecraft.world.level.material.PushReaction.IMMOVEABLE)
			.isValidSpawn((state, level, pos, type) -> false).isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos, box) -> false));

	private static BlockBehaviour.Properties deviceProperties() {
		return BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).sound(SoundType.METAL).noOcclusion();
	}

	/** Screens glow a little while they show a camera. */
	private static BlockBehaviour.Properties screenProperties() {
		return deviceProperties().lightLevel(com.blockwatch.block.ScreenLight::emission);
	}

	private static Block register(String name, Function<BlockBehaviour.Properties, Block> factory, BlockBehaviour.Properties properties) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, Blockwatch.id(name));
		Block block = factory.apply(properties.setId(key));
		return Registry.register(BuiltInRegistries.BLOCK, key, block);
	}

	public static void init() {
	}
}
