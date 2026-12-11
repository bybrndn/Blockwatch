package com.blockwatch.client.compat;

import com.blockwatch.Blockwatch;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Test build: draws feeds through the shader pack while one is on.
 *
 * Each feed size gets its own copy of the pack's pipeline (an IrisRenderingPipeline). Iris sizes a pipeline from
 * GameRenderer.mainRenderTarget(), which points at the feed's target while a feed draws, so creating it then
 * gives a pipeline at the feed's low resolution. For each feed the copy is swapped in, then the player's
 * pipeline is put back.
 *
 * Unlike 0.4.0's attempt (swapping in Iris's non-shader pipeline), Iris always sees a shader pipeline here, so
 * chunks keep the shader vertex format and the "Unsupported stride" crash can't happen that way.
 *
 * Everything is reflection, so Blockwatch never needs Iris to build or run. Any failure turns this off for the
 * session and feeds go back to pausing.
 */
public final class IrisShaderFeeds {
	private static boolean initialised;
	private static boolean broken;
	private static @Nullable Method getPipelineManager;
	private static @Nullable Field pipelineField;
	private static @Nullable Field perDimensionField;
	private static @Nullable Field factoryField;
	private static @Nullable Class<?> shaderPipelineClass;
	private static @Nullable Method destroyMethod;

	/** The player's pipeline our copies were made for. If it changes (pack reloaded or changed), the copies go. */
	private static @Nullable Object madeFor;
	/** Copies by feed size, "WxH". */
	private static final Map<String, Object> copies = new HashMap<>();
	/**
	 * The drawing surface each copy was made on. Iris keeps using that surface's depth texture, so a copy is only
	 * ever used with the surface it was made on; a different surface means a new copy.
	 */
	private static final Map<String, Object> boundTo = new HashMap<>();

	private static @Nullable Object savedPipeline;
	private static @Nullable Object savedKey;
	private static @Nullable Object savedValue;
	private static boolean active;

	private IrisShaderFeeds() {
	}

	public static boolean usable() {
		return ModCompat.IRIS && !broken && init();
	}

	private static boolean init() {
		if (initialised) {
			return !broken;
		}
		initialised = true;
		try {
			Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
			Class<?> manager = Class.forName("net.irisshaders.iris.pipeline.PipelineManager");
			shaderPipelineClass = Class.forName("net.irisshaders.iris.pipeline.IrisRenderingPipeline");
			Class<?> pipelineInterface = Class.forName("net.irisshaders.iris.pipeline.WorldRenderingPipeline");
			getPipelineManager = iris.getMethod("getPipelineManager");
			pipelineField = manager.getDeclaredField("pipeline");
			pipelineField.setAccessible(true);
			perDimensionField = manager.getDeclaredField("pipelinesPerDimension");
			perDimensionField.setAccessible(true);
			factoryField = manager.getDeclaredField("pipelineFactory");
			factoryField.setAccessible(true);
			destroyMethod = pipelineInterface.getMethod("destroy");
			return true;
		} catch (Throwable e) {
			fail("couldn't find Iris's pipeline manager", e);
			return false;
		}
	}

	/**
	 * Swaps in a shader pipeline sized for this feed. Must be called while the feed's target is the main target.
	 * Returns false (and the feed is skipped) if that isn't possible.
	 */
	@SuppressWarnings("unchecked")
	public static boolean begin(int width, int height, Object surface) {
		if (!usable() || active) {
			return false;
		}
		try {
			Object manager = getPipelineManager.invoke(null);
			Object playerPipeline = pipelineField.get(manager);
			if (!shaderPipelineClass.isInstance(playerPipeline)) {
				return false;
			}
			if (playerPipeline != madeFor) {
				destroyCopies();
				madeFor = playerPipeline;
			}
			Map<Object, Object> perDimension = (Map<Object, Object>) perDimensionField.get(manager);
			Object dimension = null;
			for (Map.Entry<Object, Object> entry : perDimension.entrySet()) {
				if (entry.getValue() == playerPipeline) {
					dimension = entry.getKey();
				}
			}
			if (dimension == null) {
				return false;
			}
			String size = width + "x" + height;
			Object copy = copies.get(size);
			if (copy != null && boundTo.get(size) != surface) {
				destroyMethod.invoke(copy);
				copies.remove(size);
				boundTo.remove(size);
				copy = null;
			}
			if (copy == null) {
				if (copies.size() >= 3) {
					destroyCopies();
				}
				Function<Object, Object> factory = (Function<Object, Object>) factoryField.get(manager);
				copy = factory.apply(dimension);
				if (!shaderPipelineClass.isInstance(copy)) {
					// Iris fell back to its non-shader pipeline: using that is exactly what crashed 0.4.0.
					if (copy != null) {
						destroyMethod.invoke(copy);
					}
					fail("couldn't make a shader pipeline for feeds", null);
					return false;
				}
				copies.put(size, copy);
				boundTo.put(size, surface);
				Blockwatch.LOGGER.info("Blockwatch made a {} shader pipeline for camera feeds", size);
			}
			savedPipeline = playerPipeline;
			savedKey = dimension;
			savedValue = perDimension.get(dimension);
			// Iris re-picks the pipeline from this map at the start of every world render, so swap both.
			perDimension.put(dimension, copy);
			pipelineField.set(manager, copy);
			active = true;
			return true;
		} catch (Throwable e) {
			fail("couldn't set up a shader pipeline for feeds", e);
			return false;
		}
	}

	/** Puts the player's pipeline back. Safe to call when begin() didn't run or failed. */
	@SuppressWarnings("unchecked")
	public static void end() {
		if (!active) {
			return;
		}
		active = false;
		try {
			Object manager = getPipelineManager.invoke(null);
			Map<Object, Object> perDimension = (Map<Object, Object>) perDimensionField.get(manager);
			perDimension.put(savedKey, savedValue);
			pipelineField.set(manager, savedPipeline);
		} catch (Throwable e) {
			fail("couldn't restore Iris's pipeline", e);
		} finally {
			savedPipeline = null;
			savedKey = null;
			savedValue = null;
		}
	}

	/** Frees the copies unless a feed is drawing with one right now (Iris is tearing down its own pipelines). */
	public static void destroyCopiesIfIdle() {
		if (!active && !copies.isEmpty()) {
			destroyCopies();
		}
	}

	/** Frees the copies, for example when leaving a world or when shaders turn off. */
	public static void destroyCopies() {
		for (Object copy : copies.values()) {
			try {
				destroyMethod.invoke(copy);
			} catch (Throwable e) {
				Blockwatch.LOGGER.warn("Blockwatch couldn't free a feed shader pipeline", e);
			}
		}
		copies.clear();
		boundTo.clear();
		madeFor = null;
	}

	/** Something in this path failed during a feed: stop using it for the session. */
	public static void disable(Throwable cause) {
		fail("hit an error drawing a feed with shaders", cause);
	}

	private static void fail(String what, @Nullable Throwable e) {
		broken = true;
		Blockwatch.LOGGER.warn("Blockwatch {}; feeds will pause while shaders are on", what, e);
	}
}
