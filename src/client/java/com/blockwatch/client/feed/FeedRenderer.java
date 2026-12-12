package com.blockwatch.client.feed;

import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.client.compat.IrisShaderFeeds;
import com.blockwatch.client.compat.ModCompat;
import com.blockwatch.client.compat.SodiumCompat;
import com.blockwatch.client.config.BlockwatchConfig;
import com.blockwatch.client.mixin.LevelExtractorAccessor;
import com.blockwatch.client.mixin.LevelRendererAccessor;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.GlobalSettingsUniform;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Draws the world from a security camera into that camera's off-screen target.
 *
 * It reuses the game's own world renderer and the chunk meshes already built for the player. While a feed
 * renders, the game's "main target" points at the feed's target, and the world renderer is told to leave
 * the player's section grid, occlusion graph and translucent sorting alone (see the mixins). With Sodium
 * installed, Sodium draws the terrain and SodiumCompat hands it the camera's sections.
 */
public final class FeedRenderer {
	private static @Nullable RenderTarget activeTarget;
	private static @Nullable BlockPos activeCamera;
	private static @Nullable Feed activeFeed;
	private static @Nullable FeedCamera activeFeedCamera;

	private final FeedCamera camera = new FeedCamera();
	private final CrossFrameResourcePool resourcePool = new CrossFrameResourcePool(3);
	private final List<SectionRenderDispatcher.RenderSection> savedVisible = new ArrayList<>();
	private final List<SectionRenderDispatcher.RenderSection> savedNearby = new ArrayList<>();
	private @Nullable GlobalSettingsUniform globals;
	/**
	 * With shaders, feeds draw onto one permanent surface per size, then the picture is copied into the feed.
	 * Iris's pipeline copies remember the surface they were first used with, so that surface must never be freed
	 * while they live (0.6.0 crashed when a feed they had used was freed).
	 */
	private final java.util.Map<String, Feed> shaderSurfaces = new java.util.HashMap<>();

	public static @Nullable RenderTarget activeTarget() {
		return activeTarget;
	}

	/** The camera the current feed draws from, or null outside a feed. */
	public static @Nullable FeedCamera activeFeedCamera() {
		return activeFeedCamera;
	}

	public static boolean isRenderingFeed() {
		return activeTarget != null;
	}

	/** True while drawing the full-screen camera view (as opposed to a feed for screens). */
	public static boolean isRenderingView() {
		return activeFeed != null && activeFeed.isView();
	}

	/** True if this picture is the one being drawn right now: sampling it would read and write it at once. */
	public static boolean isDrawingInto(net.minecraft.resources.@Nullable Identifier picture) {
		return picture != null && activeFeed != null && picture.equals(activeFeed.textureId);
	}

	/** The camera whose feed is being drawn right now, so screens showing it can avoid sampling it. */
	public static @Nullable BlockPos activeCamera() {
		return activeCamera;
	}

	/** Returns false when the world is in a state where a second view would be unsafe this frame. */
	boolean canRender(Minecraft minecraft) {
		LevelRenderer levelRenderer = minecraft.levelRenderer;
		if (minecraft.level == null || minecraft.player == null || levelRenderer.viewArea() == null || levelRenderer.sectionRenderDispatcher() == null) {
			return false;
		}
		LevelExtractorAccessor extractor = (LevelExtractorAccessor) minecraft.levelExtractor;
		return !extractor.blockwatch$shouldInvalidateCompiledGeometry()
			&& !extractor.blockwatch$shouldResetLevelRenderData()
			&& !extractor.blockwatch$shouldResetSkyRenderer()
			&& extractor.blockwatch$lastViewDistance() == minecraft.options.getEffectiveRenderDistance();
	}

	boolean render(Feed feed, CameraBlockEntity source, BlockwatchConfig config) {
		Minecraft minecraft = Minecraft.getInstance();
		if (!this.canRender(minecraft)) {
			return false;
		}
		ClientLevel level = minecraft.level;
		LocalPlayer player = minecraft.player;
		LevelRenderer levelRenderer = minecraft.levelRenderer;
		GameRenderer gameRenderer = minecraft.gameRenderer;
		GameRenderState gameState = gameRenderer.gameRenderState();
		LevelRenderState levelState = gameState.levelRenderState;
		OptionsRenderState options = gameState.optionsRenderState;
		DeltaTracker deltaTracker = minecraft.getDeltaTracker();
		float partialTicks = deltaTracker.getGameTimeDeltaPartialTick(false);

		int chunks = Math.max(2, Math.min(config.feedViewDistance, minecraft.options.getEffectiveRenderDistance()));
		float depthFar = Math.max(chunks * 16 * 4.0F, 256.0F);
		Vec3 lens = source.getLensPosition();
		this.camera.setup(level, player, lens, AimOverride.yaw(source), AimOverride.pitch(source), AimOverride.fov(source), feed.width, feed.height, depthFar);

		if (this.globals == null) {
			this.globals = new GlobalSettingsUniform();
		}

		ObjectArrayList<SectionRenderDispatcher.RenderSection> visible = levelRenderer.visibleSections();
		ObjectArrayList<SectionRenderDispatcher.RenderSection> nearby = levelRenderer.nearbyVisibleSections();
		this.savedVisible.clear();
		this.savedVisible.addAll(visible);
		this.savedNearby.clear();
		this.savedNearby.addAll(nearby);
		visible.clear();
		nearby.clear();
		if (!ModCompat.SODIUM) {
			// With Sodium these vanilla lists go unused; SodiumCompat gives Sodium its own list instead.
			collectSections(levelRenderer.viewArea(), this.camera.getCullFrustum(), lens, chunks, visible, nearby);
		}

		CloudStatus savedClouds = options.cloudStatus;
		GpuBufferSlice savedFog = RenderSystem.getShaderFog();
		GpuBuffer savedGlobals = RenderSystem.getGlobalSettingsUniform();
		GpuBufferSlice savedLights = RenderSystem.getShaderLights();
		RenderSystem.backupProjectionMatrix();
		LevelRendererAccessor levelRendererAccess = (LevelRendererAccessor) levelRenderer;
		SkyRenderer playerSky = levelRendererAccess.blockwatch$getSkyRenderer();
		boolean withShaders = FeedManager.get().drawWithShaders();
		Feed surface = withShaders ? this.shaderSurface(feed.width, feed.height) : feed;
		levelRendererAccess.blockwatch$setSkyRenderer(surface.sky);

		com.blockwatch.client.compat.DistantHorizonsCompat.beginFeed(chunks, lens);
		activeCamera = source.getBlockPos();
		activeFeed = feed;
		activeTarget = surface.target;
		activeFeedCamera = this.camera;
		boolean shaderCopy = false;
		try {
			if (withShaders) {
				// Test build: swap in a copy of the shader pack sized for this feed (see IrisShaderFeeds).
				if (!IrisShaderFeeds.begin(feed.width, feed.height, surface.target)) {
					return false;
				}
				shaderCopy = true;
			}
			CameraRenderState cameraState = levelState.cameraRenderState;
			this.camera.extractRenderState(cameraState, deltaTracker);
			cameraState.isFirstPerson = false;
			cameraState.fogType = this.camera.getFluidInCamera();
			cameraState.fogData = feed.fog.setupFog(this.camera, chunks, deltaTracker, 0.0F, level);
			if (ModCompat.SODIUM && !SodiumCompat.begin(this.camera.getCullFrustum(), this.camera.getCullMatrix(), chunks, feed.fog, cameraState.projectionMatrix)) {
				return false;
			}
			// Thermal (not with shaders in feeds): warm bodies are extracted as glowing, then the thermal effect runs.
			boolean thermal = !withShaders && Thermal.begin(source, lens);
			// Mods that hide what the player can't see (Entity Culling) mustn't hide what the camera can.
			com.blockwatch.client.compat.EntityCullingCompat.begin();
			minecraft.levelExtractor.extract(deltaTracker, this.camera, partialTicks);
			levelState.shouldShowEntityOutlines = thermal;
			// The game blackens the lower sky when the player is below the horizon. Decide that from the camera
			// instead, so the view past the camera's last drawn chunk shows haze rather than black.
			levelState.skyRenderState.shouldRenderDarkDisc = lens.y < level.getLevelData().getHorizonHeight(level)
				&& cameraState.fogType != FogType.WATER;
			levelState.playerCompiledSectionCallback = null;
			if (!config.cloudsInFeeds) {
				options.cloudStatus = CloudStatus.OFF;
			}

			this.globals.update(feed.width, feed.height, options.glintStrength, levelState.gameTime, levelState.worldPartialTicks, 0, cameraState.pos, false);
			// Distant Horizons draws its terrain with the camera's lens, not the player's.
			com.blockwatch.client.compat.DistantHorizonsCompat.setFeedProjection(cameraState.projectionMatrix);
			RenderSystem.setProjectionMatrix(feed.projection.getBuffer(cameraState.projectionMatrix), ProjectionType.PERSPECTIVE);
			feed.fog.updateBuffer(cameraState.fogData);
			GpuBufferSlice terrainFog = feed.fog.getBuffer(FogRenderer.FogMode.WORLD);
			boolean nightVision = source.hasModule(com.blockwatch.block.entity.ConsoleModule.NIGHT_VISION);
			net.minecraft.client.renderer.Lightmap playerLightmap = null;
			if (nightVision) {
				playerLightmap = this.useNightVision(gameRenderer, gameState.lightmapRenderState);
			}
			org.joml.Matrix4fStack modelView = RenderSystem.getModelViewStack();
			org.joml.Matrix4f modelViewBefore = new org.joml.Matrix4f(modelView);
			try {
				levelRenderer.render(this.resourcePool, false, cameraState, terrainFog, cameraState.fogData.color, true, false);
			} catch (RuntimeException e) {
				// The world renderer stopped halfway. Unlock its frame (or the player's next frame crashes), and undo
				// any half-finished transform, or everything drawn afterwards is shifted (screens following the player).
				recoverFrame(levelRendererAccess);
				if (playerLightmap != null) {
					((com.blockwatch.client.mixin.GameRendererAccessor) gameRenderer).blockwatch$setLightmap(playerLightmap);
				}
				modelView.clear();
				modelView.set(modelViewBefore);
				throw e;
			}
			if (playerLightmap != null) {
				// Put the player's own lightmap back for everything drawn after this feed.
				((com.blockwatch.client.mixin.GameRendererAccessor) gameRenderer).blockwatch$setLightmap(playerLightmap);
			}
			FeedOpacity.apply(surface.target);
			if (surface != feed) {
				feed.target.copyColorFrom(surface.target);
			}
			return true;
		} finally {
			com.blockwatch.client.compat.DistantHorizonsCompat.endFeed();
			Thermal.end();
			com.blockwatch.client.compat.EntityCullingCompat.end();
			if (ModCompat.SODIUM) {
				SodiumCompat.end();
			}
			if (shaderCopy) {
				IrisShaderFeeds.end();
			}
			activeTarget = null;
			activeFeedCamera = null;
			activeCamera = null;
			activeFeed = null;
			levelRendererAccess.blockwatch$setSkyRenderer(playerSky);
			options.cloudStatus = savedClouds;
			visible.clear();
			visible.addAll(this.savedVisible);
			nearby.clear();
			nearby.addAll(this.savedNearby);
			RenderSystem.restoreProjectionMatrix();
			if (savedFog != null) {
				RenderSystem.setShaderFog(savedFog);
			}
			if (savedGlobals != null) {
				RenderSystem.setGlobalSettingsUniform(savedGlobals);
			}
			if (savedLights != null) {
				RenderSystem.setShaderLights(savedLights);
			}
			feed.fog.endFrame();
		}
	}

	/** Night vision's green-white tint: brighter in green, as old night-vision cameras look. */
	private static final org.joml.Vector3fc NIGHT_VISION_TINT = new org.joml.Vector3f(0.62F, 1.0F, 0.62F);

	/**
	 * Night-vision feeds light the world with a lightmap of their own, so the player's is never touched: a lightmap
	 * can only be updated once a frame (its buffer is still in use until the frame is done).
	 */
	private net.minecraft.client.renderer.@Nullable Lightmap nightVisionLightmap;
	private int nightVisionFrame = -1;
	/** Counts frames (endFrame), so the night-vision lightmap is updated at most once each. */
	private int frame;

	/** Points the world at the night-vision lightmap (updated for this frame) and returns the player's, to put back. */
	private net.minecraft.client.renderer.Lightmap useNightVision(GameRenderer gameRenderer, net.minecraft.client.renderer.state.LightmapRenderState playerState) {
		com.blockwatch.client.mixin.GameRendererAccessor access = (com.blockwatch.client.mixin.GameRendererAccessor) gameRenderer;
		if (this.nightVisionLightmap == null) {
			this.nightVisionLightmap = new net.minecraft.client.renderer.Lightmap();
		}
		if (this.nightVisionFrame != this.frame) {
			this.nightVisionFrame = this.frame;
			net.minecraft.client.renderer.state.LightmapRenderState nightVision = copyOf(playerState);
			nightVision.nightVisionEffectIntensity = 1.0F;
			nightVision.nightVisionColor = NIGHT_VISION_TINT;
			// Darkness (the Warden's effect) would fight the night vision; the camera isn't affected by it.
			nightVision.darknessEffectScale = 0.0F;
			this.nightVisionLightmap.render(nightVision);
		}
		net.minecraft.client.renderer.Lightmap player = access.blockwatch$lightmap();
		access.blockwatch$setLightmap(this.nightVisionLightmap);
		return player;
	}

	private static net.minecraft.client.renderer.state.LightmapRenderState copyOf(net.minecraft.client.renderer.state.LightmapRenderState from) {
		net.minecraft.client.renderer.state.LightmapRenderState copy = new net.minecraft.client.renderer.state.LightmapRenderState();
		copy.needsUpdate = true;
		copy.blockFactor = from.blockFactor;
		copy.blockLightTint = from.blockLightTint;
		copy.skyFactor = from.skyFactor;
		copy.skyLightColor = from.skyLightColor;
		copy.ambientColor = from.ambientColor;
		copy.brightness = from.brightness;
		copy.darknessEffectScale = from.darknessEffectScale;
		copy.nightVisionEffectIntensity = from.nightVisionEffectIntensity;
		copy.nightVisionColor = from.nightVisionColor;
		copy.bossOverlayWorldDarkening = from.bossOverlayWorldDarkening;
		return copy;
	}

	/** The permanent shader drawing surface for this size, kept until shaders go off or the world is left. */
	private Feed shaderSurface(int width, int height) {
		return this.shaderSurfaces.computeIfAbsent(width + "x" + height, size -> new Feed(BlockPos.ZERO, width, height, "shader_surface_" + size));
	}

	void closeShaderSurfaces() {
		for (Feed surface : this.shaderSurfaces.values()) {
			surface.close();
		}
		this.shaderSurfaces.clear();
	}

	private static void recoverFrame(LevelRendererAccessor levelRenderer) {
		try {
			((com.blockwatch.client.mixin.FeatureRenderDispatcherAccessor) levelRenderer.blockwatch$featureRenderDispatcher()).blockwatch$preparedFrame().close();
		} catch (RuntimeException ignored) {
			// It wasn't open after all.
		}
	}

	void endFrame() {
		this.frame++;
		this.resourcePool.endFrame();
	}

	/**
	 * Lists every built section within the feed's view distance that its frustum can see, nearest first.
	 * Unlike the player's list, this ignores occlusion, so a camera can see areas hidden from the player.
	 */
	private static void collectSections(
		ViewArea viewArea,
		Frustum frustum,
		Vec3 lens,
		int chunks,
		List<SectionRenderDispatcher.RenderSection> visible,
		List<SectionRenderDispatcher.RenderSection> nearby
	) {
		int cx = SectionPos.blockToSectionCoord(lens.x);
		int cy = SectionPos.blockToSectionCoord(lens.y);
		int cz = SectionPos.blockToSectionCoord(lens.z);
		int minY = viewArea.minSectionY();
		int maxY = viewArea.maxSectionY();
		int radiusSqr = (chunks + 1) * (chunks + 1);
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int dx = -chunks; dx <= chunks; dx++) {
			for (int dz = -chunks; dz <= chunks; dz++) {
				if (dx * dx + dz * dz > radiusSqr) {
					continue;
				}
				for (int sy = minY; sy <= maxY; sy++) {
					cursor.set(SectionPos.sectionToBlockCoord(cx + dx), SectionPos.sectionToBlockCoord(sy), SectionPos.sectionToBlockCoord(cz + dz));
					SectionRenderDispatcher.RenderSection section = viewArea.getRenderSectionAt(cursor);
					if (section == null || !frustum.isVisible(section.getBoundingBox())) {
						continue;
					}
					visible.add(section);
					if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1 && Math.abs(sy - cy) <= 1) {
						nearby.add(section);
					}
				}
			}
		}
		visible.sort(Comparator.comparingDouble(section -> section.getBoundingBox().getCenter().distanceToSqr(lens)));
	}
}
