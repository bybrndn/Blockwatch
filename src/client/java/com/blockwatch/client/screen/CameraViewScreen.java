package com.blockwatch.client.screen;

import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.client.anim.Anim;
import com.blockwatch.client.config.BlockwatchConfig;
import com.blockwatch.client.feed.FeedManager;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;
import com.mojang.blaze3d.platform.InputConstants;

/**
 * Look through a camera: its live picture fills the screen, with a security-camera overlay. Esc to leave.
 *
 * Opening it plays a boot sequence (switch-on line, corner brackets, REC dot, the name typing out,
 * coordinates, day and time, then the exit hint). C toggles the coordinates, here and on every screen.
 */
public class CameraViewScreen extends Screen {
	/** Wider windows render the view smaller and scale it up, to keep the cost reasonable. */
	private static final int MAX_VIEW_WIDTH = 1280;
	/** Readouts sit this far in from the view's edges (the console lines up to the same grid). */
	protected static final int INSET = 12;
	protected BlockPos camera;
	/** Where the main picture goes; the whole window unless a subclass lays it out differently. */
	protected int viewX;
	protected int viewY;
	protected int viewW;
	protected int viewH;
	/** The part of the picture the view shows (it's cropped to the view's shape): first u, last u, rows cut top and bottom. */
	protected float cropU0;
	protected float cropU1 = 1.0F;
	protected float cropV;
	/** The entity a console has locked on to, highlighted in yellow; -1 for none. */
	protected int lockedEntityId = -1;
	/** When the current camera came up; switching cameras on a console restarts the boot sequence. */
	protected long bootStart = Util.getMillis();

	public CameraViewScreen(BlockPos camera) {
		this(camera, Component.translatable("screen.blockwatch.view.title"));
	}

	protected CameraViewScreen(BlockPos camera, Component title) {
		super(title);
		this.camera = camera.immutable();
	}

	protected @Nullable CameraBlockEntity cameraEntity() {
		return this.minecraft != null && this.minecraft.level != null && this.minecraft.level.getBlockEntity(this.camera) instanceof CameraBlockEntity c ? c : null;
	}

	@Override
	public void tick() {
		if (this.cameraEntity() == null) {
			this.onClose();
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == InputConstants.KEY_C) {
			BlockwatchConfig config = BlockwatchConfig.get();
			config.showCoordinates = !config.showCoordinates;
			BlockwatchConfig.save();
			if (this.minecraft.player != null) {
				this.minecraft.player.sendOverlayMessage(Component.translatable(config.showCoordinates ? "message.blockwatch.coords_on" : "message.blockwatch.coords_off"));
			}
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		// No menu blur or dimming: the camera picture is the background.
	}

	/** Milliseconds into the boot sequence; very large once it's done or when animations are off. */
	protected long bootMillis() {
		return Anim.enabled() ? Util.getMillis() - this.bootStart : 100_000L;
	}

	protected float boot(long start, long end) {
		return Anim.phase(this.bootMillis(), start, end);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		graphics.fill(0, 0, this.width, this.height, 0xFF000000);
		this.layoutView();
		this.drawPicture(graphics);
		this.drawScanlines(graphics);
		this.drawSignalAcquire(graphics);
		this.drawSwitchOn(graphics);
		this.drawOverlay(graphics);
		super.extractRenderState(graphics, mouseX, mouseY, a);
	}

	/** Sets viewX/Y/W/H for this frame. */
	protected void layoutView() {
		this.viewX = 0;
		this.viewY = 0;
		this.viewW = this.width;
		this.viewH = this.height;
	}

	/** A jammed feed: churning blocks of static with red surges through it, and a SIGNAL JAMMED label. */
	public static void drawJammed(GuiGraphicsExtractor graphics, net.minecraft.client.gui.Font font, int x0, int y0, int x1, int y1, float alpha) {
		graphics.fill(x0, y0, x1, y1, Anim.alpha(0xFF101010, alpha));
		long millis = net.minecraft.util.Util.getMillis();
		java.util.Random random = new java.util.Random(millis / 60L);
		int w = x1 - x0;
		int h = y1 - y0;
		int count = Math.max(40, w * h / 60);
		for (int i = 0; i < count; i++) {
			int bw = 1 + random.nextInt(Math.max(2, w / 24));
			int bh = 1 + random.nextInt(2);
			int x = x0 + random.nextInt(Math.max(1, w - bw));
			int y = y0 + random.nextInt(Math.max(1, h - bh));
			int grey = 60 + random.nextInt(170);
			graphics.fill(x, y, x + bw, y + bh, Anim.alpha(0xFF000000 | grey << 16 | grey << 8 | grey, alpha * 0.85F));
		}
		float surge = 0.5F + 0.5F * net.minecraft.util.Mth.sin(millis / 90.0F) * net.minecraft.util.Mth.sin(millis / 37.0F);
		graphics.fill(x0, y0, x1, y1, Anim.alpha(0xFFB01818, alpha * (0.08F + 0.22F * surge)));
		// A tearing band rolling down.
		int band = y0 + (int) ((millis / 6L) % Math.max(1, h));
		graphics.fill(x0, band, x1, Math.min(y1, band + Math.max(2, h / 14)), Anim.alpha(0x40FFFFFF, alpha));
		if (h > 20 && w > 60) {
			String text = Component.translatable("screen.blockwatch.jammed").getString();
			int tw = font.width(text);
			int cx = (x0 + x1) / 2;
			int cy = (y0 + y1) / 2 - 4;
			graphics.fill(cx - tw / 2 - 4, cy - 3, cx + tw / 2 + 4, cy + 11, Anim.alpha(0xD0000000, alpha));
			boolean blink = (millis / 400L) % 2L == 0L;
			graphics.centeredText(font, text, cx, cy, Anim.alpha(blink ? 0xFFFF4040 : 0xFFB02828, alpha));
		}
	}

	protected void drawPicture(GuiGraphicsExtractor graphics) {
		CameraBlockEntity jammedCamera = this.cameraEntity();
		if (jammedCamera != null && jammedCamera.isJammed()) {
			drawJammed(graphics, this.font, this.viewX, this.viewY, this.viewX + this.viewW, this.viewY + this.viewH, 1.0F);
			return;
		}
		Window window = this.minecraft.getWindow();
		int pixelWidth = Math.max(16, window.getWidth());
		int pixelHeight = Math.max(16, window.getHeight());
		if (pixelWidth > MAX_VIEW_WIDTH) {
			pixelHeight = Math.max(16, Math.round(pixelHeight * (MAX_VIEW_WIDTH / (float) pixelWidth)));
			pixelWidth = MAX_VIEW_WIDTH;
		}
		Identifier picture = FeedManager.get().requestView(this.camera, pixelWidth, pixelHeight);
		int cx = this.viewX + this.viewW / 2;
		int cy = this.viewY + this.viewH / 2 - 4;
		if (FeedManager.get().pausedForShaders()) {
			graphics.centeredText(this.font, Component.translatable("message.blockwatch.shaders_paused").getString(), cx, cy, 0xFFAAAAAA);
		} else if (picture != null) {
			// The picture is rendered at the window's shape; crop it to the view's shape instead of stretching.
			float windowAspect = this.width / (float) Math.max(1, this.height);
			float viewAspect = this.viewW / (float) Math.max(1, this.viewH);
			float u0 = 0.0F, u1 = 1.0F, cropV = 0.0F;
			if (viewAspect < windowAspect) {
				float keep = viewAspect / windowAspect;
				u0 = (1.0F - keep) / 2.0F;
				u1 = 1.0F - u0;
			} else {
				cropV = (1.0F - windowAspect / viewAspect) / 2.0F;
			}
			this.cropU0 = u0;
			this.cropU1 = u1;
			this.cropV = cropV;
			// Render targets store rows bottom-up: the top of the view samples v = 1.
			boolean flip = BlockwatchConfig.get().flipFeedVertically;
			float top = flip ? cropV : 1.0F - cropV;
			float bottom = flip ? 1.0F - cropV : cropV;
			graphics.blit(picture, this.viewX, this.viewY, this.viewX + this.viewW, this.viewY + this.viewH, u0, u1, top, bottom);
		} else {
			graphics.centeredText(this.font, Component.translatable("screen.blockwatch.view.connecting").getString(), cx, cy, 0xFFAAAAAA);
		}
	}

	/** Faint scanlines over the picture with a soft bright band rolling down it, like an old monitor. */
	protected void drawScanlines(GuiGraphicsExtractor graphics) {
		if (!BlockwatchConfig.get().scanlines) {
			return;
		}
		int x0 = this.viewX;
		int x1 = this.viewX + this.viewW;
		int y1 = this.viewY + this.viewH;
		for (int y = this.viewY + 1; y < y1; y += 3) {
			graphics.fill(x0, y, x1, y + 1, 0x18000000);
		}
		if (Anim.enabled()) {
			int band = Math.max(12, this.viewH / 8);
			int y = this.viewY + (int) (Util.getMillis() / 25L % (this.viewH + band)) - band;
			for (int i = 0; i < band; i += 2) {
				float t = 1.0F - Math.abs(i - band / 2.0F) / (band / 2.0F);
				int top = Math.max(this.viewY, y + i);
				int bottom = Math.min(y1, y + i + 2);
				if (bottom > top) {
					graphics.fill(x0, top, x1, bottom, Anim.alpha(0x0CFFFFFF, t));
				}
			}
		}
	}

	/**
	 * While the picture comes up: blocks of static that thin out, then one bright line sweeping down the picture
	 * with a fading trail, as if the signal is being locked on to.
	 */
	protected void drawSignalAcquire(GuiGraphicsExtractor graphics) {
		long t = this.bootMillis();
		if (t < 160L || t > 900L) {
			return;
		}
		float noise = 1.0F - Anim.phase(t, 200.0F, 620.0F);
		if (noise > 0.0F) {
			java.util.Random random = new java.util.Random(t / 40L * 31L + this.camera.asLong());
			int count = Math.round(70 * noise);
			for (int i = 0; i < count; i++) {
				int w = 2 + random.nextInt(Math.max(1, this.viewW / 10));
				int h = 1 + random.nextInt(3);
				int x = this.viewX + random.nextInt(Math.max(1, this.viewW - w));
				int y = this.viewY + random.nextInt(Math.max(1, this.viewH - h));
				int grey = 0x60 + random.nextInt(0x9F);
				graphics.fill(x, y, x + w, y + h, Anim.alpha(0xFF000000 | grey << 16 | grey << 8 | grey, noise * 0.55F));
			}
		}
		float sweep = Anim.phase(t, 380.0F, 900.0F);
		if (sweep > 0.0F && sweep < 1.0F) {
			int x0 = this.viewX;
			int x1 = this.viewX + this.viewW;
			int y = this.viewY + Math.round(this.viewH * Anim.easeInOut(sweep));
			int accent = com.blockwatch.client.ui.Theme.accent();
			int trail = Math.max(8, this.viewH / 6);
			for (int i = 0; i < trail; i += 2) {
				int top = Math.max(this.viewY, y - i - 2);
				graphics.fill(x0, top, x1, y - i, Anim.alpha(accent, 0.18F * (1.0F - i / (float) trail)));
			}
			graphics.fill(x0, Math.max(this.viewY, y - 1), x1, y + 1, Anim.alpha(0xFFFFFFFF, 0.7F));
		}
	}

	/** The switch-on line: a bright line grows across the middle, then opens up to reveal the picture. */
	protected void drawSwitchOn(GuiGraphicsExtractor graphics) {
		float across = Anim.easeOut(this.boot(0L, 160L));
		float open = Anim.easeInOut(this.boot(160L, 380L));
		if (open >= 1.0F) {
			return;
		}
		int mid = this.viewY + this.viewH / 2;
		int halfOpen = Math.round(this.viewH / 2.0F * open);
		int right = this.viewX + this.viewW;
		// Black shutters above and below the opening.
		graphics.fill(this.viewX, this.viewY, right, mid - halfOpen, 0xFF000000);
		graphics.fill(this.viewX, mid + halfOpen, right, this.viewY + this.viewH, 0xFF000000);
		int midX = this.viewX + this.viewW / 2;
		int halfLine = Math.round(this.viewW / 2.0F * across);
		int lineHalfHeight = Math.max(1, halfOpen);
		graphics.fill(midX - halfLine, mid - lineHalfHeight, midX + halfLine, mid + lineHalfHeight, Anim.alpha(0xFFE8FBFF, 1.0F - open));
	}

	protected void drawOverlay(GuiGraphicsExtractor graphics) {
		CameraBlockEntity source = this.cameraEntity();
		long now = Util.getMillis();

		// 0.20: thermal is drawn inside the feed itself (feed/Thermal); the old overlay is no longer used.
		this.drawTracking(graphics, source);

		// Corner brackets pop in and stay.
		float pop = this.boot(250L, 480L);
		if (pop > 0.0F) {
			this.drawBrackets(graphics, 1.15F - 0.15F * Anim.easeOutBack(pop), Anim.alpha(com.blockwatch.client.ui.Theme.accent(), Math.min(1.0F, pop * 2.0F) * 0.85F));
		}

		// REC dot, top right.
		if (this.bootMillis() >= 450L) {
			boolean blink = (now / 600L) % 2L == 0L;
			String rec = "REC";
			int recWidth = this.font.width(rec);
			if (blink) {
				graphics.fill(this.viewRight() - recWidth - INSET - 12, this.viewY + INSET + 1, this.viewRight() - recWidth - INSET - 6, this.viewY + INSET + 7, 0xFFE02020);
			}
			graphics.text(this.font, rec, this.viewRight() - recWidth - INSET, this.viewY + INSET, 0xFFFFFFFF, true);
		}

		// Day and in-game time under it.
		float dayIn = this.boot(850L, 1000L);
		boolean minimal = BlockwatchConfig.get().minimalHud;
		if (Anim.visible(dayIn) && this.minecraft.level != null && !minimal) {
			long time = this.minecraft.level.getOverworldClockTime();
			long day = time / 24000L + 1L;
			long ticksOfDay = Math.floorMod(time + 6000L, 24000L);
			int hours = (int) (ticksOfDay / 1000L);
			int minutes = (int) (ticksOfDay % 1000L * 60L / 1000L);
			String clock = Component.translatable("screen.blockwatch.view.day", day, String.format("%02d:%02d", hours, minutes)).getString();
			int slide = Math.round((1.0F - Anim.easeOut(dayIn)) * 12.0F);
			graphics.text(this.font, clock, this.viewRight() - this.font.width(clock) - INSET + slide, this.viewY + INSET + 12, Anim.alpha(com.blockwatch.client.ui.Theme.soft(), dayIn), true);
		}

		if (source != null) {
			// Name types out, top left.
			String name = source.hasCustomName() ? source.getDisplayName() : Component.translatable("screen.blockwatch.unnamed_camera").getString();
			float typing = this.boot(500L, 800L);
			String shown = name.substring(0, Math.round(name.length() * typing));
			if (!shown.isEmpty()) {
				boolean cursor = typing < 1.0F && (now / 120L) % 2L == 0L;
				graphics.text(this.font, shown + (cursor ? "_" : ""), this.viewX + INSET, this.viewY + INSET, 0xFFFFFFFF, true);
			}
			// Then coordinates (if shown) and heading.
			float coordsIn = this.boot(750L, 900L);
			if (Anim.visible(coordsIn) && !minimal) {
				BlockPos p = source.getBlockPos();
				String heading = CameraBlockEntity.compass(source.getYaw());
				String info = BlockwatchConfig.get().showCoordinates ? p.getX() + " " + p.getY() + " " + p.getZ() + "  " + heading : heading;
				int slide = Math.round((1.0F - Anim.easeOut(coordsIn)) * -12.0F);
				graphics.text(this.font, info, this.viewX + INSET + slide, this.viewY + INSET + 12, Anim.alpha(com.blockwatch.client.ui.Theme.soft(), coordsIn), true);
			}
		}

		// Motion alarm: flashing banner at the top and a red frame.
		if (source != null && source.seesMotion() && this.motionAlerts(source) && this.bootMillis() >= 450L) {
			float pulse = 0.5F + 0.5F * net.minecraft.util.Mth.sin(now / 1000.0F * net.minecraft.util.Mth.TWO_PI * 1.5F);
			int red = Anim.alpha(0xFFFF3030, 0.35F + 0.55F * pulse);
			int x0 = this.viewX;
			int y0 = this.viewY;
			int x1 = this.viewRight();
			int y1 = this.viewY + this.viewH;
			graphics.fill(x0, y0, x1, y0 + 2, red);
			graphics.fill(x0, y1 - 2, x1, y1, red);
			graphics.fill(x0, y0, x0 + 2, y1, red);
			graphics.fill(x1 - 2, y0, x1, y1, red);
			String alarm = Component.translatable("screen.blockwatch.motion_detected").getString();
			int w = this.font.width(alarm);
			int cx = this.viewX + this.viewW / 2;
			graphics.fill(cx - w / 2 - 6, y0 + 10, cx + w / 2 + 6, y0 + 24, Anim.alpha(0xC0300000, 0.6F + 0.4F * pulse));
			graphics.text(this.font, alarm, cx - w / 2, y0 + 13, Anim.alpha(0xFFFFD0D0, 0.7F + 0.3F * pulse), false);
		}

		// Exit hint last.
		float hintIn = this.boot(950L, 1100L);
		String exit = this.hint();
		if (Anim.visible(hintIn) && exit != null) {
			graphics.text(this.font, exit, (this.width - this.font.width(exit)) / 2, this.height - 18, Anim.alpha(0xC0FFFFFF, hintIn), true);
		}
	}

	/** Whether this camera's motion warnings show here. The console can mute them per camera. */
	protected boolean motionAlerts(CameraBlockEntity camera) {
		return !camera.alertsMuted();
	}

	protected int viewRight() {
		return this.viewX + this.viewW;
	}

	/**
	 * Thermal Module: the picture goes cold blue, and every warm body in range glows through whatever is in the way,
	 * red at the edges to white-yellow at the core, shimmering slightly.
	 */
	protected void drawThermal(GuiGraphicsExtractor graphics, @Nullable CameraBlockEntity source) {
		float shown = this.boot(380L, 700L);
		if (source == null || !Anim.visible(shown) || FeedManager.get().pausedForShaders()
			|| !source.hasModule(com.blockwatch.block.entity.ConsoleModule.THERMAL)) {
			return;
		}
		int y1v = this.viewY + this.viewH;
		graphics.fill(this.viewX, this.viewY, this.viewRight(), y1v, Anim.alpha(0x8A06183A, shown));
		float aspect = this.width / (float) Math.max(1, this.height);
		graphics.enableScissor(this.viewX, this.viewY, this.viewRight(), y1v);
		float shimmer = 0.9F + 0.1F * net.minecraft.util.Mth.sin(Util.getMillis() / 90.0F);
		for (com.blockwatch.client.feed.Tracking.Box box : com.blockwatch.client.feed.Tracking.heat(source, aspect)) {
			float x0 = this.viewX + (box.left() - this.cropU0) / (this.cropU1 - this.cropU0) * this.viewW;
			float x1 = this.viewX + (box.right() - this.cropU0) / (this.cropU1 - this.cropU0) * this.viewW;
			float y0 = this.viewY + (box.top() - this.cropV) / (1.0F - 2.0F * this.cropV) * this.viewH;
			float y1 = this.viewY + (box.bottom() - this.cropV) / (1.0F - 2.0F * this.cropV) * this.viewH;
			float cx = (x0 + x1) / 2.0F;
			float cy = (y0 + y1) / 2.0F;
			float hw = Math.max(2.0F, (x1 - x0) / 2.0F);
			float hh = Math.max(2.0F, (y1 - y0) / 2.0F);
			// Rings from the cool edge in to the hot core.
			float[][] rings = {{1.15F, 1.05F, 0.45F}, {0.85F, 0.85F, 0.6F}, {0.6F, 0.65F, 0.75F}, {0.32F, 0.4F, 0.9F}};
			int[] colors = {0xFF8A1030, 0xFFFF3A1A, 0xFFFFA020, 0xFFFFF0A0};
			for (int r = 0; r < rings.length; r++) {
				int w = Math.round(hw * rings[r][0]);
				int h = Math.round(hh * rings[r][1]);
				graphics.fill(Math.round(cx) - w, Math.round(cy) - h, Math.round(cx) + w, Math.round(cy) + h,
					Anim.alpha(colors[r], rings[r][2] * shown * shimmer));
			}
		}
		graphics.disableScissor();
	}

	/** Tracking boxes with a label (what it is and how far away), fading in with the boot sequence. */
	protected void drawTracking(GuiGraphicsExtractor graphics, @Nullable CameraBlockEntity source) {
		float shown = this.boot(400L, 600L);
		if (source == null || !Anim.visible(shown) || FeedManager.get().pausedForShaders()) {
			return;
		}
		float aspect = this.width / (float) Math.max(1, this.height);
		java.util.List<com.blockwatch.client.feed.Tracking.Box> boxes = com.blockwatch.client.feed.Tracking.boxes(source, aspect);
		if (boxes.isEmpty()) {
			return;
		}
		graphics.enableScissor(this.viewX, this.viewY, this.viewRight(), this.viewY + this.viewH);
		for (com.blockwatch.client.feed.Tracking.Box box : boxes) {
			float x0 = this.viewX + (box.left() - this.cropU0) / (this.cropU1 - this.cropU0) * this.viewW;
			float x1 = this.viewX + (box.right() - this.cropU0) / (this.cropU1 - this.cropU0) * this.viewW;
			float y0 = this.viewY + (box.top() - this.cropV) / (1.0F - 2.0F * this.cropV) * this.viewH;
			float y1 = this.viewY + (box.bottom() - this.cropV) / (1.0F - 2.0F * this.cropV) * this.viewH;
			float grow = 1.0F + 0.6F * (1.0F - Anim.easeOut(box.lockOn()));
			float cx = (x0 + x1) / 2.0F;
			float cy = (y0 + y1) / 2.0F;
			int hw = Math.max(4, Math.round((x1 - x0) / 2.0F * grow));
			int hh = Math.max(4, Math.round((y1 - y0) / 2.0F * grow));
			int left = Math.round(cx) - hw;
			int top = Math.round(cy) - hh;
			int right = Math.round(cx) + hw;
			int bottom = Math.round(cy) + hh;
			boolean locked = box.entity().getId() == this.lockedEntityId;
			float alpha = shown * (0.4F + 0.6F * box.lockOn());
			int base = box.alarm() ? 0xFFFF4040 : locked ? 0xFFFFD040 : com.blockwatch.client.ui.Theme.accent();
			int color = Anim.alpha(base, alpha);
			int lineColor = Anim.alpha(base, alpha * 0.55F);
			int size = Math.min(hw, hh);
			// Corner weight follows the box's size; a locked target pulses heavier.
			int weight = size >= 28 ? 2 : 1;
			if (locked && (Util.getMillis() / 250L) % 2L == 0L) {
				weight++;
			}
			int arm = Math.max(3, size / 2);
			// Thin full rectangle.
			graphics.fill(left, top, right, top + 1, lineColor);
			graphics.fill(left, bottom - 1, right, bottom, lineColor);
			graphics.fill(left, top + 1, left + 1, bottom - 1, lineColor);
			graphics.fill(right - 1, top + 1, right, bottom - 1, lineColor);
			// Heavier corners.
			graphics.fill(left, top, left + arm, top + weight, color);
			graphics.fill(left, top, left + weight, top + arm, color);
			graphics.fill(right - arm, top, right, top + weight, color);
			graphics.fill(right - weight, top, right, top + arm, color);
			graphics.fill(left, bottom - weight, left + arm, bottom, color);
			graphics.fill(left, bottom - arm, left + weight, bottom, color);
			graphics.fill(right - arm, bottom - weight, right, bottom, color);
			graphics.fill(right - weight, bottom - arm, right, bottom, color);
			// Label above the box: what it is and how far.
			String label = com.blockwatch.client.feed.Tracking.label(box);
			int labelWidth = this.font.width(label);
			int ly = Math.max(this.viewY + 2, top - 12);
			graphics.fill(left, ly - 1, left + labelWidth + 6, ly + 10, Anim.alpha(box.alarm() ? 0xA0400000 : 0xA0001820, alpha));
			graphics.fill(left, ly - 1, left + 1, ly + 10, color);
			graphics.text(this.font, label, left + 4, ly + 1, Anim.alpha(box.alarm() ? 0xFFFFD0D0 : 0xFFD8F6FF, alpha), false);
		}
		graphics.disableScissor();
	}

	protected @Nullable String hint() {
		return Component.translatable("screen.blockwatch.view.exit").getString();
	}

	/** Four L-shaped corner marks. grow 1 puts them 8 pixels in from the corners; more pushes them outwards. */
	protected void drawBrackets(GuiGraphicsExtractor graphics, float grow, int color) {
		int arm = Math.max(10, Math.min(this.viewW, this.viewH) / 12);
		int thick = 2;
		float cx = this.viewX + this.viewW / 2.0F;
		float cy = this.viewY + this.viewH / 2.0F;
		int halfW = Math.round((this.viewW / 2.0F - 6.0F) * grow);
		int halfH = Math.round((this.viewH / 2.0F - 6.0F) * grow);
		for (int sx = -1; sx <= 1; sx += 2) {
			for (int sy = -1; sy <= 1; sy += 2) {
				int x = Math.round(cx + sx * halfW);
				int y = Math.round(cy + sy * halfH);
				int hx0 = sx < 0 ? x : x - arm;
				int hy0 = sy < 0 ? y : y - thick;
				graphics.fill(hx0, hy0, hx0 + arm, hy0 + thick, color);
				int vx0 = sx < 0 ? x : x - thick;
				int vy0 = sy < 0 ? y : y - arm;
				graphics.fill(vx0, vy0, vx0 + thick, vy0 + arm, color);
			}
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
