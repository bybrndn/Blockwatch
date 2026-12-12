package com.blockwatch.client.config;

import com.blockwatch.Blockwatch;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Mth;

/** Client settings for live feeds, saved to config/blockwatch.json. */
public final class BlockwatchConfig {
	public static final int[] RESOLUTIONS = {128, 192, 256, 384, 512};
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("blockwatch.json");
	private static final int CURRENT_VERSION = 4;
	private static BlockwatchConfig instance = new BlockwatchConfig();

	/** Settings file format; older files get their defaults updated once. */
	public int configVersion = 0;

	/** Feed width in pixels; height is half of this. */
	public int feedWidth = 256;
	/** How many times per second each live feed redraws, before the frame-rate budget slows it down. */
	public int updatesPerSecond = 10;
	/** How many different cameras can be live at once. Screens on other cameras show their last picture. */
	public int maxLiveFeeds = 4;
	/** How far each camera can see, in chunks. Also limited by your own render distance. */
	public int feedViewDistance = 10;
	/** Feeds may use at most this percentage of each frame's time. */
	public int frameBudgetPercent = 25;
	/** Screens farther away than this many blocks stop updating. */
	public int screenUpdateDistance = 32;
	/** Draw clouds inside feeds. Off by default: cheaper, and avoids cloud flicker. */
	public boolean cloudsInFeeds = false;
	/** Troubleshooting: flips feeds if they appear upside down on your graphics driver. */
	public boolean flipFeedVertically = false;
	/** Sci-fi animations when screens link or clear, when entering a camera view, and on Blockwatch menus. */
	public boolean animations = true;
	/** Show camera coordinates in captions and the camera view. The heading is always shown. */
	public boolean showCoordinates = true;
	/** With Distant Horizons: draw its distant terrain in feeds, from the camera. Off: feeds show only loaded chunks. */
	public boolean lodsInFeeds = true;
	/** Test build: while an Iris shader pack is on, draw feeds through a low-resolution copy of it. */
	public boolean shadersInFeeds = false;
	/** With shaders in feeds: also run the pack's shadow pass per feed. Much slower; off means no shadows in feeds. */
	public boolean shadowsInFeeds = false;
	/** Before 0.11: the console's layout as a yes/no. Read once to pick consoleLayout. */
	public @org.jspecify.annotations.Nullable Boolean consoleSplit;
	/** Camera Console layout: SPLIT (main view and a live list), FULL (one big picture) or GRID (every camera at once). */
	public String consoleLayout = "SPLIT";
	/** In the split layout, put the live list on the left instead of the right. */
	public boolean sideListLeft = false;
	/** Colour of the console and camera view interface, and of screen animations. */
	public String accent = "CYAN";
	/** Camera view and console readouts: FULL shows everything, MINIMAL just the name, REC and what's switched on. */
	public boolean minimalHud = false;
	/** Faint scanlines over the camera view and console. */
	public boolean scanlines = true;
	/** Draw tracking boxes for cameras on a console with a Tracking Module. */
	public boolean trackingBoxes = true;


	public static BlockwatchConfig get() {
		return instance;
	}

	public int feedHeight() {
		return this.feedWidth / 2;
	}

	public void clamp() {
		int best = RESOLUTIONS[0];
		for (int r : RESOLUTIONS) {
			if (Math.abs(r - this.feedWidth) < Math.abs(best - this.feedWidth)) {
				best = r;
			}
		}
		this.feedWidth = best;
		this.updatesPerSecond = Mth.clamp(this.updatesPerSecond, 1, 30);
		this.maxLiveFeeds = Mth.clamp(this.maxLiveFeeds, 1, 16);
		this.feedViewDistance = Mth.clamp(this.feedViewDistance, 2, 16);
		this.frameBudgetPercent = Mth.clamp(this.frameBudgetPercent, 5, 75);
		this.screenUpdateDistance = Mth.clamp(this.screenUpdateDistance, 8, 128);
		if (this.consoleLayout == null || !java.util.Set.of("SPLIT", "FULL", "GRID").contains(this.consoleLayout)) {
			this.consoleLayout = "SPLIT";
		}
		this.accent = com.blockwatch.client.ui.Theme.Accent.byName(this.accent).name();
	}

	public static void load() {
		if (Files.exists(FILE)) {
			try (Reader reader = Files.newBufferedReader(FILE)) {
				BlockwatchConfig loaded = GSON.fromJson(reader, BlockwatchConfig.class);
				if (loaded != null) {
					instance = loaded;
				}
			} catch (IOException | RuntimeException e) {
				Blockwatch.LOGGER.warn("Couldn't read {}, using defaults", FILE, e);
			}
		}
		if (instance.configVersion < 2) {
			// 0.1.x defaulted to 6 chunks, which left distant parts of feeds empty.
			if (instance.feedViewDistance == 6) {
				instance.feedViewDistance = 10;
			}
		}
		if (instance.consoleSplit != null) {
			instance.consoleLayout = instance.consoleSplit ? "SPLIT" : "FULL";
			instance.consoleSplit = null;
		}
		instance.configVersion = CURRENT_VERSION;
		instance.clamp();
		save();
	}

	public static void save() {
		instance.clamp();
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FILE)) {
				GSON.toJson(instance, writer);
			}
		} catch (IOException e) {
			Blockwatch.LOGGER.warn("Couldn't save {}", FILE, e);
		}
	}
}
