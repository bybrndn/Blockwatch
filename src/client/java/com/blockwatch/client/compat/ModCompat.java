package com.blockwatch.client.compat;

import com.blockwatch.Blockwatch;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;

/**
 * Which optional rendering mods are installed. This class never touches their classes directly,
 * so it is safe to load whether or not they are present.
 */
public final class ModCompat {
	public static final boolean SODIUM = FabricLoader.getInstance().isModLoaded("sodium");
	public static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris");
	public static final boolean DISTANT_HORIZONS = FabricLoader.getInstance().isModLoaded("distanthorizons");

	private static @Nullable MethodHandle irisGetInstance;
	private static @Nullable MethodHandle irisShaderPackInUse;
	private static boolean irisBroken;

	private ModCompat() {
	}

	/** True while Iris is drawing the world through a shader pack. */
	public static boolean shaderPackInUse() {
		if (!IRIS || irisBroken) {
			return false;
		}
		try {
			if (irisGetInstance == null || irisShaderPackInUse == null) {
				// Iris's public API, looked up by name so Blockwatch doesn't need Iris to build.
				Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
				MethodHandles.Lookup lookup = MethodHandles.publicLookup();
				irisGetInstance = lookup.findStatic(api, "getInstance", MethodType.methodType(api));
				irisShaderPackInUse = lookup.findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class));
			}
			Object instance = irisGetInstance.invoke();
			return (boolean) irisShaderPackInUse.invoke(instance);
		} catch (Throwable e) {
			irisBroken = true;
			Blockwatch.LOGGER.warn("Blockwatch couldn't ask Iris whether shaders are on; assuming they are off", e);
			return false;
		}
	}
}
