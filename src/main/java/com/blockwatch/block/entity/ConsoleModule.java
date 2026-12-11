package com.blockwatch.block.entity;

import com.blockwatch.registry.ModItems;
import net.minecraft.world.item.Item;
import org.jspecify.annotations.Nullable;

/**
 * Upgrades a Camera Console can hold, at most two at a time. Playback and Encryption cover every camera linked to the
 * console; the others are switched on per camera (see {@link #perCamera()}).
 */
public enum ConsoleModule {
	/** Boxes round living things the cameras see; lets cameras lock on and follow them. */
	TRACKING("tracking"),
	/** Feeds are drawn as if under night vision, with a green tint. */
	NIGHT_VISION("night_vision"),
	/** The last minute of each camera is kept on the console to scrub back through. */
	PLAYBACK("playback"),
	/** Mobs and players show as bright heat shapes through leaves and in the dark, on a cold-tinted picture. */
	THERMAL("thermal"),
	/** Whoever installed it gets a ping on their action bar when any of the console's cameras sees motion. */
	ALERT("alert"),
	/** Protects the console's cameras from signal jammers. */
	ENCRYPTION("encryption");

	public static final int MAX_PER_CONSOLE = 2;

	private final String id;

	ConsoleModule(String id) {
		this.id = id;
	}

	public String id() {
		return this.id;
	}

	/**
	 * Switched on or off per camera on the console (and off when first plugged in). The others (Playback, Encryption)
	 * always cover every camera linked to the console.
	 */
	public boolean perCamera() {
		return this != PLAYBACK && this != ENCRYPTION;
	}

	public Item item() {
		return switch (this) {
			case TRACKING -> ModItems.TRACKING_MODULE;
			case NIGHT_VISION -> ModItems.NIGHT_VISION_MODULE;
			case PLAYBACK -> ModItems.PLAYBACK_MODULE;
			case THERMAL -> ModItems.THERMAL_MODULE;
			case ALERT -> ModItems.ALERT_MODULE;
			case ENCRYPTION -> ModItems.ENCRYPTION_MODULE;
		};
	}

	public static @Nullable ConsoleModule byItem(Item item) {
		for (ConsoleModule module : values()) {
			if (module.item() == item) {
				return module;
			}
		}
		return null;
	}

	public static @Nullable ConsoleModule byId(String id) {
		for (ConsoleModule module : values()) {
			if (module.id.equals(id)) {
				return module;
			}
		}
		return null;
	}
}
