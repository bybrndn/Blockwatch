package com.blockwatch.client.compat;

import com.blockwatch.Blockwatch;
import com.blockwatch.client.config.BlockwatchConfig;
import com.blockwatch.client.feed.FeedManager;
import com.blockwatch.client.feed.FeedRenderer;
import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Distant Horizons (DH) draws its distant terrain from inside the world renderer, which feeds reuse, so it runs during
 * every feed too. DH reads the player's camera for that, so on its own it would draw the player's distant view into the
 * feed. This class (with DistantHorizonsFeedMixin and the camera hook in GameRendererMixin) either keeps DH out of feeds
 * or points it at the feed's camera.
 *
 * Never touches DH classes directly: DH is looked up by name, and any failure turns the DH part of feeds off.
 */
public final class DistantHorizonsCompat {
	private static boolean broken;
	/** True while DH's own render calls run inside a feed (render thread only). */
	private static boolean inLodRender;
	/** DH's idea of the vanilla render distance (chunks) while it draws for a feed; -1 outside a feed. */
	private static int renderDistance = -1;

	private DistantHorizonsCompat() {
	}

	/** True when DH should draw into feeds: it is installed, working, switched on, and no shader pack copy is in use. */
	public static boolean lodsInFeeds() {
		return ModCompat.DISTANT_HORIZONS && !broken && BlockwatchConfig.get().lodsInFeeds && !FeedManager.get().drawWithShaders();
	}

	/**
	 * Called as a feed starts. {@code loadedChunks} is how far around the camera real chunks exist (the feed's view
	 * distance, cut down where the camera is near the edge of the player's loaded area). DH starts its terrain just
	 * inside that, so there is no ring of nothing between the two.
	 */
	public static void beginFeed(int feedChunks, Vec3 lens) {
		if (!ModCompat.DISTANT_HORIZONS) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		int loaded = feedChunks;
		if (minecraft.player != null) {
			double dx = lens.x - minecraft.player.getX();
			double dz = lens.z - minecraft.player.getZ();
			int away = (int) Math.ceil(Math.sqrt(dx * dx + dz * dz) / 16.0);
			loaded = Math.min(feedChunks, minecraft.options.getEffectiveRenderDistance() - away);
		}
		renderDistance = Math.max(2, loaded);
	}

	/** Called when a feed ends (also after a failure): puts the player's matrices back into DH. */
	public static void endFeed() {
		inLodRender = false;
		renderDistance = -1;
		if (savedState != null) {
			try {
				projectionField.set(savedState, savedProjection);
				modelViewField.set(savedState, savedModelView);
			} catch (Throwable e) {
				fail(e);
			}
		}
		savedState = null;
		savedProjection = null;
		savedModelView = null;
	}

	/**
	 * Hands DH the feed camera's projection. DH normally picks the projection up when the game uploads one, but the
	 * game only re-uploads a projection when it changes, so DH's single stored projection flipped between the player's
	 * and the cameras' from frame to frame (the jitter). Instead, the player's matrices are saved here, the camera's
	 * projection is set directly for the feed, and endFeed puts the player's back.
	 */
	public static void setFeedProjection(org.joml.Matrix4fc projection) {
		if (!lodsInFeeds() || !lookup()) {
			return;
		}
		try {
			Object state = renderStateField.get(null);
			if (savedState == null) {
				savedState = state;
				savedProjection = projectionField.get(state);
				savedModelView = modelViewField.get(state);
			}
			Object converted = convert.invoke(null, new org.joml.Matrix4f(projection));
			projectionField.set(state, converted);
		} catch (Throwable e) {
			fail(e);
		}
	}

	private static @Nullable Field renderStateField;
	private static @Nullable Field projectionField;
	private static @Nullable Field modelViewField;
	private static java.lang.reflect.@Nullable Method convert;
	private static @Nullable Object savedState;
	private static @Nullable Object savedProjection;
	private static @Nullable Object savedModelView;

	private static boolean lookup() {
		if (broken) {
			return false;
		}
		if (convert != null) {
			return true;
		}
		try {
			renderStateField = Class.forName("com.seibel.distanthorizons.core.api.internal.ClientApi").getField("RENDER_STATE");
			Class<?> state = renderStateField.getType();
			projectionField = state.getField("mcProjectionMatrix");
			modelViewField = state.getField("mcModelViewMatrix");
			convert = Class.forName("com.seibel.distanthorizons.common.wrappers.McObjectConverter").getMethod("convert", org.joml.Matrix4fc.class);
			return true;
		} catch (Throwable e) {
			fail(e);
			return false;
		}
	}

	private static void fail(Throwable e) {
		broken = true;
		Blockwatch.LOGGER.warn("Blockwatch couldn't set up Distant Horizons for camera feeds; feeds will not show its terrain", e);
	}

	public static void enterLodRender() {
		inLodRender = true;
	}

	public static void exitLodRender() {
		inLodRender = false;
	}

	/**
	 * Used by the camera hook: DH is drawing for a feed, so it should see the feed's camera. Only on the render thread:
	 * DH's own worker threads also ask for the camera (to centre its terrain layout) and must always get the player's.
	 */
	public static boolean cameraSwapActive() {
		return inLodRender && FeedRenderer.activeFeedCamera() != null && Minecraft.getInstance().isSameThread();
	}

	/** The render distance DH should believe while it draws for a feed, or -1 for the real one. */
	public static int renderDistanceOverride() {
		return inLodRender && renderDistance > 0 && Minecraft.getInstance().isSameThread() ? renderDistance : -1;
	}
}
