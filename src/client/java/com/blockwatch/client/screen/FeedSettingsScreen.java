package com.blockwatch.client.screen;

import com.blockwatch.client.anim.MenuAnimator;
import com.blockwatch.client.config.BlockwatchConfig;
import com.blockwatch.client.feed.FeedManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Performance settings for live feeds. Hover over any setting for an explanation.
 * Opened from a camera's settings, the /blockwatch command or a key you bind.
 */
public class FeedSettingsScreen extends Screen {
	private final @Nullable Screen parent;
	private final MenuAnimator animator = new MenuAnimator();

	public FeedSettingsScreen(@Nullable Screen parent) {
		super(Component.translatable("screen.blockwatch.settings.title"));
		this.parent = parent;
	}

	private <T extends AbstractWidget> T withHelp(T widget, String key) {
		widget.setTooltip(Tooltip.create(Component.translatable(key)));
		this.addRenderableWidget(widget);
		return widget;
	}

	@Override
	protected void init() {
		BlockwatchConfig config = BlockwatchConfig.get();
		int left = this.width / 2 - 155;
		int right = this.width / 2 + 5;
		int top = Math.max(32, this.height / 6);
		int resolutionIndex = 0;
		for (int i = 0; i < BlockwatchConfig.RESOLUTIONS.length; i++) {
			if (BlockwatchConfig.RESOLUTIONS[i] == config.feedWidth) {
				resolutionIndex = i;
			}
		}

		this.withHelp(new ValueSlider(left, top, 150, 0, BlockwatchConfig.RESOLUTIONS.length - 1, 1, resolutionIndex,
			v -> {
				int w = BlockwatchConfig.RESOLUTIONS[(int) v];
				return Component.translatable("screen.blockwatch.settings.resolution", w + "x" + w / 2);
			},
			v -> config.feedWidth = BlockwatchConfig.RESOLUTIONS[(int) v]), "screen.blockwatch.settings.resolution.help");
		this.withHelp(new ValueSlider(right, top, 150, 1, 30, 1, config.updatesPerSecond,
			v -> Component.translatable("screen.blockwatch.settings.update_rate", (int) v), v -> config.updatesPerSecond = (int) v),
			"screen.blockwatch.settings.update_rate.help");
		this.withHelp(new ValueSlider(left, top + 24, 150, 1, 16, 1, config.maxLiveFeeds,
			v -> Component.translatable("screen.blockwatch.settings.max_feeds", (int) v), v -> config.maxLiveFeeds = (int) v),
			"screen.blockwatch.settings.max_feeds.help");
		this.withHelp(new ValueSlider(right, top + 24, 150, 2, 16, 1, config.feedViewDistance,
			v -> Component.translatable("screen.blockwatch.settings.view_distance", (int) v), v -> config.feedViewDistance = (int) v),
			"screen.blockwatch.settings.view_distance.help");
		this.withHelp(new ValueSlider(left, top + 48, 150, 5, 75, 5, config.frameBudgetPercent,
			v -> Component.translatable("screen.blockwatch.settings.budget", (int) v), v -> config.frameBudgetPercent = (int) v),
			"screen.blockwatch.settings.budget.help");
		this.withHelp(new ValueSlider(right, top + 48, 150, 8, 128, 4, config.screenUpdateDistance,
			v -> Component.translatable("screen.blockwatch.settings.screen_distance", (int) v), v -> config.screenUpdateDistance = (int) v),
			"screen.blockwatch.settings.screen_distance.help");
		this.withHelp(CycleButton.onOffBuilder(config.cloudsInFeeds)
			.create(left, top + 72, 150, 20, Component.translatable("screen.blockwatch.settings.clouds"), (button, value) -> config.cloudsInFeeds = value),
			"screen.blockwatch.settings.clouds.help");
		this.withHelp(CycleButton.onOffBuilder(config.flipFeedVertically)
			.create(right, top + 72, 150, 20, Component.translatable("screen.blockwatch.settings.flip"), (button, value) -> config.flipFeedVertically = value),
			"screen.blockwatch.settings.flip.help");

		this.withHelp(CycleButton.onOffBuilder(config.animations)
			.create(left, top + 96, 150, 20, Component.translatable("screen.blockwatch.settings.animations"), (button, value) -> config.animations = value),
			"screen.blockwatch.settings.animations.help");
		this.withHelp(CycleButton.onOffBuilder(config.showCoordinates)
			.create(right, top + 96, 150, 20, Component.translatable("screen.blockwatch.settings.coords"), (button, value) -> config.showCoordinates = value),
			"screen.blockwatch.settings.coords.help");

		CycleButton<Boolean> shaderFeeds = this.withHelp(CycleButton.onOffBuilder(config.shadersInFeeds)
			.create(left, top + 120, 150, 20, Component.translatable("screen.blockwatch.settings.shader_feeds"), (button, value) -> config.shadersInFeeds = value),
			"screen.blockwatch.settings.shader_feeds.help");
		shaderFeeds.active = com.blockwatch.client.compat.ModCompat.IRIS;
		CycleButton<Boolean> shadows = this.withHelp(CycleButton.onOffBuilder(config.shadowsInFeeds)
			.create(right, top + 120, 150, 20, Component.translatable("screen.blockwatch.settings.shadows"), (button, value) -> config.shadowsInFeeds = value),
			"screen.blockwatch.settings.shadows.help");
		shadows.active = com.blockwatch.client.compat.ModCompat.IRIS;

		this.withHelp(CycleButton.onOffBuilder(config.trackingBoxes)
			.create(left, top + 144, 150, 20, Component.translatable("screen.blockwatch.settings.tracking"), (button, value) -> config.trackingBoxes = value),
			"screen.blockwatch.settings.tracking.help");
		CycleButton<Boolean> lods = this.withHelp(CycleButton.onOffBuilder(config.lodsInFeeds)
			.create(left, top + 168, 150, 20, Component.translatable("screen.blockwatch.settings.lods"), (button, value) -> config.lodsInFeeds = value),
			"screen.blockwatch.settings.lods.help");
		lods.active = com.blockwatch.client.compat.ModCompat.DISTANT_HORIZONS;
		this.withHelp(Button.builder(Component.translatable("screen.blockwatch.settings.display"), button -> {
				BlockwatchConfig.save();
				this.minecraft.gui.setScreen(new DisplaySettingsScreen(this));
			}).bounds(right, top + 168, 150, 20).build(),
			"screen.blockwatch.settings.display.help");

		// A gameplay rule, so the server's: changeable here in singleplayer (or from the title screen), not on a server.
		CycleButton<Boolean> explosions = this.withHelp(CycleButton.onOffBuilder(com.blockwatch.BlockwatchServerConfig.get().explosionsDamageShields)
			.create(right, top + 144, 150, 20, Component.translatable("screen.blockwatch.settings.explosions"), (button, value) -> {
				com.blockwatch.BlockwatchServerConfig.get().explosionsDamageShields = value;
				com.blockwatch.BlockwatchServerConfig.save();
			}),
			"screen.blockwatch.settings.explosions.help");
		explosions.active = this.minecraft.level == null || this.minecraft.hasSingleplayerServer();

		this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> this.onClose())
			.bounds(this.width / 2 - 75, top + 192, 150, 20).build());
		this.animator.widgetsRebuilt();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		this.animator.apply(this);
		super.extractRenderState(graphics, mouseX, mouseY, a);
		int top = Math.max(32, this.height / 6);
		graphics.centeredText(this.font, this.animator.typed(this.title.getString(), 0L, 350L), this.width / 2, top - 20, 0xFFFFFFFF);
		// One line under the buttons: the slow-down warning when feeds are being throttled, otherwise the hover hint.
		int speed = (int) Math.round(FeedManager.get().budgetScale() * 100.0);
		float hint = this.animator.progress(500L, 300L);
		if (speed < 100) {
			graphics.centeredText(this.font, Component.translatable("screen.blockwatch.settings.speed", speed).getString(), this.width / 2, top + 220, 0xFFFFC060);
		} else if (hint > 0.04F) {
			graphics.centeredText(this.font, Component.translatable("screen.blockwatch.settings.hover_hint").getString(), this.width / 2, top + 220,
				com.blockwatch.client.anim.Anim.alpha(0xFFA0A0A0, hint));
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
