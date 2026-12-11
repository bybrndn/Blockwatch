package com.blockwatch.client.screen;

import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.client.anim.Anim;
import com.blockwatch.client.anim.MenuAnimator;
import com.blockwatch.client.config.BlockwatchConfig;
import com.blockwatch.client.feed.FeedManager;
import com.blockwatch.client.ui.Theme;
import com.blockwatch.network.UpdateCameraPayload;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;

/**
 * Name and aim a camera, in the same look as the console's module menu: one dark panel, an accent line drawing across
 * the top, the title typing in and the rows popping in one after another. Changes preview live on every screen showing
 * the camera and in the picture on the right; Save keeps them, Cancel (or Esc) puts them back. The motion alarm is set
 * from a Camera Console.
 */
public class CameraSettingsScreen extends Screen {
	private static final int W = 380;
	private static final int H = 206;
	private static final int PREVIEW_W = 168;
	private static final int PREVIEW_H = 84;
	private static final int CONTROLS_W = 172;
	private static final int ROW_H = 26;
	private static final int TRACK_H = 4;
	private static final int BUTTON_H = 16;

	private final BlockPos pos;
	private final String originalName;
	private final float originalYaw;
	private final float originalPitch;
	private final float originalFov;
	private @Nullable EditBox nameBox;
	private float yaw;
	private float pitch;
	private float fov;
	private boolean saved;
	private boolean openingFeedSettings;
	/** The slider being dragged (0 turn, 1 tilt, 2 zoom), or -1. */
	private int dragging = -1;
	private final MenuAnimator animator = new MenuAnimator();
	private int x0;
	private int y0;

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
	}

	// ---- Rows: 0 turn, 1 tilt, 2 zoom ----

	private static final String[] ROW_KEYS = {"yaw", "pitch", "fov"};

	private double min(int row) {
		return switch (row) {
			case 0 -> -180.0;
			case 1 -> -90.0;
			default -> CameraBlockEntity.MIN_FOV;
		};
	}

	private double max(int row) {
		return switch (row) {
			case 0 -> 180.0;
			case 1 -> 90.0;
			default -> CameraBlockEntity.MAX_FOV;
		};
	}

	private float value(int row) {
		return switch (row) {
			case 0 -> this.yaw;
			case 1 -> this.pitch;
			default -> this.fov;
		};
	}

	private void set(int row, double value) {
		float v = (float) Math.round(Mth.clamp(value, this.min(row), this.max(row)));
		switch (row) {
			case 0 -> this.yaw = v;
			case 1 -> this.pitch = v;
			default -> this.fov = v;
		}
		this.preview();
	}

	private String readout(int row) {
		int v = Math.round(this.value(row));
		return switch (row) {
			case 0 -> v + "°  " + CameraBlockEntity.compass(this.yaw);
			case 1 -> v + "°";
			default -> String.format(Locale.ROOT, "%d°  %.1fx", v, 70.0F / Math.max(1.0F, this.fov));
		};
	}

	private int controlsX() {
		return this.x0 + 12;
	}

	private int rowTop(int row) {
		return this.y0 + 72 + row * ROW_H;
	}

	private int trackY(int row) {
		return this.rowTop(row) + 13;
	}

	/** Which slider row the point is on (its label and track), or -1. */
	private int rowAt(double x, double y) {
		int left = this.controlsX();
		if (x < left - 2 || x > left + CONTROLS_W + 2) {
			return -1;
		}
		for (int row = 0; row < 3; row++) {
			int top = this.rowTop(row);
			if (y >= top && y < top + ROW_H - 4) {
				return row;
			}
		}
		return -1;
	}

	private void dragTo(int row, double x) {
		double t = Mth.clamp((x - this.controlsX()) / CONTROLS_W, 0.0, 1.0);
		this.set(row, this.min(row) + t * (this.max(row) - this.min(row)));
	}

	// ---- Buttons along the bottom ----

	private enum Button {
		FEED, CANCEL, SAVE
	}

	private String label(Button button) {
		return switch (button) {
			case FEED -> Component.translatable("screen.blockwatch.camera.button.feed").getString();
			case CANCEL -> Component.translatable("screen.blockwatch.camera.button.cancel").getString();
			case SAVE -> Component.translatable("screen.blockwatch.camera.button.save").getString();
		};
	}

	/** {x0, x1} of a button. Feed settings on the left, Cancel and Save on the right. */
	private int[] buttonSpan(Button button) {
		int y = this.y0 + H - 12 - BUTTON_H;
		int pad = 9;
		if (button == Button.FEED) {
			int w = this.font.width(this.label(button)) + 2 * pad;
			return new int[] {this.x0 + 12, this.x0 + 12 + w, y};
		}
		int saveW = this.font.width(this.label(Button.SAVE)) + 2 * pad;
		int saveX1 = this.x0 + W - 12;
		if (button == Button.SAVE) {
			return new int[] {saveX1 - saveW, saveX1, y};
		}
		int cancelW = this.font.width(this.label(Button.CANCEL)) + 2 * pad;
		int cancelX1 = saveX1 - saveW - 4;
		return new int[] {cancelX1 - cancelW, cancelX1, y};
	}

	private @Nullable Button buttonAt(double x, double y) {
		for (Button button : Button.values()) {
			int[] span = this.buttonSpan(button);
			if (x >= span[0] && x < span[1] && y >= span[2] && y < span[2] + BUTTON_H) {
				return button;
			}
		}
		return null;
	}

	private void press(Button button) {
		switch (button) {
			case FEED -> {
				this.openingFeedSettings = true;
				this.minecraft.gui.setScreen(new FeedSettingsScreen(this));
			}
			case CANCEL -> this.onClose();
			case SAVE -> this.save();
		}
	}

	// ---- Screen ----

	@Override
	protected void init() {
		this.x0 = (this.width - W) / 2;
		this.y0 = Math.max(8, (this.height - H) / 2);
		this.openingFeedSettings = false;
		String currentName = this.nameBox != null ? this.nameBox.getValue() : this.originalName;
		this.nameBox = new EditBox(this.font, this.controlsX() + 5, this.y0 + 49, CONTROLS_W - 10, 10, Component.translatable("screen.blockwatch.camera.name"));
		this.nameBox.setBordered(false);
		this.nameBox.setMaxLength(CameraBlockEntity.MAX_NAME_LENGTH);
		this.nameBox.setValue(currentName);
		this.nameBox.setHint(Component.translatable("screen.blockwatch.camera.name_hint"));
		this.nameBox.setResponder(value -> this.preview());
		this.addRenderableWidget(this.nameBox);
		this.preview();
		this.animator.widgetsRebuilt();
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
		CameraBlockEntity camera = this.camera();
		int motion = camera != null ? camera.getMotionMode().ordinal() : 0;
		String name = this.nameBox != null ? this.nameBox.getValue() : this.originalName;
		ClientPlayNetworking.send(new UpdateCameraPayload(this.pos, CameraBlockEntity.sanitizeName(name), this.yaw, this.pitch, this.fov, motion));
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
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		Button button = this.buttonAt(event.x(), event.y());
		if (button != null) {
			this.press(button);
			return true;
		}
		int row = this.rowAt(event.x(), event.y());
		if (row >= 0) {
			this.dragging = row;
			this.dragTo(row, event.x());
			if (this.nameBox != null) {
				this.nameBox.setFocused(false);
			}
			return true;
		}
		this.dragging = -1;
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (this.dragging >= 0) {
			this.dragTo(this.dragging, event.x());
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		int row = this.rowAt(x, y);
		if (row >= 0) {
			// Fine-tuning: one degree per notch (zoom in on scroll-up, like the console).
			double step = row == 2 ? -Math.signum(scrollY) : Math.signum(scrollY);
			this.set(row, this.value(row) + step);
			return true;
		}
		return super.mouseScrolled(x, y, scrollX, scrollY);
	}

	private float in(long delay, long duration) {
		return this.animator.progress(delay, duration);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		// The panel goes on top of the usual dimmed background and under the name field.
		super.extractBackground(graphics, mouseX, mouseY, a);
		this.drawPanel(graphics, mouseX, mouseY);
	}

	private void drawPanel(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int x1 = this.x0 + W;
		int y1 = this.y0 + H;
		int accent = Theme.accent();
		float panel = Anim.easeOut(this.in(0L, 250L));
		graphics.fill(this.x0, this.y0, x1, y1, Anim.alpha(0xF00A1116, panel));
		graphics.fill(this.x0, this.y0, x1, this.y0 + 1, Anim.alpha(Theme.PANEL_EDGE, panel));
		graphics.fill(this.x0, y1 - 1, x1, y1, Anim.alpha(Theme.PANEL_EDGE, panel));
		graphics.fill(this.x0, this.y0, this.x0 + 1, y1, Anim.alpha(Theme.PANEL_EDGE, panel));
		graphics.fill(x1 - 1, this.y0, x1, y1, Anim.alpha(Theme.PANEL_EDGE, panel));
		int line = Math.round(W * Anim.easeOut(this.in(120L, 400L)));
		graphics.fill(this.x0, this.y0, this.x0 + line, this.y0 + 1, accent);

		// Title, and where the camera is on the right.
		String title = this.title.getString().toUpperCase(Locale.ROOT);
		graphics.text(this.font, this.animator.typed(title, 150L, 300L), this.x0 + 12, this.y0 + 12, Theme.TEXT, false);
		float infoIn = this.in(250L, 250L);
		String info = this.pos.getX() + " " + this.pos.getY() + " " + this.pos.getZ();
		graphics.text(this.font, info, x1 - 12 - this.font.width(info), this.y0 + 12, Anim.alpha(Theme.TEXT_DIM, infoIn), false);
		graphics.fill(this.x0 + 12, this.y0 + 23, this.x0 + 12 + Math.round(16 * Anim.easeOut(infoIn)), this.y0 + 24, accent);

		// Name field.
		float nameIn = Anim.easeOut(this.in(200L, 300L));
		int nx = this.controlsX();
		int ny = this.y0 + 34;
		graphics.text(this.font, Component.translatable("screen.blockwatch.camera.name").getString().toUpperCase(Locale.ROOT), nx, ny, Anim.alpha(Theme.TEXT_DIM, nameIn), false);
		boolean focused = this.nameBox != null && this.nameBox.isFocused();
		graphics.fill(nx, ny + 11, nx + CONTROLS_W, ny + 27, Anim.alpha(0xFF0D151B, nameIn));
		graphics.fill(nx, ny + 26, nx + Math.round(CONTROLS_W * nameIn), ny + 27, Anim.alpha(focused ? accent : Theme.IDLE_EDGE, nameIn));
		if (this.nameBox != null) {
			this.nameBox.visible = Anim.visible(nameIn);
		}

		// Turn, tilt and zoom sliders.
		int hovered = this.dragging >= 0 ? this.dragging : this.rowAt(mouseX, mouseY);
		for (int row = 0; row < 3; row++) {
			float p = Anim.easeOut(this.in(260L + row * 80L, 300L));
			if (!Anim.visible(p)) {
				continue;
			}
			int top = this.rowTop(row);
			int slide = Math.round((1.0F - p) * 10.0F);
			String label = Component.translatable("screen.blockwatch.camera.row." + ROW_KEYS[row]).getString();
			graphics.text(this.font, label, nx + slide, top, Anim.alpha(hovered == row ? Theme.TEXT : Theme.TEXT_DIM, p), false);
			String value = this.readout(row);
			graphics.text(this.font, value, nx + CONTROLS_W - this.font.width(value), top, Anim.alpha(hovered == row ? accent : 0xFF9AAAB6, p), false);
			int ty = this.trackY(row);
			float t = (float) ((this.value(row) - this.min(row)) / (this.max(row) - this.min(row)));
			int fillX = nx + Math.round(CONTROLS_W * t);
			graphics.fill(nx, ty, nx + CONTROLS_W, ty + TRACK_H, Anim.alpha(0xFF0D151B, p));
			graphics.fill(nx, ty + TRACK_H - 1, nx + CONTROLS_W, ty + TRACK_H, Anim.alpha(Theme.PANEL_EDGE, p));
			graphics.fill(nx, ty, fillX, ty + TRACK_H, Anim.alpha(Theme.mix(Theme.deep(), accent, hovered == row ? 0.8F : 0.55F), p));
			// Turn and tilt: a mark at 0.
			if (row != 2) {
				int zero = nx + CONTROLS_W / 2;
				graphics.fill(zero, ty - 1, zero + 1, ty + TRACK_H + 1, Anim.alpha(Theme.IDLE_EDGE, p));
			}
			graphics.fill(fillX - 1, ty - 2, fillX + 2, ty + TRACK_H + 2, Anim.alpha(hovered == row ? Theme.TEXT : accent, p));
		}

		this.drawPreview(graphics);
		this.drawHelp(graphics, mouseX, mouseY, hovered);
		this.drawButtons(graphics, mouseX, mouseY);
	}

	/** The live picture, opening from a line like the screens do, with its heading under it. */
	private void drawPreview(GuiGraphicsExtractor graphics) {
		int px = this.x0 + W - 12 - PREVIEW_W;
		int py = this.y0 + 34;
		float open = Anim.easeOut(this.in(250L, 350L));
		int accent = Theme.accent();
		if (open < 1.0F) {
			int half = Math.round(PREVIEW_H / 2.0F * open);
			int mid = py + PREVIEW_H / 2;
			graphics.fill(px - 1, mid - half - 1, px + PREVIEW_W + 1, mid + half + 1, Anim.alpha(Theme.mix(accent, 0xFFFFFFFF, 0.5F), Math.min(1.0F, open * 3.0F)));
			return;
		}
		graphics.fill(px - 1, py - 1, px + PREVIEW_W + 1, py + PREVIEW_H + 1, Theme.IDLE_EDGE);
		graphics.fill(px, py, px + PREVIEW_W, py + PREVIEW_H, 0xFF000000);
		// Keep this camera's feed live while aiming, as if a screen right next to the player showed it.
		FeedManager.get().request(this.pos, 0.0);
		Identifier picture = FeedManager.get().pictureFor(this.pos);
		if (FeedManager.get().pausedForShaders()) {
			graphics.centeredText(this.font, Component.translatable("screen.blockwatch.shaders_paused").getString(), px + PREVIEW_W / 2, py + PREVIEW_H / 2 - 4, 0xFFAAAAAA);
		} else if (picture != null) {
			boolean flip = BlockwatchConfig.get().flipFeedVertically;
			graphics.blit(picture, px, py, px + PREVIEW_W, py + PREVIEW_H, 0.0F, 1.0F, flip ? 0.0F : 1.0F, flip ? 1.0F : 0.0F);
		} else {
			graphics.centeredText(this.font, Component.translatable("screen.blockwatch.standby").getString(), px + PREVIEW_W / 2, py + PREVIEW_H / 2 - 4, 0xFFAAAAAA);
		}
		// Corner ticks in the accent, like the camera view's brackets.
		int arm = 6;
		int c = Anim.alpha(accent, 0.85F);
		graphics.fill(px + 3, py + 3, px + 3 + arm, py + 4, c);
		graphics.fill(px + 3, py + 3, px + 4, py + 3 + arm, c);
		graphics.fill(px + PREVIEW_W - 3 - arm, py + PREVIEW_H - 4, px + PREVIEW_W - 3, py + PREVIEW_H - 3, c);
		graphics.fill(px + PREVIEW_W - 4, py + PREVIEW_H - 3 - arm, px + PREVIEW_W - 3, py + PREVIEW_H - 3, c);
		String live = Component.translatable("screen.blockwatch.camera.preview").getString();
		graphics.text(this.font, live, px, py + PREVIEW_H + 4, Theme.TEXT_DIM, false);
		String heading = CameraBlockEntity.compass(this.yaw);
		graphics.text(this.font, heading, px + PREVIEW_W - this.font.width(heading), py + PREVIEW_H + 4, 0xFF9AAAB6, false);
	}

	/** What the hovered row does, under the preview (in place of tooltips). */
	private void drawHelp(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int row) {
		String key;
		if (row >= 0) {
			key = "screen.blockwatch.camera." + ROW_KEYS[row] + ".help";
		} else if (this.nameBox != null && mouseX >= this.controlsX() && mouseX < this.controlsX() + CONTROLS_W && mouseY >= this.y0 + 34 && mouseY < this.y0 + 62) {
			key = "screen.blockwatch.camera.name.help";
		} else {
			Button button = this.buttonAt(mouseX, mouseY);
			key = button == Button.FEED ? "screen.blockwatch.camera.button.feed.help" : "screen.blockwatch.camera.help";
		}
		float p = this.in(500L, 300L);
		int px = this.x0 + W - 12 - PREVIEW_W;
		int py = this.y0 + 34 + PREVIEW_H + 18;
		List<FormattedCharSequence> lines = this.font.split(Component.translatable(key), PREVIEW_W);
		for (int l = 0; l < lines.size() && l < 4; l++) {
			graphics.text(this.font, lines.get(l), px, py + l * 9, Anim.alpha(0xFF8FA2AE, p), false);
		}
	}

	private void drawButtons(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		Button hovered = this.buttonAt(mouseX, mouseY);
		int accent = Theme.accent();
		Button[] buttons = Button.values();
		for (int i = 0; i < buttons.length; i++) {
			Button button = buttons[i];
			float p = Anim.easeOut(this.in(500L + i * 60L, 250L));
			if (!Anim.visible(p)) {
				continue;
			}
			int[] span = this.buttonSpan(button);
			int y = span[2] + Math.round((1.0F - p) * 4.0F);
			boolean hover = hovered == button;
			boolean primary = button == Button.SAVE;
			int fill = primary ? Theme.mix(Theme.deep(), accent, hover ? 0.45F : 0.25F) : hover ? 0xFF1C2830 : 0xFF0D151B;
			graphics.fill(span[0], y, span[1], y + BUTTON_H, Anim.alpha(fill, p));
			graphics.fill(span[0], y + BUTTON_H - 1, span[1], y + BUTTON_H, Anim.alpha(primary || hover ? accent : Theme.IDLE_EDGE, p));
			String label = this.label(button);
			graphics.text(this.font, label, span[0] + (span[1] - span[0] - this.font.width(label)) / 2, y + 4, Anim.alpha(primary || hover ? Theme.TEXT : 0xFF9AAAB6, p), false);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
