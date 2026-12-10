package com.blockwatch.client.compat;

import com.blockwatch.client.screen.FeedSettingsScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Mod Menu's settings button for Blockwatch opens the feed settings. Only loaded when Mod Menu is installed
 * (it's a "modmenu" entrypoint), so Blockwatch still runs without it.
 */
public class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return FeedSettingsScreen::new;
	}
}
