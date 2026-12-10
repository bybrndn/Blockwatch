package com.blockwatch.client.ui;

import com.blockwatch.client.config.BlockwatchConfig;
import java.util.Locale;

/** Interface colours. The accent is the player's choice; red (alarm) and yellow (lock) always mean the same thing. */
public final class Theme {
	public enum Accent {
		CYAN(0xFF7FE6FF), GREEN(0xFF7FF0A0), AMBER(0xFFFFC060), RED(0xFFFF7A7A), WHITE(0xFFE8ECEF);

		public final int color;

		Accent(int color) {
			this.color = color;
		}

		public static Accent byName(String name) {
			if (name != null) {
				for (Accent accent : values()) {
					if (accent.name().equals(name.toUpperCase(Locale.ROOT))) {
						return accent;
					}
				}
			}
			return CYAN;
		}
	}

	public static final int ALARM = 0xFFFF4040;
	public static final int LOCK = 0xFFFFD040;
	/** Panel backgrounds. */
	public static final int PANEL = 0xE00A1116;
	public static final int PANEL_EDGE = 0xFF22313B;
	public static final int IDLE_EDGE = 0xFF3A4A58;
	public static final int TEXT = 0xFFFFFFFF;
	public static final int TEXT_DIM = 0xFF6F8290;

	private Theme() {
	}

	public static int accent() {
		return Accent.byName(BlockwatchConfig.get().accent).color;
	}

	/** The accent mixed half-way to white: secondary readouts. */
	public static int soft() {
		return mix(accent(), 0xFFFFFFFF, 0.5F);
	}

	/** The accent darkened a lot: fills behind selected things. */
	public static int deep() {
		return mix(accent(), 0xFF000000, 0.78F);
	}

	/** Mixes two colours (alpha too): t = 0 gives a, 1 gives b. */
	public static int mix(int a, int b, float t) {
		t = Math.max(0.0F, Math.min(1.0F, t));
		int r = 0;
		for (int shift = 0; shift < 32; shift += 8) {
			int ca = (a >>> shift) & 0xFF;
			int cb = (b >>> shift) & 0xFF;
			r |= Math.round(ca + (cb - ca) * t) << shift;
		}
		return r;
	}
}
