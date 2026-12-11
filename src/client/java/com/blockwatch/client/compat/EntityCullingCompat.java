package com.blockwatch.client.compat;

import com.blockwatch.Blockwatch;
import java.lang.reflect.Field;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;

/**
 * Entity Culling hides mobs and block entities that the player can't see, from the player's own view. Camera feeds
 * see other things, so while a feed draws, its "skip entity culling" and "skip block entity culling" switches are
 * turned on, and put back afterwards. The player's view keeps Entity Culling's speed-up.
 *
 * It also stops ticking mobs the player can't see (tick culling), which froze their movement and head turning on
 * camera screens (jerky, flickering). While any feed is running, tick culling is off; it comes back when feeds stop.
 *
 * Reflection only, so Blockwatch never needs Entity Culling to build or run. Any failure turns this off for the session.
 */
public final class EntityCullingCompat {
	private static final boolean LOADED = FabricLoader.getInstance().isModLoaded("entityculling");
	private static boolean looked;
	private static boolean broken;
	private static @Nullable Object config;
	private static @Nullable Field skipEntities;
	private static @Nullable Field skipBlockEntities;
	private static @Nullable Field tickCulling;
	private static boolean tickCullingOff;
	private static boolean savedTickCulling;

	private static boolean active;
	private static boolean savedEntities;
	private static boolean savedBlockEntities;

	private EntityCullingCompat() {
	}

	private static boolean ready() {
		if (!LOADED || broken) {
			return false;
		}
		try {
			if (!looked) {
				looked = true;
				Class<?> base = Class.forName("dev.tr7zw.entityculling.EntityCullingModBase");
				Object instance = base.getField("instance").get(null);
				if (instance == null) {
					looked = false;
					return false;
				}
				config = base.getField("config").get(instance);
				skipEntities = config.getClass().getField("skipEntityCulling");
				skipBlockEntities = config.getClass().getField("skipBlockEntityCulling");
				tickCulling = config.getClass().getField("tickCulling");
			}
			return config != null;
		} catch (Throwable e) {
			broken = true;
			Blockwatch.LOGGER.warn("Blockwatch couldn't reach Entity Culling's settings; mobs the player can't see may be missing from camera feeds", e);
			return false;
		}
	}

	/** Called every frame: are any camera feeds running? Tick culling is off while they are. */
	public static void feedsRunning(boolean running) {
		if (running == tickCullingOff || !ready()) {
			return;
		}
		try {
			if (running) {
				savedTickCulling = tickCulling.getBoolean(config);
				tickCulling.setBoolean(config, false);
				tickCullingOff = true;
			} else {
				tickCulling.setBoolean(config, savedTickCulling);
				tickCullingOff = false;
			}
		} catch (Throwable e) {
			broken = true;
			Blockwatch.LOGGER.warn("Blockwatch couldn't change Entity Culling's tick culling for camera feeds", e);
		}
	}

	/** Before a feed draws: Entity Culling stops hiding things. */
	public static void begin() {
		if (active || !ready()) {
			return;
		}
		try {
			savedEntities = skipEntities.getBoolean(config);
			savedBlockEntities = skipBlockEntities.getBoolean(config);
			skipEntities.setBoolean(config, true);
			skipBlockEntities.setBoolean(config, true);
			active = true;
		} catch (Throwable e) {
			broken = true;
			Blockwatch.LOGGER.warn("Blockwatch couldn't change Entity Culling's settings for a camera feed", e);
		}
	}

	/** After a feed: Entity Culling's own settings come back. */
	public static void end() {
		if (!active) {
			return;
		}
		active = false;
		try {
			skipEntities.setBoolean(config, savedEntities);
			skipBlockEntities.setBoolean(config, savedBlockEntities);
		} catch (Throwable e) {
			broken = true;
			Blockwatch.LOGGER.warn("Blockwatch couldn't restore Entity Culling's settings", e);
		}
	}
}
