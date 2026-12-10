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
