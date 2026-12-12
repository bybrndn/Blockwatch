package com.blockwatch.client;

import com.blockwatch.Blockwatch;
import com.blockwatch.ClientHooks;
import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.block.entity.ConsoleBlockEntity;
import com.blockwatch.client.feed.AimOverride;
import com.blockwatch.client.screen.ConsoleScreen;
import com.blockwatch.client.config.BlockwatchConfig;
import com.blockwatch.client.feed.FeedManager;
import com.blockwatch.client.render.ScreenRenderer;
import com.blockwatch.block.entity.ScreenBlockEntity;
import com.blockwatch.client.screen.CameraSettingsScreen;
import com.blockwatch.client.screen.CameraViewScreen;
import com.blockwatch.client.screen.FeedSettingsScreen;
import com.blockwatch.registry.ModBlockEntities;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

public class BlockwatchClient implements ClientModInitializer {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Blockwatch.id("blockwatch"));
	private static KeyMapping openSettingsKey;
	/** Chat closes itself after a command runs, so the settings screen opens on the next tick instead. */
	private static boolean openSettingsNextTick;

	@Override
	public void onInitializeClient() {
		BlockwatchConfig.load();

		BlockEntityRendererRegistry.register(ModBlockEntities.SCREEN, context -> new ScreenRenderer());
		BlockEntityRendererRegistry.register(ModBlockEntities.CONSOLE, context -> new com.blockwatch.client.render.ConsoleRenderer());
		net.minecraft.client.gui.screens.MenuScreens.register(com.blockwatch.registry.ModMenus.CONSOLE_MODULES, com.blockwatch.client.screen.ConsoleModuleScreen::new);
		net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(com.blockwatch.registry.ModEntities.BLAST_SHIELD, com.blockwatch.client.render.BlastShieldRenderer::new);
		net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(com.blockwatch.registry.ModEntities.ELYTRA_DRONE, com.blockwatch.client.render.ElytraDroneRenderer::new);
		BlockEntityRendererRegistry.register(ModBlockEntities.SIGNAL_JAMMER, context -> new com.blockwatch.client.render.JammerRenderer());
		BlockEntityRendererRegistry.register(ModBlockEntities.LOCKDOWN_PANEL, context -> new com.blockwatch.client.render.LockdownPanelRenderer());

		ClientHooks.setCameraSettingsOpener(pos -> {
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof CameraBlockEntity camera) {
				minecraft.gui.setScreen(new CameraSettingsScreen(camera));
			}
		});

		ClientHooks.setCameraViewOpener((screenPos, slot) -> {
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft.level == null || minecraft.player == null) {
				return;
			}
			BlockPos cameraPos = minecraft.level.getBlockEntity(screenPos) instanceof ScreenBlockEntity screen ? screen.cameraForView(slot) : null;
			if (cameraPos != null && minecraft.level.getBlockEntity(cameraPos) instanceof CameraBlockEntity) {
				minecraft.gui.setScreen(new CameraViewScreen(cameraPos));
			} else {
				minecraft.player.sendOverlayMessage(Component.translatable("message.blockwatch.nothing_to_view"));
			}
		});

		ClientHooks.setShieldToolHeld(() -> {
			net.minecraft.world.entity.player.Player player = net.minecraft.client.Minecraft.getInstance().player;
			return player != null && (isShieldTool(player.getMainHandItem()) || isShieldTool(player.getOffhandItem()));
		});
		ClientHooks.setJammerOpener(pos -> Minecraft.getInstance().gui.setScreen(new com.blockwatch.client.screen.JammerScreen(pos)));
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(com.blockwatch.network.JammerPayloads.Result.TYPE, (payload, context) -> {
			if (Minecraft.getInstance().gui.screen() instanceof com.blockwatch.client.screen.JammerScreen screen) {
				screen.onResult(payload);
			}
		});
		ClientHooks.setConsoleOpener(pos -> {
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft.level == null || minecraft.player == null) {
				return;
			}
			if (minecraft.level.getBlockEntity(pos) instanceof ConsoleBlockEntity console && !console.getCameras().isEmpty()) {
				minecraft.gui.setScreen(new ConsoleScreen(pos, console.getCameras()));
			} else {
				minecraft.player.sendOverlayMessage(Component.translatable("message.blockwatch.console_no_cameras"));
			}
		});

		openSettingsKey = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.blockwatch.settings", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), CATEGORY)
		);

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
			ClientCommands.literal("blockwatch").executes(context -> {
				openSettingsNextTick = true;
				return 1;
			})
		));

		ClientTickEvents.END_CLIENT_TICK.register(minecraft -> {
			while (openSettingsKey.consumeClick()) {
				openSettingsNextTick = true;
			}
			if (openSettingsNextTick && minecraft.gui.screen() == null) {
				openSettingsNextTick = false;
				minecraft.gui.setScreen(new FeedSettingsScreen(null));
			}
		});

		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientBlockEntityEvents.BLOCK_ENTITY_LOAD.register((blockEntity, level) -> {
			if (blockEntity instanceof CameraBlockEntity) {
				com.blockwatch.client.feed.PlaybackRecorder.cameraLoaded(blockEntity.getBlockPos());
			}
		});
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((blockEntity, level) -> {
			if (blockEntity instanceof CameraBlockEntity) {
				com.blockwatch.client.feed.PlaybackRecorder.cameraUnloaded(blockEntity.getBlockPos());
			}
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, minecraft) -> minecraft.execute(() -> {
			FeedManager.get().clear();
			ScreenRenderer.clearTracks();
			AimOverride.clear();
			com.blockwatch.client.feed.Tracking.clear();
			com.blockwatch.client.feed.ClientFollow.clear();
			com.blockwatch.client.feed.PlaybackRecorder.clear();
		}));
	}

	private static boolean isShieldTool(net.minecraft.world.item.ItemStack stack) {
		return stack.getItem() instanceof com.blockwatch.item.CameraLinkerItem || stack.getItem() instanceof com.blockwatch.item.BlastShieldItem;
	}
}
