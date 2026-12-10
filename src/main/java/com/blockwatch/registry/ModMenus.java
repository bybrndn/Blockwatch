package com.blockwatch.registry;

import com.blockwatch.Blockwatch;
import com.blockwatch.menu.ConsoleModuleMenu;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;

public final class ModMenus {
	public static final ExtendedMenuType<ConsoleModuleMenu, BlockPos> CONSOLE_MODULES = Registry.register(BuiltInRegistries.MENU, Blockwatch.id("console_modules"),
		new ExtendedMenuType<>(ConsoleModuleMenu::new, BlockPos.STREAM_CODEC));

	private ModMenus() {
	}

	public static void init() {
	}
}
