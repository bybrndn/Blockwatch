package com.blockwatch.client.anim;

import com.blockwatch.client.config.BlockwatchConfig;

/** Small helpers for Blockwatch's timed UI animations. Every animation is purely visual and never blocks input. */
public final class Anim {
	private Anim() {
	}

	public static boolean enabled() {
		return BlockwatchConfig.get().animations;
	}

	/** Where t falls between start and end, clamped to 0..1. */
	public static float phase(float t, float start, float end) {
		if (t <= start) {
			return 0.0F;
		}
		if (t >= end) {
			return 1.0F;
		}
		return (t - start) / (end - start);
	}

	public static float easeOut(float x) {
		float inv = 1.0F - x;
		return 1.0F - inv * inv * inv;
	}

	public static float easeInOut(float x) {
		return x < 0.5F ? 4.0F * x * x * x : 1.0F - (float) Math.pow(-2.0F * x + 2.0F, 3.0) / 2.0F;
	}

	/** A slight overshoot, for things that pop into place. */
	public static float easeOutBack(float x) {
		float c1 = 1.70158F;
		float c3 = c1 + 1.0F;
		float m = x - 1.0F;
		return 1.0F + c3 * m * m * m + c1 * m * m;
	}

	/** Multiplies a colour's alpha by a factor. */
	public static int alpha(int argb, float factor) {
		int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0.0F, Math.min(1.0F, factor)));
		return (a << 24) | (argb & 0x00FFFFFF);
	}

	/** Font rendering drops text with very low alpha, so text that should be invisible is skipped instead. */
	public static boolean visible(float alpha) {
		return alpha > 0.04F;
	}
}
