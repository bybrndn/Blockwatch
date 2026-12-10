package com.blockwatch.block;

import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import org.jspecify.annotations.Nullable;

/** Which neighbouring monitor an angled desk monitor leans its edge against, if any. */
public enum MonitorHinge implements StringRepresentable {
	NONE("none", null, 0.0F),
	NORTH("north", Direction.NORTH, 0.0F),
	EAST("east", Direction.EAST, 90.0F),
	SOUTH("south", Direction.SOUTH, 180.0F),
	WEST("west", Direction.WEST, 270.0F);

	private final String name;
	private final @Nullable Direction direction;
	private final float compass;

	MonitorHinge(String name, @Nullable Direction direction, float compass) {
		this.name = name;
		this.direction = direction;
		this.compass = compass;
	}

	public @Nullable Direction direction() {
		return this.direction;
	}

	/** Compass angle of the neighbour, clockwise from north. */
	public float compass() {
		return this.compass;
	}

	public static MonitorHinge of(Direction direction) {
		return switch (direction) {
			case NORTH -> NORTH;
			case EAST -> EAST;
			case SOUTH -> SOUTH;
			case WEST -> WEST;
			default -> NONE;
		};
	}

	@Override
	public String getSerializedName() {
		return this.name;
	}
}
