package com.blockwatch.client.screen;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** A slider over a numeric range with a step, showing its value through a label function. */
public class ValueSlider extends AbstractSliderButton {
	private final double min;
	private final double max;
	private final double step;
	private final DoubleFunction<Component> label;
	private final DoubleConsumer onChange;

	public ValueSlider(int x, int y, int width, double min, double max, double step, double initial, DoubleFunction<Component> label, DoubleConsumer onChange) {
		super(x, y, width, 20, Component.empty(), toSlider(initial, min, max));
		this.min = min;
		this.max = max;
		this.step = step;
		this.label = label;
		this.onChange = onChange;
		this.updateMessage();
	}

	private static double toSlider(double value, double min, double max) {
		return Mth.clamp((value - min) / (max - min), 0.0, 1.0);
	}

	public double getRealValue() {
		double raw = this.min + this.value * (this.max - this.min);
		return Mth.clamp(Math.round(raw / this.step) * this.step, this.min, this.max);
	}

	public void setRealValue(double value) {
		this.value = toSlider(value, this.min, this.max);
		this.updateMessage();
	}

	@Override
	protected void updateMessage() {
		this.setMessage(this.label.apply(this.getRealValue()));
	}

	@Override
	protected void applyValue() {
		this.onChange.accept(this.getRealValue());
	}
}
