package com.blockwatch;

import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.block.entity.ConsoleBlockEntity;
import com.blockwatch.network.ConsoleAimPayload;
import com.blockwatch.network.ConsoleScanPayload;
import com.blockwatch.network.ConsoleFollowPayload;
import com.blockwatch.network.ConsoleMutePayload;
import com.blockwatch.network.UpdateCameraPayload;
import com.blockwatch.registry.ModBlockEntities;
import com.blockwatch.registry.ModBlocks;
import com.blockwatch.registry.ModComponents;
import com.blockwatch.registry.ModItems;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Blockwatch implements ModInitializer {
	public static final String MOD_ID = "blockwatch";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	/** Players must be this close to a camera to change its settings. */
	private static final double MAX_EDIT_DISTANCE_SQR = 10.0 * 10.0;
	/** Screens that loaded this tick and may need their light switched on; handled at the end of the tick. */
	private static final java.util.Map<net.minecraft.server.level.ServerLevel, java.util.Set<net.minecraft.core.BlockPos>> PENDING_LIGHT = new java.util.HashMap<>();

	/**
	 * Can this player change things at pos? Close enough, not a spectator, and the chunk already loaded, so a
	 * packet can never make the server load or generate far-away chunks.
	 */
	private static boolean canReach(ServerPlayer player, net.minecraft.core.BlockPos pos) {
		return !player.isSpectator()
			&& player.level().isLoaded(pos)
			&& player.distanceToSqr(Vec3.atCenterOf(pos)) <= MAX_EDIT_DISTANCE_SQR;
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		ModBlocks.init();
		ModItems.init();
		ModBlockEntities.init();
		ModComponents.init();
		com.blockwatch.registry.ModEntities.init();
		com.blockwatch.registry.ModMenus.init();
		com.blockwatch.shield.ShieldProtection.init();
		com.blockwatch.redeploy.ElytraRedeploy.init();
		BlockwatchServerConfig.load();

		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, id("blockwatch"), FabricCreativeModeTab.builder()
			.title(Component.translatable("itemGroup.blockwatch"))
			.icon(() -> new ItemStack(ModItems.DOME_CAMERA))
			.displayItems((parameters, output) -> {
				output.accept(ModItems.DOME_CAMERA);
				output.accept(ModItems.CAMERA_LINKER);
				output.accept(ModItems.DESK_MONITOR);
				output.accept(ModItems.WALL_TV);
				output.accept(ModItems.LARGE_WALL_TV);
				output.accept(ModItems.CAMERA_CONSOLE);
				output.accept(ModItems.TRACKING_MODULE);
				output.accept(ModItems.NIGHT_VISION_MODULE);
				output.accept(ModItems.PLAYBACK_MODULE);
				output.accept(ModItems.THERMAL_MODULE);
				output.accept(ModItems.ALERT_MODULE);
				output.accept(ModItems.ENCRYPTION_MODULE);
				output.accept(ModItems.LOCKDOWN_PANEL);
				output.accept(ModItems.BLAST_SHIELD);
				output.accept(ModItems.SENTINEL_BLAST_SHIELD);
				output.accept(ModItems.BREACH_CUTTER);
				output.accept(ModItems.ACCESS_CARD);
				output.accept(ModItems.SIGNAL_JAMMER);
				output.accept(ModItems.ELYTRA_TRACKER);
				output.accept(ModItems.ELYTRA_LAUNCHER);
			})
			.build());

		PayloadTypeRegistry.serverboundPlay().register(UpdateCameraPayload.TYPE, UpdateCameraPayload.STREAM_CODEC);
		ServerPlayNetworking.registerGlobalReceiver(UpdateCameraPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			if (!canReach(player, payload.pos())) {
				return;
			}
			if (player.level().getBlockEntity(payload.pos()) instanceof CameraBlockEntity camera) {
				// The motion alarm is set from a Camera Console now (ConsoleMotionPayload); payload.motion() is ignored.
				camera.updateSettings(payload.name(), payload.yaw(), payload.pitch(), payload.fov());
			}
		});

		PayloadTypeRegistry.serverboundPlay().register(ConsoleAimPayload.TYPE, ConsoleAimPayload.STREAM_CODEC);
		ServerPlayNetworking.registerGlobalReceiver(ConsoleAimPayload.TYPE, (payload, context) -> {
			// Aim changes from a console only need the player at the console, not at the camera,
			// but only for cameras that are linked to that console.
			ServerPlayer player = context.player();
			if (!canReach(player, payload.console()) || !player.level().isLoaded(payload.camera())) {
				return;
			}
			if (!(player.level().getBlockEntity(payload.console()) instanceof ConsoleBlockEntity console) || !console.hasCamera(payload.camera()) || !console.hasAccess(player)) {
				return;
			}
			if (player.level().getBlockEntity(payload.camera()) instanceof CameraBlockEntity camera) {
				float[] aim = CameraBlockEntity.limitAim(camera.getBlockState(), payload.yaw(), payload.pitch());
				camera.updateSettings(camera.getName(), aim[0], aim[1], payload.fov());
			}
		});

		PayloadTypeRegistry.serverboundPlay().register(ConsoleScanPayload.TYPE, ConsoleScanPayload.STREAM_CODEC);
		ServerPlayNetworking.registerGlobalReceiver(ConsoleScanPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			if (!canReach(player, payload.console()) || !player.level().isLoaded(payload.camera())) {
				return;
			}
			if (!(player.level().getBlockEntity(payload.console()) instanceof ConsoleBlockEntity console) || !console.hasCamera(payload.camera()) || !console.hasAccess(player)) {
				return;
			}
			if (player.level().getBlockEntity(payload.camera()) instanceof CameraBlockEntity camera) {
				camera.setScanning(payload.scan());
			}
		});

		PayloadTypeRegistry.serverboundPlay().register(ConsoleFollowPayload.TYPE, ConsoleFollowPayload.STREAM_CODEC);
		ServerPlayNetworking.registerGlobalReceiver(ConsoleFollowPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			if (!canReach(player, payload.console()) || !player.level().isLoaded(payload.camera())) {
				return;
			}
			if (!(player.level().getBlockEntity(payload.console()) instanceof ConsoleBlockEntity console) || !console.hasCamera(payload.camera()) || !console.hasAccess(player)) {
				return;
			}
			if (player.level().getBlockEntity(payload.camera()) instanceof CameraBlockEntity camera) {
				camera.setFollowing(payload.follow());
			}
		});

		PayloadTypeRegistry.serverboundPlay().register(ConsoleMutePayload.TYPE, ConsoleMutePayload.STREAM_CODEC);
		ServerPlayNetworking.registerGlobalReceiver(ConsoleMutePayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			if (canReach(player, payload.console())
				&& player.level().getBlockEntity(payload.console()) instanceof ConsoleBlockEntity console && console.hasCamera(payload.camera()) && console.hasAccess(player)) {
				console.setMuted(payload.camera(), payload.mute());
			}
		});

		PayloadTypeRegistry.serverboundPlay().register(com.blockwatch.network.ConsoleMotionPayload.TYPE, com.blockwatch.network.ConsoleMotionPayload.STREAM_CODEC);
		ServerPlayNetworking.registerGlobalReceiver(com.blockwatch.network.ConsoleMotionPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			if (canReach(player, payload.console())
				&& player.level().getBlockEntity(payload.console()) instanceof ConsoleBlockEntity console && console.hasCamera(payload.camera()) && console.hasAccess(player)
				&& player.level().isLoaded(payload.camera()) && player.level().getBlockEntity(payload.camera()) instanceof CameraBlockEntity camera) {
				camera.setMotionMode(CameraBlockEntity.MotionMode.byIndex(payload.mode()));
			}
		});

		PayloadTypeRegistry.serverboundPlay().register(com.blockwatch.network.ConsoleModuleTogglePayload.TYPE, com.blockwatch.network.ConsoleModuleTogglePayload.STREAM_CODEC);
		ServerPlayNetworking.registerGlobalReceiver(com.blockwatch.network.ConsoleModuleTogglePayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			com.blockwatch.block.entity.ConsoleModule module = com.blockwatch.block.entity.ConsoleModule.byId(payload.module());
			if (module != null && canReach(player, payload.console())
				&& player.level().getBlockEntity(payload.console()) instanceof ConsoleBlockEntity console && console.hasCamera(payload.camera()) && console.hasAccess(player)) {
				console.setCameraModule(payload.camera(), module, payload.on());
			}
		});

		PayloadTypeRegistry.serverboundPlay().register(com.blockwatch.network.OpenModulesPayload.TYPE, com.blockwatch.network.OpenModulesPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(com.blockwatch.network.JammerPayloads.Scan.TYPE, com.blockwatch.network.JammerPayloads.Scan.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(com.blockwatch.network.JammerPayloads.Jam.TYPE, com.blockwatch.network.JammerPayloads.Jam.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(com.blockwatch.network.JammerPayloads.Result.TYPE, com.blockwatch.network.JammerPayloads.Result.STREAM_CODEC);
		ServerPlayNetworking.registerGlobalReceiver(com.blockwatch.network.JammerPayloads.Scan.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			if (canReach(player, payload.jammer()) && player.level().getBlockEntity(payload.jammer()) instanceof com.blockwatch.block.entity.SignalJammerBlockEntity jammer) {
				jammer.used();
				ServerPlayNetworking.send(player, new com.blockwatch.network.JammerPayloads.Result(payload.jammer(), jammer.scan(player), jammer.cooldownUntil(), -1));
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(com.blockwatch.network.JammerPayloads.Jam.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			if (canReach(player, payload.jammer()) && player.level().getBlockEntity(payload.jammer()) instanceof com.blockwatch.block.entity.SignalJammerBlockEntity jammer) {
				jammer.used();
				int jammed = jammer.jam(player, payload.cameras());
				ServerPlayNetworking.send(player, new com.blockwatch.network.JammerPayloads.Result(payload.jammer(), jammer.scan(player), jammer.cooldownUntil(), jammed));
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(com.blockwatch.network.OpenModulesPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			if (canReach(player, payload.console()) && player.level().getBlockEntity(payload.console()) instanceof ConsoleBlockEntity console && console.hasAccess(player)) {
				com.blockwatch.menu.ConsoleModuleMenu.open(player, console);
			}
		});

		// Screens saved before 0.7 don't have their light set yet. Fix them after they load, never during: changing
		// a block while its chunk is still loading makes the server wait for that same chunk, and the game freezes
		// (0.7.0/0.7.1 did that). So note them here and update them at the end of the world's tick.
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register((blockEntity, level) -> {
			if (blockEntity instanceof com.blockwatch.block.entity.ScreenBlockEntity || blockEntity instanceof ConsoleBlockEntity) {
				PENDING_LIGHT.computeIfAbsent(level, l -> new java.util.HashSet<>()).add(blockEntity.getBlockPos().immutable());
			}
		});
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_LEVEL_TICK.register(level -> {
			java.util.Set<net.minecraft.core.BlockPos> pending = PENDING_LIGHT.remove(level);
			if (pending == null) {
				return;
			}
			for (net.minecraft.core.BlockPos pos : pending) {
				if (!level.isLoaded(pos)) {
					continue;
				}
				net.minecraft.world.level.block.entity.BlockEntity blockEntity = level.getBlockEntity(pos);
				if (blockEntity instanceof com.blockwatch.block.entity.ScreenBlockEntity screen) {
					screen.updateLight();
				} else if (blockEntity instanceof ConsoleBlockEntity console) {
					console.updateLight();
					console.spreadModules();
				}
			}
		});
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents.UNLOAD.register((server, level) -> PENDING_LIGHT.remove(level));

		LOGGER.info("Blockwatch loaded");
	}
}
