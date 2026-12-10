package com.blockwatch.client.screen;

import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.client.anim.MenuAnimator;
import com.blockwatch.client.feed.FeedManager;
import com.blockwatch.network.UpdateCameraPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Name and aim a camera. Changes preview live on any screen showing it, and in the panel on the right;
 * Done saves them, Cancel puts them back.
 */
public class CameraSettingsScreen extends Screen {
	private static final int PREVIEW_WIDTH = 160;
	private static final int PREVIEW_HEIGHT = 80;
	private final BlockPos pos;
	private final String originalName;
	private final float originalYaw;
	private final float originalPitch;
	private final float originalFov;
	private EditBox nameBox;
	private float yaw;
	private float pitch;
	private float fov;
	private CameraBlockEntity.MotionMode motion;
	private boolean saved;
	private boolean openingFeedSettings;
	private final MenuAnimator animator = new MenuAnimator();

	public CameraSettingsScreen(CameraBlockEntity camera) {
		super(Component.translatable("screen.blockwatch.camera.title"));
		this.pos = camera.getBlockPos().immutable();
		this.originalName = camera.getName();
		this.originalYaw = camera.getYaw();
		this.originalPitch = camera.getPitch();
		this.originalFov = camera.getFov();
		this.yaw = this.originalYaw;
		this.pitch = this.originalPitch;
		this.fov = this.originalFov;
		this.motion = camera.getMotionMode();
	}

	@Override
	protected void init() {
		int controlsWidth = 200;
		int totalWidth = controlsWidth + 16 + PREVIEW_WIDTH;
		int left = (this.width - totalWidth) / 2;
		int top = Math.max(30, this.height / 2 - 75);

		this.openingFeedSettings = false;
		String currentName = this.nameBox != null ? this.nameBox.getValue() : this.originalName;
		this.nameBox = new EditBox(this.font, left, top, controlsWidth, 20, Component.translatable("screen.blockwatch.camera.name"));
		this.nameBox.setMaxLength(CameraBlockEntity.MAX_NAME_LENGTH);
		this.nameBox.setValue(currentName);
		this.nameBox.setHint(Component.translatable("screen.blockwatch.camera.name"));
		this.nameBox.setResponder(value -> this.preview());
		this.addRenderableWidget(this.nameBox);

		this.withHelp(new ValueSlider(left, top + 26, controlsWidth, -180, 180, 1, this.yaw,
			v -> Component.translatable("screen.blockwatch.camera.yaw", (int) v), v -> {
				this.yaw = (float) v;
				this.preview();
			}), "screen.blockwatch.camera.yaw.help");
		this.withHelp(new ValueSlider(left, top + 50, controlsWidth, -90, 90, 1, this.pitch,
			v -> Component.translatable("screen.blockwatch.camera.pitch", (int) v), v -> {
				this.pitch = (float) v;
				this.preview();
			}), "screen.blockwatch.camera.pitch.help");
		this.withHelp(new ValueSlider(left, top + 74, controlsWidth, CameraBlockEntity.MIN_FOV, CameraBlockEntity.MAX_FOV, 1, this.fov,
			v -> Component.translatable("screen.blockwatch.camera.fov", (int) v), v -> {
				this.fov = (float) v;
				this.preview();
			}), "screen.blockwatch.camera.fov.help");
		this.addRenderableWidget(Button.builder(Component.translatable("screen.blockwatch.camera.feed_settings"),
			button -> {
				this.openingFeedSettings = true;
				this.minecraft.gui.setScreen(new FeedSettingsScreen(this));
			}).bounds(left, top + 124, controlsWidth, 20).build());
		this.withHelp(net.minecraft.client.gui.components.CycleButton.<CameraBlockEntity.MotionMode>builder(
				mode -> Component.translatable("screen.blockwatch.camera.motion." + mode.name().toLowerCase(java.util.Locale.ROOT)), this.motion)
			.withValues(CameraBlockEntity.MotionMode.values())
			.create(left, top + 100, controlsWidth, 20, Component.translatable("screen.blockwatch.camera.motion"), (button, value) -> this.motion = value),
			"screen.blockwatch.camera.motion.help");

		int buttonsTop = top + 156;
		this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> this.save())
			.bounds(this.width / 2 - 154, buttonsTop, 150, 20).build());
		this.addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> this.onClose())
			.bounds(this.width / 2 + 4, buttonsTop, 150, 20).build());
		this.preview();
		this.animator.widgetsRebuilt();
	}

	private void withHelp(AbstractWidget widget, String key) {
		widget.setTooltip(Tooltip.create(Component.translatable(key)));
		this.addRenderableWidget(widget);
	}

	private @Nullable CameraBlockEntity camera() {
		return this.minecraft != null && this.minecraft.level != null && this.minecraft.level.getBlockEntity(this.pos) instanceof CameraBlockEntity camera
			? camera
			: null;
	}

	private void preview() {
		CameraBlockEntity camera = this.camera();
		if (camera != null && this.nameBox != null) {
			camera.applyPreview(this.nameBox.getValue(), this.yaw, this.pitch, this.fov);
		}
	}

	private void save() {
		this.saved = true;
		ClientPlayNetworking.send(new UpdateCameraPayload(this.pos, CameraBlockEntity.sanitizeName(this.nameBox.getValue()), this.yaw, this.pitch, this.fov, this.motion.ordinal()));
		this.minecraft.gui.setScreen(null);
	}

	@Override
	public void removed() {
		if (!this.saved && !this.openingFeedSettings) {
			CameraBlockEntity camera = this.camera();
			if (camera != null) {
				camera.applyPreview(this.originalName, this.originalYaw, this.originalPitch, this.originalFov);
			}
		}
		super.removed();
	}

	@Override
	public void tick() {
		if (this.camera() == null) {
			this.minecraft.gui.setScreen(null);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		this.animator.apply(this);
		super.extractRenderState(graphics, mouseX, mouseY, a);
		graphics.centeredText(this.font, this.animator.typed(this.title.getString(), 0L, 350L), this.width / 2, 12, 0xFFFFFFFF);

		int controlsWidth = 200;
		int totalWidth = controlsWidth + 16 + PREVIEW_WIDTH;
		int previewLeft = (this.width - totalWidth) / 2 + controlsWidth + 16;
		int previewTop = Math.max(30, this.height / 2 - 75);
		float open = com.blockwatch.client.anim.Anim.easeOut(this.animator.progress(150L, 300L));
		if (open < 1.0F) {
			// The preview opens from a line in the middle, like the screens do.
			int half = Math.round(PREVIEW_HEIGHT / 2.0F * open);
			int mid = previewTop + PREVIEW_HEIGHT / 2;
			graphics.fill(previewLeft - 1, mid - half - 1, previewLeft + PREVIEW_WIDTH + 1, mid + half + 1, 0xFF7FE6FF);
			return;
		}
		graphics.fill(previewLeft - 1, previewTop - 1, previewLeft + PREVIEW_WIDTH + 1, previewTop + PREVIEW_HEIGHT + 1, 0xFF808080);
		graphics.fill(previewLeft, previewTop, previewLeft + PREVIEW_WIDTH, previewTop + PREVIEW_HEIGHT, 0xFF000000);

		// Keep this camera's feed live while aiming, as if a screen right next to the player showed it.
		FeedManager.get().request(this.pos, 0.0);
		Identifier picture = FeedManager.get().pictureFor(this.pos);
		if (FeedManager.get().pausedForShaders()) {
			graphics.centeredText(this.font, Component.translatable("screen.blockwatch.shaders_paused").getString(), previewLeft + PREVIEW_WIDTH / 2, previewTop + PREVIEW_HEIGHT / 2 - 4, 0xFFAAAAAA);
		} else if (picture != null) {
			boolean flip = com.blockwatch.client.config.BlockwatchConfig.get().flipFeedVertically;
			graphics.blit(picture, previewLeft, previewTop, previewLeft + PREVIEW_WIDTH, previewTop + PREVIEW_HEIGHT, 0.0F, 1.0F, flip ? 0.0F : 1.0F, flip ? 1.0F : 0.0F);
		} else {
			graphics.centeredText(this.font, Component.translatable("screen.blockwatch.standby").getString(), previewLeft + PREVIEW_WIDTH / 2, previewTop + PREVIEW_HEIGHT / 2 - 4, 0xFFAAAAAA);
		}
		graphics.text(this.font, CameraBlockEntity.compass(this.yaw), previewLeft + 4, previewTop + PREVIEW_HEIGHT + 4, 0xFFB8D8FF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
