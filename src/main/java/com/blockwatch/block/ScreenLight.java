package com.blockwatch.block;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * Screens that show a camera give off a little light, like a lit monitor in a dark room. LIT is vanilla's "lit"
 * property; ScreenBlockEntity and ConsoleBlockEntity switch it when cameras are linked or cleared.
 */
public final class ScreenLight {
	public static final BooleanProperty LIT = BlockStateProperties.LIT;
	public static final int LEVEL = 6;

	private ScreenLight() {
	}

	public static int emission(BlockState state) {
		return state.hasProperty(LIT) && state.getValue(LIT) ? LEVEL : 0;
	}
}
