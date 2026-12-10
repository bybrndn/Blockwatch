package com.blockwatch.block;

import net.minecraft.util.StringRepresentable;

/** How the Large Wall TV hangs: on its wall bracket, flat against the wall, or tilted down. */
public enum TvMount implements StringRepresentable {
	STANDARD("standard"),
	FLUSH("flush"),
	TILTED("tilted");

	/** How far the tilted TV leans forward at the top, in degrees. The model files use the same angle. */
	public static final float TILT_DEGREES = 10.0F;

	private final String name;

	TvMount(String name) {
		this.name = name;
	}

	public TvMount next() {
		return values()[(this.ordinal() + 1) % values().length];
	}

	@Override
	public String getSerializedName() {
		return this.name;
	}
}
