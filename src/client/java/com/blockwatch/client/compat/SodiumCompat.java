package com.blockwatch.client.compat;

import com.blockwatch.client.mixin.sodium.RenderSectionManagerAccessor;
import com.blockwatch.client.mixin.sodium.SodiumWorldRendererAccessor;
import com.blockwatch.client.mixin.sodium.UniformBufferManagerAccessor;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.SortedRenderLists;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.VisibleChunkCollector;
import net.caffeinemc.mods.sodium.client.render.chunk.tree.RemovableMultiForest;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.caffeinemc.mods.sodium.client.render.viewport.ViewportProvider;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.caffeinemc.mods.sodium.client.util.FogStorage;
import net.caffeinemc.mods.sodium.client.util.GameRendererStorage;
import net.caffeinemc.mods.sodium.client.world.LevelRendererExtension;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;

/**
 * Lets a camera feed draw through Sodium's terrain renderer. Only load this class when Sodium is installed.
 *
 * Sodium draws the terrain from its own list of visible sections, built for the player each frame. While a
 * feed renders, this swaps in a list built for the camera from the sections Sodium has already meshed, and
 * points Sodium's projection, fog and per-frame uniforms at the feed. Everything is put back afterwards.
 *
 * Sodium keeps one render list object per region and refills it in place, so building the camera's list
 * overwrites the player's. That is why {@link #end()} asks Sodium to rebuild the player's list next frame.
 */
public final class SodiumCompat {
	private static final Matrix4f SAVED_PROJECTION = new Matrix4f();

	/** Sodium numbers its frames upwards from 0; feeds count down from -1 so the two never collide. */
	private static int feedFrame = -1;

	private static boolean active;
	private static @Nullable SodiumWorldRendererAccessor activeRenderer;
	private static @Nullable RenderSectionManagerAccessor activeSections;
	private static @Nullable SortedRenderLists savedLists;
	private static boolean savedEntityCulling;
	private static @Nullable FogParameters savedFog;
	private static @Nullable Matrix4f activeProjection;
	private static @Nullable ChunkRenderMatrices savedMatrices;
	/** Sodium's memory of the player's camera, which its terrain setup overwrites with the feed camera. */
	private static org.joml.@Nullable Vector3d savedCameraPos;
	private static double savedCameraPitch;
	private static double savedCameraYaw;
	private static @Nullable Matrix4f savedCullMatrix;

	private SodiumCompat() {
	}

	/** True while a feed is drawing through Sodium (between {@link #begin} and {@link #end}). */
	public static boolean isActive() {
		return active;
	}

	/**
	 * Prepares Sodium to draw the world from a feed camera. Returns false if Sodium has no world loaded yet.
	 * Throws if this Sodium version is one Blockwatch can't work with, which switches feeds off with a log message.
	 */
	public static boolean begin(Frustum frustum, Matrix4fc cullMatrix, int chunks, FogRenderer fog, Matrix4fc projection) {
		SodiumWorldRenderer renderer = SodiumWorldRenderer.instanceNullable();
		if (renderer == null) {
			return false;
		}
		if (!((Object) renderer instanceof SodiumWorldRendererAccessor rendererAccess)) {
			throw new IllegalStateException("Blockwatch can't draw camera feeds with this version of Sodium");
		}
		RenderSectionManager sections = rendererAccess.blockwatch$getRenderSectionManager();
		UniformBufferManager uniforms = rendererAccess.blockwatch$getUniformBufferManager();
		if (sections == null || uniforms == null) {
			return false;
		}
		if (!((Object) sections instanceof RenderSectionManagerAccessor sectionAccess) || !((Object) uniforms instanceof UniformBufferManagerAccessor uniformAccess)) {
			throw new IllegalStateException("Blockwatch can't draw camera feeds with this version of Sodium");
		}

		// Collect the meshed sections the camera can see, within the feed's view distance, nearest first.
		Viewport viewport = ((ViewportProvider) frustum).sodium$createViewport();
		float distance = chunks * 16.0F;
		boolean spherical = SodiumClientMod.options().performance.useSphericalRenderFog;
		feedFrame = feedFrame <= Integer.MIN_VALUE + 1 ? -1 : feedFrame - 1;
		VisibleChunkCollector collector = new VisibleChunkCollector(sections.regions, feedFrame);
		RemovableMultiForest meshed = sectionAccess.blockwatch$getRenderableSectionTree();
		meshed.prepareForTraversal();
		meshed.traverse(collector, viewport, distance, spherical);
		SortedRenderLists lists = collector.createRenderLists(viewport);

		active = true;
		activeRenderer = rendererAccess;
		activeSections = sectionAccess;
		savedLists = sectionAccess.blockwatch$getRenderLists();
		sectionAccess.blockwatch$setRenderLists(lists);

		// Sodium hides entities in sections the player can't see; a camera sees different sections.
		savedEntityCulling = rendererAccess.blockwatch$getUseEntityCulling();
		rendererAccess.blockwatch$setUseEntityCulling(false);

		savedFog = rendererAccess.blockwatch$getLastFogParameters();
		// Sodium's terrain setup still runs for the feed and records the feed camera as "where the camera was". Left
		// like that, Sodium thinks the player's camera jumped every frame and redoes its visibility work for the
		// player each frame. Keep the player's values and put them back in end().
		org.joml.Vector3d lastPos = rendererAccess.blockwatch$getLastCameraPos();
		savedCameraPos = lastPos == null ? null : new org.joml.Vector3d(lastPos);
		savedCameraPitch = rendererAccess.blockwatch$getLastCameraPitch();
		savedCameraYaw = rendererAccess.blockwatch$getLastCameraYaw();
		Matrix4f lastCull = rendererAccess.blockwatch$getCullMatrix();
		savedCullMatrix = lastCull == null ? null : new Matrix4f(lastCull);
		// Sodium only updates its cull matrix in its own terrain setup, which a feed skips (the feed's frustum is
		// "captured"). Immersive VFX (with its shadows on) trims Sodium's chunk list to that matrix before drawing,
		// so feeds lost every chunk outside the player's view. Give it the feed camera's matrix for the feed.
		rendererAccess.blockwatch$setCullMatrix(new Matrix4f(cullMatrix));
		rendererAccess.blockwatch$setLastFogParameters(((FogStorage) fog).sodium$getFogParameters());

		Matrix4fc stored = ((GameRendererStorage) Minecraft.getInstance().gameRenderer).sodium$getProjectionMatrix();
		if (stored instanceof Matrix4f mutable) {
			SAVED_PROJECTION.set(mutable);
			mutable.set(projection);
			activeProjection = mutable;
		}

		savedMatrices = ((LevelRendererExtension) Minecraft.getInstance().levelRenderer).sodium$getMatrices();

		// Sodium writes its terrain uniforms once per frame; let it write the feed's own.
		uniformAccess.blockwatch$setHasUpdatedThisFrame(false);
		return true;
	}

	/** Puts back everything {@link #begin} changed. Safe to call when begin wasn't called or returned false. */
	public static void end() {
		if (!active) {
			return;
		}

		active = false;
		if (activeSections != null) {
			activeSections.blockwatch$setRenderLists(savedLists);
			activeSections.blockwatch$invalidateRenderLists();
		}
		if (activeRenderer != null) {
			activeRenderer.blockwatch$setUseEntityCulling(savedEntityCulling);
			if (savedFog != null) {
				activeRenderer.blockwatch$setLastFogParameters(savedFog);
			}
			if (savedCameraPos != null) {
				activeRenderer.blockwatch$setLastCameraPos(savedCameraPos);
			}
			activeRenderer.blockwatch$setLastCameraPitch(savedCameraPitch);
			activeRenderer.blockwatch$setLastCameraYaw(savedCameraYaw);
			if (savedCullMatrix != null) {
				activeRenderer.blockwatch$setCullMatrix(savedCullMatrix);
			}
		}
		if (activeProjection != null) {
			activeProjection.set(SAVED_PROJECTION);
		}
		if (savedMatrices != null) {
			((LevelRendererExtension) Minecraft.getInstance().levelRenderer).sodium$setMatrices(savedMatrices);
		}
		activeRenderer = null;
		activeSections = null;
		activeProjection = null;
		savedLists = null;
		savedFog = null;
		savedMatrices = null;
		savedCameraPos = null;
		savedCullMatrix = null;
	}
}
