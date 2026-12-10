package com.blockwatch.client.anim;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Util;

/**
 * Pops a menu's widgets in one after another: each slides up a few pixels and fades in.
 * Widgets stay clickable the whole time, so the animation never gets in the way.
 */
public final class MenuAnimator {
	private static final long STAGGER_MILLIS = 45L;
	private static final long POP_MILLIS = 260L;
	private static final int RISE_PIXELS = 8;

	private final long start = Util.getMillis();
	private final Map<AbstractWidget, Integer> restingY = new IdentityHashMap<>();
	private boolean finished;

	/** Milliseconds since the menu first opened. */
	public long elapsed() {
		return Util.getMillis() - this.start;
	}

	/** 0..1 for something that should appear after delayMillis and take durationMillis. */
	public float progress(long delayMillis, long durationMillis) {
		if (!Anim.enabled()) {
			return 1.0F;
		}
		return Anim.phase(this.elapsed(), delayMillis, delayMillis + durationMillis);
	}

	/** Call at the start of each frame, before the widgets draw. */
	public void apply(Screen screen) {
		if (this.finished) {
			return;
		}
		boolean enabled = Anim.enabled();
		long elapsed = this.elapsed();
		int index = 0;
		boolean anyRunning = false;
		for (GuiEventListener child : screen.children()) {
			if (!(child instanceof AbstractWidget widget)) {
				continue;
			}
			Integer rest = this.restingY.get(widget);
			if (rest == null) {
				rest = widget.getY();
				this.restingY.put(widget, rest);
			}
			float p = enabled ? Anim.phase(elapsed, index * STAGGER_MILLIS, index * STAGGER_MILLIS + POP_MILLIS) : 1.0F;
			float e = Anim.easeOutBack(p);
			widget.setAlpha(Math.max(0.0F, Math.min(1.0F, p * 1.6F)));
			widget.setY(rest + Math.round((1.0F - e) * RISE_PIXELS));
			if (p < 1.0F) {
				anyRunning = true;
			}
			index++;
		}
		if (!anyRunning && index > 0) {
			this.finished = true;
		}
	}

	/** Forget widget positions after the screen rebuilds its widgets (for example on resize). */
	public void widgetsRebuilt() {
		this.restingY.clear();
		this.finished = false;
	}

	/** The first part of a string, as if it is being typed out over durationMillis after delayMillis. */
	public String typed(String text, long delayMillis, long durationMillis) {
		float p = this.progress(delayMillis, durationMillis);
		return text.substring(0, Math.round(text.length() * p));
	}
}
