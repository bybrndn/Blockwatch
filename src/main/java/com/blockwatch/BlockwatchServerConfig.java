package com.blockwatch;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Gameplay rules, decided by the server (in singleplayer, by you): config/blockwatch-server.json. Singleplayer can
 * change them from the feed settings screen.
 */
public final class BlockwatchServerConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("blockwatch-server.json");
	private static BlockwatchServerConfig instance = new BlockwatchServerConfig();

	/** Explosions (TNT, creepers, ...) damage closed blast shields. Off: shields shrug them off and guard what's behind. */
	public boolean explosionsDamageShields = true;

	/** Elytra redeployment: how far (blocks) a launcher reaches, capped by the server's simulation distance. */
	public int redeployRadius = 128;
	/** A fall counts as dangerous when the drop to the ground (from where it began) is at least this many blocks. */
	public int redeployDangerHeight = DEFAULT_DANGER_HEIGHT;
	/** The elytra is called once the player has fallen this percent of that drop. */
	public int redeployTriggerPercent = 20;
	/** Only rescue falls that began within a few seconds of gliding (a broken or stalled elytra), not any fall. */
	public boolean redeployOnlyAfterGliding = false;
	/** Which defaults this file has been brought up to (see load). */
	public int redeployVersion = 0;
	/** Roughly where a fall stops being survivable at full health. */
	private static final int DEFAULT_DANGER_HEIGHT = 24;

	public static BlockwatchServerConfig get() {
		return instance;
	}

	public static void load() {
		if (Files.exists(FILE)) {
			try (Reader reader = Files.newBufferedReader(FILE)) {
				BlockwatchServerConfig loaded = GSON.fromJson(reader, BlockwatchServerConfig.class);
				if (loaded != null) {
					instance = loaded;
				}
			} catch (IOException | RuntimeException e) {
				Blockwatch.LOGGER.warn("Couldn't read {}, using defaults", FILE, e);
			}
		}
		// 0.22: only real, high drops count; files from before that carry the old, lower number.
		if (instance.redeployVersion < 1) {
			instance.redeployDangerHeight = DEFAULT_DANGER_HEIGHT;
			instance.redeployVersion = 1;
		}
		save();
	}

	public static void save() {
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
