package com.blockwatch.client.screen;

import com.blockwatch.block.entity.SignalJammerBlockEntity;
import com.blockwatch.client.anim.Anim;
import com.blockwatch.network.JammerPayloads;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * The Signal Jammer's terminal: green-on-black, lines that type themselves out. SCAN sweeps for cameras in range
 * and lists them; pick some (or none for all) and JAM to turn their feeds to static. Then it has to cool down.
 */
public class JammerScreen extends Screen {
	/** Laid out on this canvas, then drawn at {@link #scale()} (three-quarter size): a bigger window with smaller text. */
	private static final int W = 480;
	private static final int H = 344;
	private static final int ROW = 12;
	private static final int ROWS = 17;
	private static final float SCALE = 0.75F;
	private static final long SCAN_MILLIS = 2800L;
	private static final long SEND_MILLIS = 900L;

	private static final int BG = 0xF2040904;
	private static final int EDGE = 0xFF1C6B34;
	private static final int GREEN = 0xFF3DFF7E;
	private static final int DIM = 0xFF1E8A44;
	private static final int FAINT = 0xFF0F3A1E;
	private static final int RED = 0xFFFF4A4A;
	private static final int AMBER = 0xFFFFB347;
	private static final int CYAN = 0xFF5AD8FF;

	private enum Phase {
		IDLE, SCANNING, RESULTS, SENDING
	}

	private final BlockPos pos;
	private final long opened = Util.getMillis();
	private Phase phase = Phase.IDLE;
	private long phaseStart = Util.getMillis();
	private JammerPayloads.@Nullable Result pending;
	private JammerPayloads.@Nullable Result result;
	private final Set<BlockPos> selected = new HashSet<>();
	private int scroll;
	/** The log at the bottom: newest last. */
	private final List<Line> log = new ArrayList<>();

	private record Line(String text, int color, long at) {
	}

	private int x0;
	private int y0;

	public JammerScreen(BlockPos pos) {
		super(Component.translatable("screen.blockwatch.jammer.title"));
		this.pos = pos;
		this.say("> link established :: radio armed", DIM);
		this.say("> range " + SignalJammerBlockEntity.RANGE + "m  //  [S] scan", DIM);
	}

	private void say(String text, int color) {
		this.log.add(new Line(text, color, Util.getMillis()));
		while (this.log.size() > 5) {
			this.log.remove(0);
		}
	}

	private void setPhase(Phase phase) {
		this.phase = phase;
		this.phaseStart = Util.getMillis();
	}

	private long inPhase() {
		return Util.getMillis() - this.phaseStart;
	}

	// ---- Talking to the server ----

	private void scan() {
		if (this.phase == Phase.SCANNING || this.phase == Phase.SENDING) {
			return;
		}
		this.pending = null;
		this.selected.clear();
		this.scroll = 0;
		this.setPhase(Phase.SCANNING);
		this.say("> sweeping 2.4/5.8GHz ...", GREEN);
		ClientPlayNetworking.send(new JammerPayloads.Scan(this.pos));
	}

	private void jam(boolean all) {
		if (this.phase != Phase.RESULTS || this.result == null) {
			return;
		}
		if (this.coolingSeconds() > 0) {
			this.say("> ERR: emitter cooling (" + this.coolingSeconds() + "s)", RED);
			return;
		}
		if (!all && this.selected.isEmpty()) {
			this.say("> ERR: no targets selected  //  [A] jam all", RED);
			return;
		}
		this.pending = null;
		this.setPhase(Phase.SENDING);
		this.say("> injecting noise ...", AMBER);
		ClientPlayNetworking.send(new JammerPayloads.Jam(this.pos, all ? List.of() : new ArrayList<>(this.selected)));
	}

	/** The server's answer to a scan or a jam. */
	public void onResult(JammerPayloads.Result result) {
		if (!result.jammer().equals(this.pos)) {
			return;
		}
		this.pending = result;
		if (result.jammed() >= 0 || result.jammed() == -2) {
			int jammed = result.jammed();
			if (jammed == -2) {
				this.say("> ERR: emitter cooling", RED);
			} else if (jammed == 0) {
				this.say("> no target took the signal", RED);
			} else {
				this.say("> " + jammed + " feed" + (jammed == 1 ? "" : "s") + " jammed for " + SignalJammerBlockEntity.JAM_TICKS / 20 + "s", GREEN);
			}
			this.selected.clear();
		}
	}

	public BlockPos pos() {
		return this.pos;
	}

	private int coolingSeconds() {
		if (this.minecraft == null || this.minecraft.level == null) {
			return 0;
		}
		long until = this.result != null ? this.result.cooldownUntil() : 0L;
		if (this.minecraft.level.getBlockEntity(this.pos) instanceof SignalJammerBlockEntity jammer) {
			until = Math.max(until, jammer.cooldownUntil());
		}
		long left = until - this.minecraft.level.getGameTime();
		return left > 0 ? (int) ((left + 19) / 20) : 0;
	}

	@Override
	public void tick() {
		super.tick();
		if (this.minecraft != null && this.minecraft.player != null
			&& this.minecraft.player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(this.pos)) > 64.0) {
			this.onClose();
			return;
		}
		// Results show once the sweep (or the send) has played out and the answer is in.
		if (this.pending != null) {
			boolean ready = this.phase == Phase.SCANNING ? this.inPhase() >= SCAN_MILLIS : this.phase != Phase.SENDING || this.inPhase() >= SEND_MILLIS;
			if (ready) {
				boolean wasScan = this.phase == Phase.SCANNING;
				this.result = this.pending;
				this.pending = null;
				this.setPhase(Phase.RESULTS);
				if (wasScan) {
					long open = this.result.entries().stream().filter(e -> e.status() == SignalJammerBlockEntity.OPEN).count();
					this.say("> " + this.result.entries().size() + " signal" + (this.result.entries().size() == 1 ? "" : "s") + " found, " + open + " vulnerable", GREEN);
				}
			}
		}
	}

	// ---- Drawing ----

	/** Three-quarter size, smaller still if the window is too small for it. */
	private float scale() {
		return Math.min(SCALE, Math.min((this.width - 8) / (float) W, (this.height - 8) / (float) H));
	}

	/** Where the scaled canvas sits on screen. */
	private float originX() {
		return (this.width - W * this.scale()) / 2.0F;
	}

	private float originY() {
		return (this.height - H * this.scale()) / 2.0F;
	}

	private double toCanvasX(double x) {
		return (x - this.originX()) / this.scale();
	}

	private double toCanvasY(double y) {
		return (y - this.originY()) / this.scale();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int screenMouseX, int screenMouseY, float a) {
		graphics.fill(0, 0, this.width, this.height, 0x90000000);
		float scale = this.scale();
		graphics.pose().pushMatrix();
		graphics.pose().translate(this.originX(), this.originY());
		graphics.pose().scale(scale, scale);
		try {
			this.drawCanvas(graphics, (int) Math.floor(this.toCanvasX(screenMouseX)), (int) Math.floor(this.toCanvasY(screenMouseY)));
		} finally {
			graphics.pose().popMatrix();
		}
		super.extractRenderState(graphics, screenMouseX, screenMouseY, a);
	}

	private void drawCanvas(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		this.x0 = 0;
		this.y0 = 0;
		int x1 = this.x0 + W;
		int y1 = this.y0 + H;
		long t = Util.getMillis() - this.opened;
		float open = Anim.easeOut(Anim.phase(t, 0.0F, 220.0F));
		int half = Math.round(H / 2.0F * open);
		int cy = this.y0 + H / 2;
		graphics.fill(this.x0, cy - half, x1, cy + half, BG);
		this.box(graphics, this.x0, cy - half, x1, cy + half, EDGE);
		if (open < 1.0F) {
			return;
		}
		// CRT feel: faint scanlines.
		for (int y = this.y0 + 1; y < y1 - 1; y += 2) {
			graphics.fill(this.x0 + 1, y, x1 - 1, y + 1, 0x14000000);
		}

		// Header.
		String head = "BLKWTCH//INTERCEPT  v0.9";
		graphics.text(this.font, typed(head, t - 200L, 18L), this.x0 + 8, this.y0 + 7, GREEN, false);
		String status = switch (this.phase) {
			case IDLE -> "STANDBY";
			case SCANNING -> "SCANNING";
			case RESULTS -> "READY";
			case SENDING -> "TX";
		};
		int cooling = this.coolingSeconds();
		if (cooling > 0) {
			status = "COOLDOWN " + cooling + "s";
		}
		int sc = cooling > 0 ? AMBER : this.phase == Phase.SENDING ? RED : DIM;
		graphics.text(this.font, status, x1 - 8 - this.font.width(status), this.y0 + 7, sc, false);
		graphics.fill(this.x0 + 8, this.y0 + 18, x1 - 8, this.y0 + 19, FAINT);

		int listTop = this.y0 + 24;
		int listBottom = listTop + ROWS * ROW + 4;
		this.box(graphics, this.x0 + 8, listTop, x1 - 8, listBottom, FAINT);
		switch (this.phase) {
			case IDLE -> this.drawIdle(graphics, listTop, listBottom, t);
			case SCANNING -> this.drawScanning(graphics, listTop, listBottom);
			case RESULTS, SENDING -> this.drawResults(graphics, listTop, listBottom, mouseX, mouseY);
		}

		// Cooldown bar.
		int barY = listBottom + 5;
		int barX0 = this.x0 + 8;
		int barX1 = x1 - 8;
		graphics.fill(barX0, barY, barX1, barY + 3, FAINT);
		if (cooling > 0) {
			float left = cooling / (float) (SignalJammerBlockEntity.COOLDOWN_TICKS / 20);
			graphics.fill(barX0, barY, barX0 + Math.round((barX1 - barX0) * left), barY + 3, AMBER);
		} else if (this.phase == Phase.SENDING) {
			float p = Math.min(1.0F, this.inPhase() / (float) SEND_MILLIS);
			graphics.fill(barX0, barY, barX0 + Math.round((barX1 - barX0) * p), barY + 3, RED);
		} else {
			graphics.fill(barX0, barY, barX1, barY + 3, DIM);
		}

		// Log.
		int logY = barY + 8;
		for (int i = 0; i < this.log.size(); i++) {
			Line line = this.log.get(i);
			String text = typed(line.text(), Util.getMillis() - line.at(), 12L);
			graphics.text(this.font, text, this.x0 + 10, logY + i * 10, line.color(), false);
		}
		// Blinking cursor after the last line.
		if (!this.log.isEmpty() && (Util.getMillis() / 450L) % 2L == 0L) {
			Line last = this.log.get(this.log.size() - 1);
			int cx = this.x0 + 10 + this.font.width(typed(last.text(), Util.getMillis() - last.at(), 12L)) + 1;
			graphics.fill(cx, logY + (this.log.size() - 1) * 10, cx + 5, logY + (this.log.size() - 1) * 10 + 8, GREEN);
		}

		// Buttons.
		int by = y1 - 18;
		int bx = this.x0 + 8;
		for (Button button : Button.values()) {
			String label = "[" + button.key + "] " + button.label;
			int w = this.font.width(label) + 8;
			boolean enabled = this.enabled(button);
			boolean over = enabled && mouseX >= bx && mouseX < bx + w && mouseY >= by && mouseY < by + 12;
			graphics.fill(bx, by, bx + w, by + 12, over ? 0xFF0E3A1C : 0xFF06140A);
			this.box(graphics, bx, by, bx + w, by + 12, enabled ? (button == Button.JAM_ALL || button == Button.JAM ? 0xFF7A2020 : EDGE) : FAINT);
			int color = !enabled ? FAINT : button == Button.JAM || button == Button.JAM_ALL ? (over ? 0xFFFF7070 : RED) : (over ? 0xFFAAFFC8 : GREEN);
			graphics.text(this.font, label, bx + 4, by + 2, color, false);
			button.x0 = bx;
			button.x1 = bx + w;
			button.y0 = by;
			bx += w + 5;
		}
	}

	private void drawIdle(GuiGraphicsExtractor graphics, int top, int bottom, long t) {
		String[] lines = {
			"no targets loaded.",
			"",
			"run [S] SCAN to sweep for camera signals",
			"within " + SignalJammerBlockEntity.RANGE + " blocks.",
			"",
			"encrypted feeds can't be jammed."
		};
		for (int i = 0; i < lines.length; i++) {
			graphics.text(this.font, typed(lines[i], t - 400L - i * 120L, 10L), this.x0 + 14, top + 6 + i * 11, DIM, false);
		}
	}

	private void drawScanning(GuiGraphicsExtractor graphics, int top, int bottom) {
		long t = this.inPhase();
		float p = Math.min(1.0F, t / (float) SCAN_MILLIS);
		int x0 = this.x0 + 14;
		int x1 = this.x0 + W - 14;
		// A sweep line across the box, and hex noise behind it.
		java.util.Random random = new java.util.Random(Util.getMillis() / 80L);
		for (int i = 0; i < ROWS - 1; i++) {
			StringBuilder hex = new StringBuilder();
			for (int j = 0; j < 16; j++) {
				hex.append(String.format(Locale.ROOT, "%02X ", random.nextInt(256)));
			}
			graphics.text(this.font, hex.toString(), x0, top + 5 + i * ROW, FAINT, false);
		}
		int sweep = x0 + Math.round((x1 - x0) * ((t % 900L) / 900.0F));
		graphics.fill(sweep, top + 2, sweep + 2, bottom - 2, 0xA03DFF7E);
		graphics.fill(Math.max(x0, sweep - 30), top + 2, sweep, bottom - 2, 0x183DFF7E);
		String label = "SWEEPING  " + Math.round(p * 100) + "%";
		graphics.text(this.font, label, (this.x0 + this.x0 + W) / 2 - this.font.width(label) / 2, bottom - 12, GREEN, false);
	}

	private void drawResults(GuiGraphicsExtractor graphics, int top, int bottom, int mouseX, int mouseY) {
		JammerPayloads.Result result = this.result;
		if (result == null) {
			return;
		}
		List<JammerPayloads.Entry> entries = result.entries();
		if (entries.isEmpty()) {
			graphics.text(this.font, "no camera signals in range.", this.x0 + 14, top + 6, DIM, false);
			return;
		}
		this.scroll = Math.max(0, Math.min(this.scroll, entries.size() - ROWS));
		long since = this.inPhase();
		for (int r = 0; r < ROWS && r + this.scroll < entries.size(); r++) {
			int i = r + this.scroll;
			JammerPayloads.Entry entry = entries.get(i);
			int y = top + 3 + r * ROW;
			// Rows type in one after another.
			if (since < r * 60L && this.phase == Phase.RESULTS) {
				continue;
			}
			boolean over = mouseX >= this.x0 + 9 && mouseX < this.x0 + W - 9 && mouseY >= y && mouseY < y + ROW;
			boolean picked = this.selected.contains(entry.pos());
			if (picked) {
				graphics.fill(this.x0 + 9, y - 1, this.x0 + W - 9, y + ROW - 1, 0x40FF4A4A);
			} else if (over && entry.status() == SignalJammerBlockEntity.OPEN) {
				graphics.fill(this.x0 + 9, y - 1, this.x0 + W - 9, y + ROW - 1, 0x203DFF7E);
			}
			int color = switch (entry.status()) {
				case SignalJammerBlockEntity.ENCRYPTED -> CYAN;
				case SignalJammerBlockEntity.FRIENDLY -> DIM;
				case SignalJammerBlockEntity.JAMMED -> AMBER;
				default -> GREEN;
			};
			String box = entry.status() == SignalJammerBlockEntity.OPEN ? (picked ? "[x]" : "[ ]") : " - ";
			String name = entry.name().isEmpty() ? String.format(Locale.ROOT, "CAM_%04X", (entry.pos().hashCode() & 0xFFFF)) : entry.name();
			if (this.font.width(name) > 250) {
				name = this.font.plainSubstrByWidth(name, 244) + "..";
			}
			graphics.text(this.font, box, this.x0 + 12, y + 1, picked ? RED : color, false);
			graphics.text(this.font, name, this.x0 + 32, y + 1, color, false);
			String dist = entry.distance() + "m";
			graphics.text(this.font, dist, this.x0 + 330 - this.font.width(dist), y + 1, DIM, false);
			String tag = switch (entry.status()) {
				case SignalJammerBlockEntity.ENCRYPTED -> "ENCRYPTED";
				case SignalJammerBlockEntity.FRIENDLY -> "YOURS";
				case SignalJammerBlockEntity.JAMMED -> "JAMMED";
				default -> "VULNERABLE";
			};
			graphics.text(this.font, tag, this.x0 + W - 14 - this.font.width(tag), y + 1, color, false);
		}
		if (entries.size() > ROWS) {
			// Scrollbar.
			int h = bottom - top - 4;
			int thumb = Math.max(8, h * ROWS / entries.size());
			int ty = top + 2 + (h - thumb) * this.scroll / Math.max(1, entries.size() - ROWS);
			graphics.fill(this.x0 + W - 10, ty, this.x0 + W - 9, ty + thumb, DIM);
		}
	}

	private void box(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color) {
		graphics.fill(x0, y0, x1, y0 + 1, color);
		graphics.fill(x0, y1 - 1, x1, y1, color);
		graphics.fill(x0, y0, x0 + 1, y1, color);
		graphics.fill(x1 - 1, y0, x1, y1, color);
	}

	/** The part of text typed out after this long, a character every perChar milliseconds. */
	private static String typed(String text, long elapsed, long perChar) {
		if (!Anim.enabled()) {
			return text;
		}
		if (elapsed <= 0L) {
			return "";
		}
		int n = (int) Math.min(text.length(), elapsed / Math.max(1L, perChar));
		return text.substring(0, n);
	}

	// ---- Input ----

	private enum Button {
		SCAN("S", "SCAN"), JAM("J", "JAM SELECTED"), JAM_ALL("A", "JAM ALL"), EXIT("ESC", "EXIT");

		final String key;
		final String label;
		int x0;
		int x1;
		int y0;

		Button(String key, String label) {
			this.key = key;
			this.label = label;
		}
	}

	private boolean enabled(Button button) {
		return switch (button) {
			case SCAN -> this.phase != Phase.SCANNING && this.phase != Phase.SENDING;
			case JAM -> this.phase == Phase.RESULTS && !this.selected.isEmpty() && this.coolingSeconds() == 0;
			case JAM_ALL -> this.phase == Phase.RESULTS && this.coolingSeconds() == 0 && this.result != null
				&& this.result.entries().stream().anyMatch(e -> e.status() == SignalJammerBlockEntity.OPEN);
			case EXIT -> true;
		};
	}

	private void press(Button button) {
		switch (button) {
			case SCAN -> this.scan();
			case JAM -> this.jam(false);
			case JAM_ALL -> this.jam(true);
			case EXIT -> this.onClose();
		}
		if (this.minecraft != null) {
			this.minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
				net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.6F, 0.25F));
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double x = this.toCanvasX(event.x());
		double y = this.toCanvasY(event.y());
		for (Button button : Button.values()) {
			if (x >= button.x0 && x < button.x1 && y >= button.y0 && y < button.y0 + 12) {
				if (this.enabled(button)) {
					this.press(button);
				}
				return true;
			}
		}
		if (this.phase == Phase.RESULTS && this.result != null) {
			int top = this.y0 + 24 + 3;
			int r = (int) Math.floor((y - top) / ROW);
			if (x >= this.x0 + 9 && x < this.x0 + W - 9 && r >= 0 && r < ROWS && r + this.scroll < this.result.entries().size()) {
				JammerPayloads.Entry entry = this.result.entries().get(r + this.scroll);
				if (entry.status() == SignalJammerBlockEntity.OPEN) {
					if (!this.selected.remove(entry.pos())) {
						this.selected.add(entry.pos());
					}
				} else {
					this.say("> " + (entry.status() == SignalJammerBlockEntity.ENCRYPTED ? "target encrypted: access denied"
						: entry.status() == SignalJammerBlockEntity.FRIENDLY ? "that's one of yours" : "already jammed"), DIM);
				}
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		this.scroll -= (int) Math.signum(scrollY);
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (key == InputConstants.KEY_S && this.enabled(Button.SCAN)) {
			this.press(Button.SCAN);
			return true;
		}
		if (key == InputConstants.KEY_J && this.enabled(Button.JAM)) {
			this.press(Button.JAM);
			return true;
		}
		if (key == InputConstants.KEY_A && this.enabled(Button.JAM_ALL)) {
			this.press(Button.JAM_ALL);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
