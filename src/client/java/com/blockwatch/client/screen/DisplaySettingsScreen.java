package com.blockwatch.client.screen;

import com.blockwatch.client.anim.Anim;
import com.blockwatch.client.anim.MenuAnimator;
import com.blockwatch.client.config.BlockwatchConfig;
import com.blockwatch.client.ui.Theme;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** How the console and camera view look: layout, side of the list, accent colour, readouts and scanlines. */
public class DisplaySettingsScreen extends Screen {
	private final @Nullable Screen parent;
	private final MenuAnimator animator = new MenuAnimator();

	public DisplaySettingsScreen(@Nullable Screen parent) {
		super(Component.translatable("screen.blockwatch.display.title"));
		this.parent = parent;
	}

	private <T extends AbstractWidget> T withHelp(T widget, String key) {
		widget.setTooltip(Tooltip.create(Component.translatable(key)));
		this.addRenderableWidget(widget);
		return widget;
	}

	private int top() {
		return Math.max(32, this.height / 6);
	}

	@Override
	protected void init() {
		BlockwatchConfig config = BlockwatchConfig.get();
		int left = this.width / 2 - 155;
		int right = this.width / 2 + 5;
		int top = this.top();
		this.withHelp(CycleButton.<String>builder(
				v -> Component.translatable("screen.blockwatch.display.layout." + v.toLowerCase(Locale.ROOT)), config.consoleLayout)
			.withValues("SPLIT", "FULL", "GRID")
			.create(left, top, 150, 20, Component.translatable("screen.blockwatch.display.layout"), (b, v) -> config.consoleLayout = v),
			"screen.blockwatch.display.layout.help");
		this.withHelp(CycleButton.<Boolean>builder(
				v -> Component.translatable(v ? "screen.blockwatch.display.side.left" : "screen.blockwatch.display.side.right"), config.sideListLeft)
			.withValues(false, true)
			.create(right, top, 150, 20, Component.translatable("screen.blockwatch.display.side"), (b, v) -> config.sideListLeft = v),
			"screen.blockwatch.display.side.help");
		this.withHelp(CycleButton.<Theme.Accent>builder(
				v -> Component.translatable("screen.blockwatch.display.accent." + v.name().toLowerCase(Locale.ROOT)).withColor(v.color & 0xFFFFFF),
				Theme.Accent.byName(config.accent))
			.withValues(Theme.Accent.values())
			.create(left, top + 24, 150, 20, Component.translatable("screen.blockwatch.display.accent"), (b, v) -> config.accent = v.name()),
			"screen.blockwatch.display.accent.help");
		this.withHelp(CycleButton.<Boolean>builder(
				v -> Component.translatable(v ? "screen.blockwatch.display.hud.minimal" : "screen.blockwatch.display.hud.full"), config.minimalHud)
			.withValues(false, true)
			.create(right, top + 24, 150, 20, Component.translatable("screen.blockwatch.display.hud"), (b, v) -> config.minimalHud = v),
			"screen.blockwatch.display.hud.help");
		this.withHelp(CycleButton.onOffBuilder(config.scanlines)
			.create(left, top + 48, 150, 20, Component.translatable("screen.blockwatch.display.scanlines"), (b, v) -> config.scanlines = v),
			"screen.blockwatch.display.scanlines.help");
		this.withHelp(CycleButton.onOffBuilder(config.animations)
			.create(right, top + 48, 150, 20, Component.translatable("screen.blockwatch.settings.animations"), (b, v) -> config.animations = v),
			"screen.blockwatch.settings.animations.help");
		this.withHelp(CycleButton.onOffBuilder(config.minimap)
			.create(left, top + 72, 150, 20, Component.translatable("screen.blockwatch.display.minimap"), (b, v) -> config.minimap = v),
			"screen.blockwatch.display.minimap.help");
		this.withHelp(CycleButton.<String>builder(
				v -> Component.translatable("screen.blockwatch.display.minimap.size." + v.toLowerCase(Locale.ROOT)), config.minimapSize)
			.withValues("SMALL", "MEDIUM", "LARGE")
			.create(right, top + 72, 150, 20, Component.translatable("screen.blockwatch.display.minimap.size"), (b, v) -> config.minimapSize = v),
			"screen.blockwatch.display.minimap.size.help");
		this.withHelp(CycleButton.<Integer>builder(
				v -> Component.translatable("screen.blockwatch.display.minimap.range.value", v, v), config.minimapSpan)
			.withValues(30, 60, 90, 120)
			.create(left, top + 96, 150, 20, Component.translatable("screen.blockwatch.display.minimap.range"), (b, v) -> config.minimapSpan = v),
			"screen.blockwatch.display.minimap.range.help");
		this.withHelp(CycleButton.onOffBuilder(config.minimapLabels)
			.create(right, top + 96, 150, 20, Component.translatable("screen.blockwatch.display.minimap.labels"), (b, v) -> config.minimapLabels = v),
			"screen.blockwatch.display.minimap.labels.help");
		this.withHelp(CycleButton.<String>builder(
				v -> Component.translatable("screen.blockwatch.display.minimap.corner." + v.toLowerCase(Locale.ROOT)), config.minimapCorner)
			.withValues("AUTO", "BOTTOM_LEFT", "BOTTOM_RIGHT")
			.create(left, top + 120, 150, 20, Component.translatable("screen.blockwatch.display.minimap.corner"), (b, v) -> config.minimapCorner = v),
			"screen.blockwatch.display.minimap.corner.help");
		this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> this.onClose())
			.bounds(this.width / 2 - 100, top + 176, 200, 20).build());
		this.animator.widgetsRebuilt();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		this.animator.apply(this);
		super.extractRenderState(graphics, mouseX, mouseY, a);
		int top = this.top();
		graphics.centeredText(this.font, this.animator.typed(this.title.getString(), 0L, 350L), this.width / 2, top - 20, 0xFFFFFFFF);
		// A small preview of the accent colour: a bracketed swatch under the buttons.
		float swatch = this.animator.progress(400L, 300L);
		if (Anim.visible(swatch)) {
			int accent = Theme.accent();
			int cx = this.width / 2;
			int y = top + 152;
			int w = Math.round(120 * Anim.easeOut(swatch));
			graphics.fill(cx - w / 2, y, cx + w / 2, y + 1, Anim.alpha(accent, swatch));
			graphics.fill(cx - w / 2, y + 22, cx + w / 2, y + 23, Anim.alpha(accent, swatch * 0.5F));
			graphics.centeredText(this.font, Component.translatable("screen.blockwatch.display.preview").getString(), cx, y + 8, Anim.alpha(Theme.soft(), swatch));
		}
	}

	@Override
	public void onClose() {
		BlockwatchConfig.save();
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
