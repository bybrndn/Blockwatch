package com.blockwatch.client.screen;

import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.block.entity.ConsoleBlockEntity;
import com.blockwatch.client.anim.Anim;
import com.blockwatch.client.config.BlockwatchConfig;
import com.blockwatch.client.feed.AimOverride;
import com.blockwatch.client.feed.FeedManager;
import com.blockwatch.client.ui.SiteMap;
import com.blockwatch.client.ui.Theme;
import com.blockwatch.network.ConsoleAimPayload;
import com.blockwatch.network.ConsoleScanPayload;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * Drive the cameras linked to a Camera Console. Drag with the mouse to aim, scroll to zoom,
 * click a number, a tile, 1-8 or the arrow keys to switch cameras, S to scan, V to change layout.
 * Turning is smooth and speed-limited, kept within what the camera's mount allows, and saved as you go.
 *
 * Layout: everything sits on a 12-pixel grid. A bar along the bottom holds the camera numbers (left), a hint for
 * whatever is under the mouse (middle) and the controls (right). Above it, one of three layouts: SPLIT (main view
 * and a live list), FULL (one big picture) or GRID (every camera; the selected one is the live view).
 */
public class ConsoleScreen extends CameraViewScreen {
	/** The last camera used on each console, for this game session. A monitor on the console shows it too. */
	private static final Map<BlockPos, Integer> LAST_SELECTED = new HashMap<>();
	private static final float MAX_TURN_PER_SECOND = 140.0F;
	private static final float MAX_ZOOM_PER_SECOND = 120.0F;
	private static final long SEND_INTERVAL_MILLIS = 100L;
	/** Keep showing the local aim this long after control ends, until the server's copy arrives. */
	private static final long HOLD_AFTER_MILLIS = 1500L;

	/** The grid everything lines up to. */
	private static final int G = 12;
	private static final int BAR_H = 28;
	private static final int CTRL_H = 16;
	private static final int TAB_W = 18;
	private static final int GAP = 4;
	private static final int BUTTON_PAD = 9;
	private static final int TILE_GAP = 8;
	private static final int HEADER_H = 14;
	private static final long LAYOUT_MILLIS = 450L;

	private enum Layout {
		SPLIT, FULL, GRID;

		static Layout current() {
			return switch (BlockwatchConfig.get().consoleLayout) {
				case "FULL" -> FULL;
				case "GRID" -> GRID;
				default -> SPLIT;
			};
		}
	}

	private final BlockPos console;
	private int selected;
	private float targetYaw;
	private float targetPitch;
	private float targetFov;
	private float yaw;
	private float pitch;
	private float fov;
	private boolean aimLoaded;
	private long lastFrame;
	private long lastSend;
	private float sentYaw = Float.NaN;
	private float sentPitch = Float.NaN;
	private float sentFov = Float.NaN;
	private double lastMouseX = -1.0;
	private double lastMouseY = -1.0;
	/** A press that landed on a button or the list doesn't also aim the camera when dragged. */
	private boolean pressedUi;
	/** How many entries the side list is scrolled down, and the smoothly animated version of it. */
	private int listScroll;
	private float shownScroll;

	/** When the console opened: the bar and its controls animate from this (camera switches don't replay them). */
	private final long openedAt = Util.getMillis();
	/** When the layout last changed: tiles cascade in from this. */
	private long layoutChangedAt = Util.getMillis() + 300L;
	private @Nullable Layout lastLayout;
	/** The main view's rectangle glides between layouts and grid tiles: from, to, and when it set off. */
	private final int[] rectFrom = new int[4];
	private final int[] rectTo = new int[4];
	private long rectStart;
	private boolean rectSet;
	private int lastWidth;
	private int lastHeight;
	/** Seconds since the last frame, for the smooth hover and indicator animations. */
	private float frameDt;
	private long lastUiFrame;
	private final Map<String, Float> hovers = new HashMap<>();
	private final Map<String, Float> chips = new HashMap<>();
	private final Map<String, Long> presses = new HashMap<>();
	/** The selected-tab underline slides between tabs. */
	private float indicatorX = Float.NaN;
	/** The bar's middle hint cross-fades when it changes. */
	private String hintText = "";
	private long hintChangedAt;

	public ConsoleScreen(BlockPos console, List<BlockPos> cameras) {
		super(cameras.get(Math.min(LAST_SELECTED.getOrDefault(console, 0), cameras.size() - 1)), Component.translatable("screen.blockwatch.console.title"));
		this.console = console.immutable();
		this.selected = Math.min(LAST_SELECTED.getOrDefault(console, 0), cameras.size() - 1);
	}

	/** The camera a console last used on this client, or its first camera. */
	public static @Nullable BlockPos selectedCamera(BlockPos console, List<BlockPos> cameras) {
		if (cameras.isEmpty()) {
			return null;
		}
		return cameras.get(Math.min(LAST_SELECTED.getOrDefault(console, 0), cameras.size() - 1));
	}

	private List<BlockPos> cameras() {
		if (this.minecraft != null && this.minecraft.level != null && this.minecraft.level.getBlockEntity(this.console) instanceof ConsoleBlockEntity entity) {
			return entity.getCameras();
		}
		return List.of();
	}

	private @Nullable CameraBlockEntity cameraAt(BlockPos pos) {
		return this.minecraft.level != null && this.minecraft.level.getBlockEntity(pos) instanceof CameraBlockEntity c ? c : null;
	}

	@Override
	public void tick() {
		List<BlockPos> cameras = this.cameras();
		if (cameras.isEmpty()) {
			this.onClose();
		} else if (this.selected >= cameras.size()) {
			this.select(cameras.size() - 1);
		}
		// Unlike the plain view, a missing camera just shows NO SIGNAL, so you can switch to another.
	}

	private void select(int index) {
		List<BlockPos> cameras = this.cameras();
		if (cameras.isEmpty()) {
			return;
		}
		index = Math.floorMod(index, cameras.size());
		if (index == this.selected && this.aimLoaded) {
			return;
		}
		this.sendAim(true);
		this.selected = index;
		LAST_SELECTED.put(this.console, index);
		this.camera = cameras.get(index);
		this.aimLoaded = false;
		this.scanRequested = false;
		this.manualSinceScanOff = false;
		this.followRequested = false;
		this.unlockRequested = false;
		this.lockedEntityId = -1;
		this.replay = false;
		this.listScroll = Mth.clamp(this.listScroll, 0, this.maxListScroll());
		// A quick re-boot: skip the long shutter, replay the static, sweep and the name typing out. Not in the grid:
		// every camera there is already on screen, so the picture just moves over.
		if (Layout.current() != Layout.GRID) {
			this.bootStart = Util.getMillis() - 160L;
		}
	}

	private boolean scanning() {
		CameraBlockEntity source = this.cameraEntity();
		return source != null && (source.isScanning() && !this.manualSinceScanOff || this.scanRequested);
	}

	/** Asked the server to start scanning; waiting for it to confirm. */
	private boolean scanRequested;
	/** Asked the server to lock on; waiting for it to confirm. */
	private boolean followRequested;

	/** Lock-on: the camera follows the nearest thing it can see, and keeps doing so after you leave (tracking cameras only). */
	/**
	 * Set when we've asked the server to stop a lock, until its update arrives. Meanwhile the console is already
	 * in charge again, gliding back to where the lock started (otherwise it would keep copying the lock's aim).
	 */
	private boolean unlockRequested;

	private boolean lockedOn() {
		CameraBlockEntity source = this.cameraEntity();
		return source != null && !this.unlockRequested && (source.isFollowing() || this.followRequested);
	}

	/** True while the camera aims itself (scanning or locked on): the console's aim just follows along. */
	private boolean autoAim() {
		return this.scanning() || this.lockedOn();
	}

	private void setLockOn(boolean on) {
		CameraBlockEntity source = this.cameraEntity();
		if (source == null) {
			return;
		}
		if (on && !source.isTracking()) {
			if (this.minecraft.player != null) {
				this.minecraft.player.sendOverlayMessage(Component.translatable("message.blockwatch.lock_needs_tracking"));
			}
			return;
		}
		if (on) {
			this.scanRequested = false;
			this.sendAim(true);
			// The lock picks up from exactly what's on screen, and turns from there.
			com.blockwatch.client.feed.ClientFollow.startFrom(this.camera, AimOverride.yaw(source), AimOverride.pitch(source), AimOverride.fov(source));
			AimOverride.yieldToScan(this.camera);
			this.followRequested = true;
			this.unlockRequested = false;
		} else {
			// Start from wherever the lock left the camera, then ease back to where the lock started (zooming out).
			this.loadAimFrom(source);
			AimOverride.set(this.camera, Mth.wrapDegrees(this.yaw), this.pitch, this.fov, HOLD_AFTER_MILLIS);
			this.targetYaw = this.yaw + Mth.wrapDegrees(source.getHomeYaw() - this.yaw);
			this.targetPitch = source.getHomePitch();
			this.targetFov = source.getHomeFov();
			this.limitTarget();
			this.followRequested = false;
			this.unlockRequested = true;
		}
		ClientPlayNetworking.send(new com.blockwatch.network.ConsoleFollowPayload(this.console, this.camera, on));
	}

	/** Set once we've asked the server to stop a scan, until its update arrives. */
	private boolean manualSinceScanOff;

	private void setScan(boolean on) {
		CameraBlockEntity source = this.cameraEntity();
		if (source == null) {
			return;
		}
		if (on) {
			this.followRequested = false;
			this.sendAim(true);
			AimOverride.yieldToScan(this.camera);
			this.manualSinceScanOff = false;
			this.scanRequested = true;
		} else {
			this.scanRequested = false;
			// Carry on from wherever the sweep is right now; this aim wins over the sweep straight away.
			this.loadAimFrom(source);
			AimOverride.set(this.camera, Mth.wrapDegrees(this.yaw), this.pitch, this.fov, HOLD_AFTER_MILLIS);
			this.manualSinceScanOff = true;
		}
		ClientPlayNetworking.send(new ConsoleScanPayload(this.console, this.camera, on));
	}

	private void loadAimFrom(CameraBlockEntity source) {
		this.targetYaw = this.yaw = AimOverride.yaw(source);
		this.targetPitch = this.pitch = AimOverride.pitch(source);
		this.targetFov = this.fov = AimOverride.fov(source);
		this.sentYaw = this.yaw;
		this.sentPitch = this.pitch;
		this.sentFov = this.fov;
		this.aimLoaded = true;
	}

	private void loadAim() {
		CameraBlockEntity source = this.cameraEntity();
		if (source == null) {
			return;
		}
		if (!source.isScanning()) {
			this.manualSinceScanOff = false;
		} else {
			this.scanRequested = false;
		}
		if (source.isFollowing()) {
			this.followRequested = false;
		} else {
			this.unlockRequested = false;
		}
		if (!this.aimLoaded || (this.autoAim() && !this.scanRequested && !this.followRequested)) {
			// While scanning, the readouts follow the sweep.
			this.loadAimFrom(source);
		}
	}

	private void limitTarget() {
		CameraBlockEntity source = this.cameraEntity();
		if (source == null) {
			return;
		}
		// Keep the target close to the current yaw so wrapping at ±180 doesn't send the camera the long way round.
		float[] aim = CameraBlockEntity.limitAim(source.getBlockState(), this.targetYaw, this.targetPitch);
		this.targetYaw = this.yaw + Mth.wrapDegrees(aim[0] - this.yaw);
		this.targetPitch = aim[1];
		this.targetFov = Mth.clamp(this.targetFov, CameraBlockEntity.MIN_FOV, CameraBlockEntity.MAX_FOV);
	}

	/** Moves the actual aim towards the target: eased, and never faster than the turn limit. */
	private void stepAim() {
		long now = Util.getMillis();
		float dt = this.lastFrame == 0L ? 0.0F : Math.min(0.1F, (now - this.lastFrame) / 1000.0F);
		this.lastFrame = now;
		if (!this.aimLoaded || this.autoAim()) {
			return;
		}
		float ease = 1.0F - (float) Math.exp(-10.0F * dt);
		this.yaw += Mth.clamp((this.targetYaw - this.yaw) * ease, -MAX_TURN_PER_SECOND * dt, MAX_TURN_PER_SECOND * dt);
		this.pitch += Mth.clamp((this.targetPitch - this.pitch) * ease, -MAX_TURN_PER_SECOND * dt, MAX_TURN_PER_SECOND * dt);
		this.fov += Mth.clamp((this.targetFov - this.fov) * ease, -MAX_ZOOM_PER_SECOND * dt, MAX_ZOOM_PER_SECOND * dt);
		AimOverride.set(this.camera, Mth.wrapDegrees(this.yaw), this.pitch, this.fov, HOLD_AFTER_MILLIS);
		this.sendAim(false);
	}

	private void sendAim(boolean force) {
		if (!this.aimLoaded || this.cameraEntity() == null || this.autoAim()) {
			return;
		}
		long now = Util.getMillis();
		boolean changed = Math.abs(this.yaw - this.sentYaw) > 0.05F || Math.abs(this.pitch - this.sentPitch) > 0.05F || Math.abs(this.fov - this.sentFov) > 0.05F;
		if (!changed || (!force && now - this.lastSend < SEND_INTERVAL_MILLIS)) {
			return;
		}
		ClientPlayNetworking.send(new ConsoleAimPayload(this.console, this.camera, Mth.wrapDegrees(this.yaw), this.pitch, this.fov));
		this.lastSend = now;
		this.sentYaw = this.yaw;
		this.sentPitch = this.pitch;
		this.sentFov = this.fov;
	}


	// ---- Input ----

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		this.pressedUi = true;
		double x = event.x();
		double y = event.y();
		if (this.overInspector(x, y)) {
			for (Item item : this.inspectorItems()) {
				if (item.action() != null && this.itemVisible(item) && item.contains(x, y)) {
					this.presses.put(item.id(), Util.getMillis());
					item.action().run();
					return true;
				}
			}
			return true;
		}
		int marker = this.mapMarkerAt(x, y);
		if (marker >= 0) {
			this.presses.put("tab" + marker, Util.getMillis());
			this.select(marker);
			return true;
		}
		if (this.overMapPanel(x, y)) {
			return true;
		}
		int tab = this.tabAt(x, y);
		if (tab >= 0) {
			this.presses.put("tab" + tab, Util.getMillis());
			this.select(tab);
			return true;
		}
		ConsoleButton button = this.buttonAt(x, y);
		if (button != null) {
			this.presses.put(button.name(), Util.getMillis());
			this.press(button);
			return true;
		}
		if (y >= this.barTop()) {
			// The rest of the bar.
			return true;
		}
		int tile = this.tileAt(x, y);
		if (tile >= 0) {
			this.presses.put("tile" + tile, Util.getMillis());
			this.select(tile);
			return true;
		}
		if (this.overTimeline(x, y)) {
			this.replayBack = this.timelineSecondsAt(x);
			this.replayPlaying = false;
			return true;
		}
		if (this.replay) {
			// While replaying, the picture is the past: nothing to aim.
			return true;
		}
		if (Layout.current() == Layout.SPLIT && this.overSide(x, y)) {
			return true;
		}
		this.pressedUi = false;
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (this.replay && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			if (this.overTimeline(event.x(), event.y())) {
				this.replayBack = this.timelineSecondsAt(event.x());
			}
			return true;
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && this.aimLoaded && !this.pressedUi) {
			if (this.scanning()) {
				// Taking the camera by hand ends the sweep.
				this.setScan(false);
			}
			if (this.lockedOn()) {
				// ...and the lock.
				this.setLockOn(false);
			}
			// Drag like moving your head: right turns right, down looks down. Slower when zoomed in.
			float sensitivity = 0.35F * this.targetFov / 70.0F;
			this.targetYaw += (float) dx * sensitivity;
			this.targetPitch += (float) dy * sensitivity;
			this.limitTarget();
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (this.overMapPanel(x, y)) {
			return true;
		}
		if (this.overInspector(x, y)) {
			// The camera panel scrolls when it doesn't all fit (under the site map, or in a small window).
			this.inspectorScroll = Mth.clamp(this.inspectorScroll - (int) Math.signum(scrollY) * 28, 0, this.inspectorMaxScroll);
			return true;
		}
		if (Layout.current() == Layout.SPLIT && this.overSide(x, y)) {
			this.listScroll = Mth.clamp(this.listScroll - (int) Math.signum(scrollY), 0, this.maxListScroll());
			return true;
		}
		if (this.aimLoaded && !this.autoAim()) {
			this.targetFov -= (float) scrollY * 6.0F;
			this.limitTarget();
			return true;
		}
		return super.mouseScrolled(x, y, scrollX, scrollY);
	}

	@Override
	public void mouseMoved(double mouseX, double mouseY) {
		this.lastMouseX = mouseX;
		this.lastMouseY = mouseY;
		super.mouseMoved(mouseX, mouseY);
	}


	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_8) {
			int index = key - InputConstants.KEY_1;
			if (index < this.cameras().size()) {
				this.select(index);
			}
			return true;
		}
		if (this.replay) {
			// While replaying: arrows step through time, space plays and pauses.
			if (key == InputConstants.KEY_LEFT) {
				this.replayBack++;
				this.replayPlaying = false;
				return true;
			}
			if (key == InputConstants.KEY_RIGHT) {
				this.replayBack = Math.max(0, this.replayBack - 1);
				this.replayPlaying = false;
				return true;
			}
			if (key == InputConstants.KEY_SPACE) {
				this.replayPlaying = !this.replayPlaying;
				this.replayLastStep = Util.getMillis();
				return true;
			}
		}
		if (key == InputConstants.KEY_R) {
			this.toggleReplay();
			return true;
		}
		if (key == InputConstants.KEY_M) {
			this.toggleMute();
			return true;
		}
		if (key == InputConstants.KEY_RIGHT || key == InputConstants.KEY_DOWN) {
			this.select(this.selected + 1);
			return true;
		}
		if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_UP) {
			this.select(this.selected - 1);
			return true;
		}
		if (key == InputConstants.KEY_S) {
			this.setScan(!this.scanning());
			return true;
		}
		if (key == InputConstants.KEY_L) {
			this.setLockOn(!this.lockedOn());
			return true;
		}
		if (key == InputConstants.KEY_V) {
			this.cycleLayout();
			return true;
		}
		if (key == InputConstants.KEY_G) {
			this.toggleMap();
			return true;
		}
		if (key == InputConstants.KEY_N) {
			this.openModules();
			return true;
		}
		if (key == InputConstants.KEY_TAB && Layout.current() == Layout.FULL) {
			this.inspectorOpen = !this.inspectorOpen;
			return true;
		}
		if (key == InputConstants.KEY_Z || key == InputConstants.KEY_X) {
			this.toggleModule(key == InputConstants.KEY_Z ? ConsoleButton.MODULE_A : ConsoleButton.MODULE_B);
			return true;
		}
		return super.keyPressed(event);
	}


	/** Swaps to the console's module menu; closing that comes back here. */
	private void openModules() {
		this.sendAim(true);
		ConsoleModuleScreen.returnTo = this.console;
		ClientPlayNetworking.send(new com.blockwatch.network.OpenModulesPayload(this.console));
	}

	private void toggleMap() {
		BlockwatchConfig config = BlockwatchConfig.get();
		config.minimap = !config.minimap;
		BlockwatchConfig.save();
	}

	private void cycleLayout() {
		BlockwatchConfig config = BlockwatchConfig.get();
		Layout next = Layout.values()[(Layout.current().ordinal() + 1) % Layout.values().length];
		config.consoleLayout = next.name();
		BlockwatchConfig.save();
	}

	// ---- Layout ----
	// Rectangles are {x0, y0, x1, y1}.

	private int barTop() {
		return this.height - BAR_H;
	}

	/**
	 * Where the pictures go: everything above the bar, inset by the grid, beside the inspector column (FULL goes edge
	 * to edge; its inspector slides in over the picture with Tab).
	 */
	private int[] area(Layout layout) {
		if (layout == Layout.FULL) {
			return new int[] {0, 0, this.width, this.barTop()};
		}
		int w = this.inspectorWidth() + G;
		return this.inspectorOnLeft()
			? new int[] {G + w, G, this.width - G, this.barTop() - G}
			: new int[] {G, G, this.width - G - w, this.barTop() - G};
	}

	// ---- Inspector column: everything about the selected camera ----

	/** In FULL the inspector is hidden until Tab. */
	private boolean inspectorOpen;

	private int inspectorWidth() {
		return Mth.clamp(Math.round(this.width * 0.22F), 150, 210);
	}

	/** The "list on the left" display setting puts the inspector on the left. */
	private boolean inspectorOnLeft() {
		return BlockwatchConfig.get().sideListLeft;
	}

	private boolean inspectorShown() {
		return Layout.current() != Layout.FULL || this.inspectorOpen;
	}

	/** The whole right (or left) column: the site map on top, the camera panel under it. */
	private int[] columnRect() {
		int w = this.inspectorWidth();
		int top = G;
		int bottom = this.barTop() - G;
		return this.inspectorOnLeft() ? new int[] {G, top, G + w, bottom} : new int[] {this.width - G - w, top, this.width - G, bottom};
	}

	private int[] inspectorRect() {
		int[] column = this.columnRect();
		if (Layout.current() != Layout.FULL) {
			int[] map = this.mapPanelRect();
			if (map != null) {
				column[1] = map[3] + MAP_GAP;
			}
		}
		return column;
	}

	private boolean overInspector(double x, double y) {
		if (!this.inspectorShown()) {
			return false;
		}
		int[] r = this.inspectorRect();
		return x >= r[0] && x < r[2] && y >= r[1] && y < r[3];
	}

	// ---- Camera strip (SPLIT): live thumbnails of the other cameras, under the main view ----

	private int stripTileHeight() {
		int[] a = this.area(Layout.SPLIT);
		return Mth.clamp(Math.round((a[3] - a[1]) * 0.2F), 34, 72);
	}

	/** The strip with its header. */
	private int[] sideRect() {
		int[] area = this.area(Layout.SPLIT);
		return new int[] {area[0], area[3] - this.stripTileHeight() - HEADER_H, area[2], area[3]};
	}

	/** Where the strip's tiles scroll, under its header. */
	private int[] listRect() {
		int[] side = this.sideRect();
		return new int[] {side[0], side[1] + HEADER_H, side[2], side[3]};
	}

	private int entryHeight() {
		return this.stripTileHeight();
	}

	/** Feeds are 2:1. */
	private int entryWidth() {
		return this.stripTileHeight() * 2;
	}

	/** Cameras in the side list: every camera except the one on the main view. */
	private List<Integer> sideEntries() {
		List<Integer> entries = new ArrayList<>();
		for (int i = 0; i < this.cameras().size(); i++) {
			if (i != this.selected) {
				entries.add(i);
			}
		}
		return entries;
	}

	private int visibleEntries() {
		int[] list = this.listRect();
		return Math.max(1, (list[2] - list[0] + TILE_GAP) / (this.entryWidth() + TILE_GAP));
	}

	private int maxListScroll() {
		return Math.max(0, this.sideEntries().size() - this.visibleEntries());
	}

	private boolean overSide(double x, double y) {
		int[] side = this.sideRect();
		return x >= side[0] && x < side[2] && y >= side[1] && y < side[3];
	}

	/** Grid columns for a number of cameras: 1, 2, 2x2, 3x2, 4x2. */
	private static int gridColumns(int count) {
		return count <= 1 ? 1 : count <= 4 ? 2 : count <= 6 ? 3 : 4;
	}

	private int[] gridRect(int index, int count) {
		int[] area = this.area(Layout.GRID);
		int cols = gridColumns(count);
		int rows = Math.max(1, (count + cols - 1) / cols);
		float w = (area[2] - area[0] - (cols - 1) * TILE_GAP) / (float) cols;
		float h = (area[3] - area[1] - (rows - 1) * TILE_GAP) / (float) rows;
		int col = index % cols;
		int row = index / cols;
		int x0 = Math.round(area[0] + col * (w + TILE_GAP));
		int y0 = Math.round(area[1] + row * (h + TILE_GAP));
		return new int[] {x0, y0, Math.round(x0 + w), Math.round(y0 + h)};
	}

	/** The rectangle of strip slot c (counting from the left, before scrolling). */
	private int[] entryRect(float column) {
		int[] list = this.listRect();
		int w = this.entryWidth();
		int x = Math.round(list[0] + column * (w + TILE_GAP));
		return new int[] {x, list[1], x + w, list[3]};
	}

	/** Which camera a click lands on: a side-list entry (split) or a grid tile that isn't the live one (grid). */
	private int tileAt(double x, double y) {
		Layout layout = Layout.current();
		if (this.sinceLayout() < LAYOUT_MILLIS) {
			return -1;
		}
		if (layout == Layout.SPLIT) {
			int[] list = this.listRect();
			if (x < list[0] || x >= list[2] || y < list[1] || y >= list[3]) {
				return -1;
			}
			List<Integer> entries = this.sideEntries();
			for (int r = 0; r < entries.size(); r++) {
				int[] rect = this.entryRect(r - this.shownScroll);
				if (x >= rect[0] && x < rect[2]) {
					return entries.get(r);
				}
			}
		} else if (layout == Layout.GRID) {
			int count = this.cameras().size();
			for (int i = 0; i < count; i++) {
				int[] rect = this.gridRect(i, count);
				if (i != this.selected && x >= rect[0] && x < rect[2] && y >= rect[1] && y < rect[3]) {
					return i;
				}
			}
		}
		return -1;
	}

	/** Where the main view belongs right now. */
	private int[] mainTarget() {
		Layout layout = Layout.current();
		if (layout == Layout.SPLIT) {
			int[] area = this.area(layout);
			if (this.sideEntries().isEmpty()) {
				return area;
			}
			return new int[] {area[0], area[1], area[2], this.sideRect()[1] - G};
		}
		if (layout == Layout.GRID) {
			return this.gridRect(this.selected, Math.max(1, this.cameras().size()));
		}
		return this.area(layout);
	}

	private long sinceLayout() {
		return Anim.enabled() ? Util.getMillis() - this.layoutChangedAt : 100_000L;
	}

	@Override
	protected void layoutView() {
		Layout layout = Layout.current();
		boolean layoutChanged = this.lastLayout != null && layout != this.lastLayout;
		if (layoutChanged) {
			this.layoutChangedAt = Util.getMillis();
			this.shownScroll = this.listScroll;
		}
		this.lastLayout = layout;
		int[] target = this.mainTarget();
		boolean resized = this.width != this.lastWidth || this.height != this.lastHeight;
		this.lastWidth = this.width;
		this.lastHeight = this.height;
		long now = Util.getMillis();
		// Picking another camera in the grid just moves the selection: no glide. Changing layout still glides.
		boolean gridPick = layout == Layout.GRID && !layoutChanged && Util.getMillis() - this.layoutChangedAt > LAYOUT_MILLIS;
		if (!this.rectSet || resized || !Anim.enabled() || gridPick) {
			System.arraycopy(target, 0, this.rectFrom, 0, 4);
			System.arraycopy(target, 0, this.rectTo, 0, 4);
			this.rectSet = true;
		} else if (!java.util.Arrays.equals(target, this.rectTo)) {
			// Set off from wherever the view is now, so a change mid-glide doesn't jump.
			int[] current = this.currentRect(now);
			System.arraycopy(current, 0, this.rectFrom, 0, 4);
			System.arraycopy(target, 0, this.rectTo, 0, 4);
			this.rectStart = now;
		}
		int[] rect = this.currentRect(now);
		this.viewX = rect[0];
		this.viewY = rect[1];
		this.viewW = Math.max(1, rect[2] - rect[0]);
		this.viewH = Math.max(1, rect[3] - rect[1]);
	}

	private int[] currentRect(long now) {
		float e = Anim.easeInOut(Anim.phase(now - this.rectStart, 0.0F, LAYOUT_MILLIS));
		int[] rect = new int[4];
		for (int i = 0; i < 4; i++) {
			rect[i] = Math.round(Mth.lerp(e, this.rectFrom[i], this.rectTo[i]));
		}
		return rect;
	}

	// ---- The bar ----

	/** The controls on the right of the bar. Lock and replay only show when the camera has the module for them. */
	private enum ConsoleButton {
		/** The console's first and second module, when it's one that's switched per camera. */
		MODULE_A, MODULE_B, SCAN, LOCK, REPLAY, ALERTS, MODULES, MAP, VIEW
	}

	/** The per-camera module a MODULE_A/B chip stands for, or null. */
	private com.blockwatch.block.entity.@Nullable ConsoleModule moduleFor(ConsoleButton button) {
		int slot = button == ConsoleButton.MODULE_A ? 0 : button == ConsoleButton.MODULE_B ? 1 : -1;
		ConsoleBlockEntity console = this.consoleEntity();
		if (slot < 0 || console == null) {
			return null;
		}
		com.blockwatch.block.entity.ConsoleModule module = console.getSlot(slot);
		return module != null && module.perCamera() ? module : null;
	}

	private boolean moduleOn(ConsoleButton button) {
		com.blockwatch.block.entity.ConsoleModule module = this.moduleFor(button);
		ConsoleBlockEntity console = this.consoleEntity();
		return module != null && console != null && console.moduleOn(this.camera, module);
	}

	/** Switches the chip's module on or off for the camera on screen. */
	private void toggleModule(ConsoleButton button) {
		com.blockwatch.block.entity.ConsoleModule module = this.moduleFor(button);
		if (module != null && this.camera != null) {
			ClientPlayNetworking.send(new com.blockwatch.network.ConsoleModuleTogglePayload(this.console, this.camera, module.id(), !this.moduleOn(button)));
		}
	}

	private List<ConsoleButton> buttons() {
		List<ConsoleButton> buttons = new ArrayList<>();
		CameraBlockEntity source = this.cameraEntity();
		// Camera controls live in the inspector now; the bar keeps what's about the whole console.
		buttons.add(ConsoleButton.MODULES);
		buttons.add(ConsoleButton.MAP);
		buttons.add(ConsoleButton.VIEW);
		return buttons;
	}

	private boolean lit(ConsoleButton button) {
		return switch (button) {
			case SCAN -> this.scanning();
			case LOCK -> this.lockedOn();
			case REPLAY -> this.replay;
			case ALERTS -> this.muted(this.camera);
			case MODULE_A, MODULE_B -> this.moduleOn(button);
			case VIEW, MODULES -> false;
			case MAP -> BlockwatchConfig.get().minimap;
		};
	}

	private String label(ConsoleButton button) {
		if (button == ConsoleButton.MODULE_A || button == ConsoleButton.MODULE_B) {
			com.blockwatch.block.entity.ConsoleModule module = this.moduleFor(button);
			return module == null ? "" : Component.translatable("screen.blockwatch.console.button.module." + module.id()).getString();
		}
		String key = switch (button) {
			case MODULE_A, MODULE_B -> "modules";
			case SCAN -> this.lit(button) ? "scanning" : "scan";
			case LOCK -> this.lit(button) ? "locked" : "lock";
			case REPLAY -> this.lit(button) ? "live" : "replay";
			case ALERTS -> this.lit(button) ? "muted" : "alerts";
			case MODULES -> "modules";
			case MAP -> "map";
			case VIEW -> "view." + Layout.current().name().toLowerCase(java.util.Locale.ROOT);
		};
		return Component.translatable("screen.blockwatch.console.button." + key).getString();
	}

	private static String keyFor(ConsoleButton button) {
		return switch (button) {
			case MODULE_A -> "Z";
			case MODULE_B -> "X";
			case SCAN -> "S";
			case LOCK -> "L";
			case REPLAY -> "R";
			case ALERTS -> "M";
			case MODULES -> "N";
			case MAP -> "G";
			case VIEW -> "V";
		};
	}

	/** Colour of a switched-on button: scanning in the accent, a lock in yellow, replay in tape amber, muted in red. */
	private int litColor(ConsoleButton button) {
		com.blockwatch.block.entity.ConsoleModule module = this.moduleFor(button);
		if (module != null) {
			return switch (module) {
				case THERMAL -> 0xFFFFA030;
				case NIGHT_VISION -> 0xFF70FF70;
				case ALERT -> Theme.ALARM;
				default -> Theme.accent();
			};
		}
		return switch (button) {
			case LOCK -> Theme.LOCK;
			case REPLAY -> 0xFFFFB040;
			case ALERTS -> Theme.ALARM;
			default -> Theme.accent();
		};
	}

	/** Narrow windows: buttons shrink to their key letter (the bar's hint still names them). */
	private boolean compactBar() {
		int tabs = Layout.current() == Layout.FULL ? this.cameras().size() * (TAB_W + GAP) : 0;
		int buttons = 0;
		for (ConsoleButton button : this.buttons()) {
			buttons += this.fullButtonWidth(button) + GAP;
		}
		return tabs + buttons + 3 * G + 40 > this.width;
	}

	private int fullButtonWidth(ConsoleButton button) {
		return this.font.width(this.label(button)) + 2 * BUTTON_PAD + (button == ConsoleButton.VIEW ? 12 : 0);
	}

	private int buttonWidth(ConsoleButton button, boolean compact) {
		return compact ? CTRL_H + 4 : this.fullButtonWidth(button);
	}

	/** {x0, x1} of each button, laid out from the right edge. The layout button stands a little apart. */
	private int[][] buttonSpans() {
		List<ConsoleButton> buttons = this.buttons();
		boolean compact = this.compactBar();
		int[][] spans = new int[buttons.size()][];
		int x = this.width - G;
		for (int i = buttons.size() - 1; i >= 0; i--) {
			int w = this.buttonWidth(buttons.get(i), compact);
			spans[i] = new int[] {x - w, x};
			x -= w + (buttons.get(i) == ConsoleButton.VIEW ? G : GAP);
		}
		return spans;
	}

	private int controlTop() {
		return this.barTop() + (BAR_H - CTRL_H) / 2;
	}

	private @Nullable ConsoleButton buttonAt(double x, double y) {
		int top = this.controlTop();
		if (y < top || y >= top + CTRL_H) {
			return null;
		}
		List<ConsoleButton> buttons = this.buttons();
		int[][] spans = this.buttonSpans();
		for (int i = 0; i < buttons.size(); i++) {
			if (x >= spans[i][0] && x < spans[i][1]) {
				return buttons.get(i);
			}
		}
		return null;
	}

	private int tabLeft(int index) {
		return G + index * (TAB_W + GAP);
	}

	private int tabAt(double x, double y) {
		if (Layout.current() != Layout.FULL) {
			// The camera strip and grid tiles do this job outside FULL.
			return -1;
		}
		int top = this.controlTop();
		if (y < top || y >= top + CTRL_H) {
			return -1;
		}
		int count = this.cameras().size();
		for (int i = 0; i < count; i++) {
			int left = this.tabLeft(i);
			if (x >= left && x < left + TAB_W) {
				return i;
			}
		}
		return -1;
	}

	private void press(ConsoleButton button) {
		switch (button) {
			case VIEW -> this.cycleLayout();
			case MODULES -> this.openModules();
			case MAP -> this.toggleMap();
			case SCAN -> this.setScan(!this.scanning());
			case LOCK -> this.setLockOn(!this.lockedOn());
			case REPLAY -> this.toggleReplay();
			case ALERTS -> this.toggleMute();
			case MODULE_A, MODULE_B -> this.toggleModule(button);
		}
	}

	// ---- Alerts ----

	private @Nullable ConsoleBlockEntity consoleEntity() {
		return this.minecraft != null && this.minecraft.level != null && this.minecraft.level.getBlockEntity(this.console) instanceof ConsoleBlockEntity c ? c : null;
	}

	private boolean muted(BlockPos camera) {
		ConsoleBlockEntity console = this.consoleEntity();
		return console != null && console.isMuted(camera);
	}

	@Override
	protected boolean motionAlerts(CameraBlockEntity camera) {
		return !this.muted(camera.getBlockPos());
	}

	private void toggleMute() {
		ClientPlayNetworking.send(new com.blockwatch.network.ConsoleMutePayload(this.console, this.camera, !this.muted(this.camera)));
	}

	// ---- Replay ----

	private boolean replay;
	/** Seconds back from the newest recorded frame. */
	private int replayBack;
	private boolean replayPlaying;
	private long replayLastStep;

	private com.blockwatch.client.feed.PlaybackRecorder.@Nullable Recording recording() {
		return com.blockwatch.client.feed.PlaybackRecorder.recording(this.camera);
	}

	private void toggleReplay() {
		if (this.replay) {
			this.replay = false;
			return;
		}
		com.blockwatch.client.feed.PlaybackRecorder.Recording recording = this.recording();
		if (recording == null || recording.length() == 0) {
			if (this.minecraft.player != null) {
				this.minecraft.player.sendOverlayMessage(Component.translatable("message.blockwatch.nothing_recorded"));
			}
			return;
		}
		this.replay = true;
		this.replayBack = Math.min(recording.length() - 1, 10);
		this.replayPlaying = false;
	}

	private void stepReplay() {
		com.blockwatch.client.feed.PlaybackRecorder.Recording recording = this.recording();
		if (!this.replay || recording == null) {
			this.replay = false;
			return;
		}
		this.replayBack = Mth.clamp(this.replayBack, 0, Math.max(0, recording.length() - 1));
		long now = Util.getMillis();
		if (this.replayPlaying && now - this.replayLastStep >= 1000L) {
			this.replayLastStep = now;
			if (this.replayBack > 0) {
				this.replayBack--;
			} else {
				this.replayPlaying = false;
			}
		}
	}

	private int timelineLeft() {
		return this.viewX + G;
	}

	private int timelineRight() {
		return this.viewRight() - G;
	}

	private int timelineTop() {
		return this.viewY + this.viewH - G - 8;
	}

	private boolean overTimeline(double x, double y) {
		return this.replay && x >= this.timelineLeft() && x < this.timelineRight() && y >= this.timelineTop() - 3 && y < this.timelineTop() + 9;
	}

	/** Seconds back for a point on the timeline: newest at the right end. */
	private int timelineSecondsAt(double x) {
		double fromRight = (this.timelineRight() - x) / Math.max(1.0, this.timelineRight() - this.timelineLeft());
		return (int) Math.floor(fromRight * com.blockwatch.client.feed.PlaybackRecorder.SECONDS);
	}

	// ---- Drawing ----

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		this.lastMouseX = mouseX;
		this.lastMouseY = mouseY;
		long now = Util.getMillis();
		this.frameDt = this.lastUiFrame == 0L ? 0.0F : Math.min(0.1F, (now - this.lastUiFrame) / 1000.0F);
		this.lastUiFrame = now;
		this.stepReplay();
		this.loadAim();
		CameraBlockEntity followed = this.cameraEntity();
		this.lockedEntityId = followed != null ? com.blockwatch.client.feed.ClientFollow.target(followed) : -1;
		this.stepAim();
		this.listScroll = Mth.clamp(this.listScroll, 0, this.maxListScroll());
		this.shownScroll = this.approach(this.shownScroll, this.listScroll, 14.0F);
		this.inspectorScroll = Mth.clamp(this.inspectorScroll, 0, this.inspectorMaxScroll);
		this.shownInspectorScroll = this.approach(this.shownInspectorScroll, this.inspectorScroll, 14.0F);
		super.extractRenderState(graphics, mouseX, mouseY, a);
	}

	/** Eases a value towards a target, frame-rate independent. Instant with animations off. */
	private float approach(float value, float target, float rate) {
		if (!Anim.enabled() || Float.isNaN(value)) {
			return target;
		}
		float next = value + (target - value) * (1.0F - (float) Math.exp(-rate * this.frameDt));
		return Math.abs(target - next) < 0.001F ? target : next;
	}

	/** 0..1 hover glow for a control, easing in and out. */
	private float hover(String id, boolean on) {
		float value = this.approach(this.hovers.getOrDefault(id, 0.0F), on ? 1.0F : 0.0F, 18.0F);
		this.hovers.put(id, value);
		return value;
	}

	/** 1 just after a control was clicked, fading to 0 over a fifth of a second. */
	private float pressFlash(String id) {
		Long at = this.presses.get(id);
		if (at == null || !Anim.enabled()) {
			return 0.0F;
		}
		return 1.0F - Anim.phase(Util.getMillis() - at, 0.0F, 200.0F);
	}

	/** Console chrome (bar, tabs, buttons) animates once, from when the console opened. */
	private float chrome(long start, long end) {
		return Anim.enabled() ? Anim.phase(Util.getMillis() - this.openedAt, start, end) : 1.0F;
	}

	private static float pulse(float perSecond) {
		return 0.5F + 0.5F * Mth.sin(Util.getMillis() / 1000.0F * Mth.TWO_PI * perSecond);
	}

	private boolean alarmOn(@Nullable CameraBlockEntity camera, BlockPos pos) {
		return camera != null && camera.seesMotion() && !this.muted(pos);
	}

	@Override
	protected void drawPicture(GuiGraphicsExtractor graphics) {
		// Tiles first: the main view glides over them when the layout or the grid's selection changes.
		Layout layout = Layout.current();
		if (layout == Layout.SPLIT) {
			this.drawSideList(graphics);
		} else if (layout == Layout.GRID) {
			this.drawGrid(graphics);
		}
		if (this.replay) {
			this.drawReplayFrame(graphics);
			return;
		}
		if (this.cameraEntity() == null) {
			graphics.fill(this.viewX, this.viewY, this.viewRight(), this.viewY + this.viewH, 0xFF000000);
			String missing = Component.translatable("screen.blockwatch.console.missing", this.selected + 1).getString();
			graphics.centeredText(this.font, missing, this.viewX + this.viewW / 2, this.viewY + this.viewH / 2 - 4, Theme.ALARM);
			return;
		}
		super.drawPicture(graphics);
	}

	@Override
	protected void drawOverlay(GuiGraphicsExtractor graphics) {
		Layout layout = Layout.current();
		// A frame round the main picture, except edge to edge in FULL. It draws itself in round the view.
		if (layout != Layout.FULL) {
			float frame = Anim.easeOut(Math.min(this.chrome(200L, 600L), Anim.phase(this.sinceLayout(), 0.0F, LAYOUT_MILLIS)));
			this.drawFrame(graphics, this.viewX - 1, this.viewY - 1, this.viewRight() + 1, this.viewY + this.viewH + 1, Anim.alpha(Theme.accent(), 0.85F), frame);
		}
		super.drawOverlay(graphics);
		float cross = this.boot(480L, 640L);
		if (cross > 0.0F) {
			int cx = this.viewX + this.viewW / 2;
			int cy = this.viewY + this.viewH / 2;
			int c = Anim.alpha(Theme.accent(), cross * 0.7F);
			int arm = Math.round(2 + 2 * Anim.easeOutBack(cross));
			graphics.fill(cx - 2 - arm, cy, cx - 2, cy + 1, c);
			graphics.fill(cx + 3, cy, cx + 3 + arm, cy + 1, c);
			graphics.fill(cx, cy - 2 - arm, cx + 1, cy - 2, c);
			graphics.fill(cx, cy + 3, cx + 1, cy + 3 + arm, c);
		}
		this.drawTimeline(graphics);
		this.drawMinimap(graphics);
		this.drawInspector(graphics);
		this.drawBar(graphics);
	}

	/** A one-pixel rectangle that draws itself in from the top-left and bottom-right corners as p goes 0 to 1. */
	private void drawFrame(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color, float p) {
		if (p <= 0.0F) {
			return;
		}
		int w = Math.round((x1 - x0) * p);
		int h = Math.round((y1 - y0) * p);
		graphics.fill(x0, y0, x0 + w, y0 + 1, color);
		graphics.fill(x0, y0, x0 + 1, y0 + h, color);
		graphics.fill(x1 - w, y1 - 1, x1, y1, color);
		graphics.fill(x1 - 1, y1 - h, x1, y1, color);
	}

	// ---- Tiles ----

	/**
	 * One camera's tile: a live picture cropped to the tile, a name strip with a status light and its number, and a
	 * border that lights on hover and pulses red on an alarm. appear runs it through a little switch-on.
	 */
	private void drawTile(GuiGraphicsExtractor graphics, int index, int x0, int y0, int x1, int y1, float appear, boolean switchOn) {
		if (!Anim.visible(appear)) {
			return;
		}
		List<BlockPos> cameras = this.cameras();
		if (index >= cameras.size()) {
			return;
		}
		BlockPos pos = cameras.get(index);
		CameraBlockEntity camera = this.cameraAt(pos);
		int w = x1 - x0;
		int h = y1 - y0;
		boolean hovered = this.tileAt(this.lastMouseX, this.lastMouseY) == index;
		float glow = this.hover("tile" + index, hovered);
		boolean alarm = this.alarmOn(camera, pos);
		float fade = Math.min(1.0F, appear * 2.0F);
		int edge = alarm ? Theme.mix(0xFF601010, Theme.ALARM, pulse(1.5F)) : Theme.mix(Theme.IDLE_EDGE, Theme.soft(), glow);
		graphics.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, Anim.alpha(edge, fade));
		graphics.fill(x0, y0, x1, y1, Anim.alpha(0xFF000000, fade));
		if (camera != null && camera.isJammed()) {
			CameraViewScreen.drawJammed(graphics, this.font, x0, y0, x1, y1, fade);
		} else if (camera != null && !FeedManager.get().pausedForShaders()) {
			// Keep this camera live, as if a screen right here showed it.
			FeedManager.get().request(pos, 1.0);
			Identifier picture = FeedManager.get().pictureFor(pos);
			if (picture != null) {
				this.blitFeed(graphics, picture, x0, y0, x1, y1);
			}
		} else if (camera == null) {
			graphics.centeredText(this.font, Component.translatable("screen.blockwatch.no_signal").getString(), (x0 + x1) / 2, (y0 + y1) / 2 - 4, Anim.alpha(0xFFE06060, fade));
		}
		if (glow > 0.01F) {
			graphics.fill(x0, y0, x1, y1, Anim.alpha(0x30FFFFFF, glow * 0.4F));
		}
		float flash = this.pressFlash("tile" + index);
		if (flash > 0.0F) {
			graphics.fill(x0, y0, x1, y1, Anim.alpha(0x80FFFFFF, flash));
		}
		// Name strip along the bottom.
		int strip = 12;
		if (h > 24) {
			graphics.fill(x0, y1 - strip, x1, y1, Anim.alpha(0xB0000000, fade));
			int light = camera == null ? 0xFFE04040
				: alarm ? Theme.mix(0xFF601010, 0xFFFF3030, pulse(3.0F))
				: camera.isScanning() ? Theme.mix(0xFF8A6020, 0xFFFFB040, pulse(1.2F)) : 0xFF40D070;
			graphics.fill(x0 + 4, y1 - 8, x0 + 8, y1 - 4, Anim.alpha(light, fade));
			String number = Integer.toString(index + 1);
			graphics.text(this.font, number, x0 + 12, y1 - 10, Anim.alpha(Theme.accent(), fade), false);
			String name = camera == null ? Component.translatable("screen.blockwatch.no_signal").getString()
				: camera.hasCustomName() ? camera.getDisplayName() : Component.translatable("screen.blockwatch.unnamed_camera").getString();
			int nameLeft = x0 + 12 + this.font.width(number) + 6;
			this.textFit(graphics, name, nameLeft, y1 - 10, x1 - 4 - nameLeft, Anim.alpha(camera == null ? 0xFFE06060 : Theme.TEXT, fade));
		}
		if (switchOn) {
			this.tileSwitchOn(graphics, x0, y0, x1, y1, appear);
		}
	}

	/** A feed picture (2:1) cropped to fill the rectangle without stretching. */
	private void blitFeed(GuiGraphicsExtractor graphics, Identifier picture, int x0, int y0, int x1, int y1) {
		float aspect = (x1 - x0) / (float) Math.max(1, y1 - y0);
		float u0 = 0.0F, u1 = 1.0F, crop = 0.0F;
		if (aspect < 2.0F) {
			float keep = aspect / 2.0F;
			u0 = (1.0F - keep) / 2.0F;
			u1 = 1.0F - u0;
		} else {
			crop = (1.0F - 2.0F / aspect) / 2.0F;
		}
		boolean flip = BlockwatchConfig.get().flipFeedVertically;
		graphics.blit(picture, x0, y0, x1, y1, u0, u1, flip ? crop : 1.0F - crop, flip ? 1.0F - crop : crop);
	}

	/** Like a little screen switching on: a bright line across the middle, then the picture opening out from it. */
	private void tileSwitchOn(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, float p) {
		if (p >= 1.0F) {
			return;
		}
		float across = Anim.easeOut(Anim.phase(p, 0.0F, 0.35F));
		float open = Anim.easeInOut(Anim.phase(p, 0.35F, 1.0F));
		int mid = (y0 + y1) / 2;
		int half = Math.round((y1 - y0) / 2.0F * open);
		graphics.fill(x0, y0, x1, mid - half, 0xFF000000);
		graphics.fill(x0, mid + half, x1, y1, 0xFF000000);
		int cx = (x0 + x1) / 2;
		int line = Math.round((x1 - x0) / 2.0F * across);
		graphics.fill(cx - line, mid - Math.max(1, half), cx + line, mid + Math.max(1, half), Anim.alpha(Theme.mix(Theme.accent(), 0xFFFFFFFF, 0.6F), 1.0F - open));
	}

	private void textFit(GuiGraphicsExtractor graphics, String text, int x, int y, int room, int color) {
		if (room <= 6) {
			return;
		}
		if (this.font.width(text) > room) {
			text = this.font.plainSubstrByWidth(text, Math.max(0, room - this.font.width("..."))) + "...";
		}
		graphics.text(this.font, text, x, y, color, false);
	}

	/** Tiles cascade in after a layout change, one after another. */
	private float tileAppear(int order) {
		return Anim.phase(this.sinceLayout() - order * 70L, 0.0F, 380.0F);
	}

	/** The split layout's list: a header, live tiles that scroll smoothly, and a thin scrollbar. */
	private void drawSideList(GuiGraphicsExtractor graphics) {
		int[] side = this.sideRect();
		int[] list = this.listRect();
		List<Integer> entries = this.sideEntries();
		float header = Anim.phase(this.sinceLayout(), 0.0F, 300.0F);
		if (Anim.visible(header)) {
			String title = Component.translatable("screen.blockwatch.console.cameras").getString();
			graphics.text(this.font, title, side[0], side[1] + 1, Anim.alpha(Theme.TEXT_DIM, header), false);
			if (!entries.isEmpty()) {
				int first = this.listScroll + 1;
				int last = Math.min(entries.size(), this.listScroll + this.visibleEntries());
				String range = Component.translatable("screen.blockwatch.console.range", first, last, entries.size()).getString();
				graphics.text(this.font, range, side[2] - this.font.width(range), side[1] + 1, Anim.alpha(Theme.TEXT_DIM, header), false);
			}
			// A short accent tick under the title.
			int tick = Math.round(16 * Anim.easeOut(header));
			graphics.fill(side[0], side[1] + 10, side[0] + tick, side[1] + 11, Anim.alpha(Theme.accent(), header));
		}
		if (entries.isEmpty()) {
			return;
		}
		graphics.enableScissor(list[0] - 1, list[1] - 1, list[2] + 1, list[3] + 1);
		for (int r = 0; r < entries.size(); r++) {
			int[] rect = this.entryRect(r - this.shownScroll);
			if (rect[2] < list[0] - 1 || rect[0] > list[2] + 1) {
				continue;
			}
			float appear = this.tileAppear(Math.max(0, r - this.listScroll));
			// Rise in from below as it switches on.
			int slide = Math.round((1.0F - Anim.easeOut(Math.min(1.0F, appear * 1.6F))) * 16.0F);
			this.drawTile(graphics, entries.get(r), rect[0], rect[1] + slide, rect[2], rect[3] + slide, appear, true);
		}
		graphics.disableScissor();
		// Scrollbar along the bottom, only when there's more than fits (scroll over the strip).
		int max = this.maxListScroll();
		if (max > 0) {
			int trackY = list[3] + 3;
			int trackW = list[2] - list[0];
			int thumbW = Math.max(12, Math.round(trackW * this.visibleEntries() / (float) entries.size()));
			int thumbX = list[0] + Math.round((trackW - thumbW) * (this.shownScroll / max));
			graphics.fill(list[0], trackY, list[2], trackY + 1, Anim.alpha(Theme.PANEL_EDGE, header));
			graphics.fill(thumbX, trackY, thumbX + thumbW, trackY + 1, Anim.alpha(Theme.accent(), header));
		}
	}

	/** Every camera at once. The selected one is the live main view; the others are tiles. */
	private void drawGrid(GuiGraphicsExtractor graphics) {
		int count = this.cameras().size();
		for (int i = 0; i < count; i++) {
			if (i == this.selected) {
				continue;
			}
			int[] rect = this.gridRect(i, count);
			float appear = this.tileAppear(i);
			// Tiles grow slightly into place from their centre.
			float grow = 0.92F + 0.08F * Anim.easeOut(Math.min(1.0F, appear * 1.4F));
			int cx = (rect[0] + rect[2]) / 2;
			int cy = (rect[1] + rect[3]) / 2;
			int hw = Math.round((rect[2] - rect[0]) / 2.0F * grow);
			int hh = Math.round((rect[3] - rect[1]) / 2.0F * grow);
			// Grid tiles are already-live screens: they just fade and settle in, with no switch-on.
			this.drawTile(graphics, i, cx - hw, cy - hh, cx + hw, cy + hh, appear, false);
		}
	}

	// ---- Inspector: the selected camera's settings, modules, motion alarm, controls and access ----

	/** A clickable cell in the inspector (action may be null for a label-only cell with a hint). */
	private record Item(String id, int x0, int y0, int x1, int y1, String label, @Nullable String right, boolean lit, int color,
		@Nullable Runnable action, @Nullable String hint) {
		boolean contains(double x, double y) {
			return x >= this.x0 && x < this.x1 && y >= this.y0 && y < this.y1;
		}
	}

	/** A line of plain text in the inspector. */
	private record Text(int x, int y, String text, int color, int room) {
	}

	private static final int ROW = 14;

	/** What each camera's alarm last triggered on, so switching it off and on again keeps the choice (this session). */
	private static final java.util.Map<BlockPos, CameraBlockEntity.MotionMode> LAST_TRIGGER = new java.util.HashMap<>();

	private String tr(String key, Object... args) {
		return Component.translatable(key, args).getString();
	}

	private static int moduleColor(com.blockwatch.block.entity.ConsoleModule module) {
		return switch (module) {
			case THERMAL -> 0xFFFFA030;
			case NIGHT_VISION -> 0xFF70FF70;
			case ALERT -> Theme.ALARM;
			default -> Theme.accent();
		};
	}

	/** The inspector's cells, laid out for this frame (drawing and clicks both use this). */
	private List<Item> inspectorItems() {
		List<Item> items = new ArrayList<>();
		this.layoutInspector(items, null);
		return items;
	}

	/** Lays the inspector out into cells and text lines (scrolled); returns the y below the last line. */
	private int layoutInspector(List<Item> items, @Nullable List<Text> texts) {
		int y = this.layoutInspectorRaw(items, texts);
		int[] r = this.inspectorRect();
		this.inspectorMaxScroll = Math.max(0, y + Math.round(this.shownInspectorScroll) - (r[3] - 6));
		return y;
	}

	/** A cell is only live when it's fully inside the panel (not scrolled partly out of view). */
	private boolean itemVisible(Item item) {
		int[] r = this.inspectorRect();
		return item.y0() >= r[1] + 2 && item.y1() <= r[3] - 2;
	}

	private int layoutInspectorRaw(List<Item> items, @Nullable List<Text> texts) {
		int[] r = this.inspectorRect();
		int x0 = r[0] + 8;
		int x1 = r[2] - 8;
		int w = x1 - x0;
		int y = r[1] + 8 - Math.round(this.shownInspectorScroll);
		CameraBlockEntity camera = this.cameraEntity();
		ConsoleBlockEntity console = this.consoleEntity();
		List<Text> out = texts != null ? texts : new ArrayList<>();

		// Camera number and name.
		out.add(new Text(x0, y, this.tr("screen.blockwatch.console.inspector.camera", this.selected + 1), Theme.accent(), w));
		y += 11;
		String name = camera == null ? this.tr("screen.blockwatch.no_signal")
			: camera.hasCustomName() ? camera.getDisplayName() : this.tr("screen.blockwatch.unnamed_camera");
		out.add(new Text(x0, y, name, camera == null ? 0xFFE06060 : Theme.TEXT, w));
		y += 12;
		if (camera != null && this.aimLoaded) {
			out.add(new Text(x0, y, String.format("FOV %d°  %.1fx   %s", Math.round(this.fov), 70.0F / this.fov, CameraBlockEntity.compass(this.yaw)), 0xFF9AAAB6, w));
			y += 11;
		}
		if (camera != null && camera.isJammed()) {
			out.add(new Text(x0, y, this.tr("screen.blockwatch.console.inspector.jammed"), 0xFFFFB347, w));
			y += 11;
		}
		y += 6;
		if (camera == null || console == null) {
			return y;
		}
		BlockPos pos = this.camera;

		// Modules: per-camera switches, then what covers every camera.
		out.add(new Text(x0, y, this.tr("screen.blockwatch.console.inspector.modules"), Theme.TEXT_DIM, w));
		y += 12;
		boolean anyModule = false;
		List<String> wide = new ArrayList<>();
		for (com.blockwatch.block.entity.ConsoleModule module : console.getModules()) {
			if (!module.perCamera()) {
				wide.add(this.tr("screen.blockwatch.console.button.module." + module.id()));
				continue;
			}
			anyModule = true;
			boolean on = console.moduleOn(pos, module);
			String label = this.tr("screen.blockwatch.console.button.module." + module.id());
			String key = console.getSlot(0) == module ? "Z" : "X";
			items.add(new Item("module." + module.id(), x0, y, x1, y + ROW - 2, label, on ? this.tr("screen.blockwatch.on") : this.tr("screen.blockwatch.off"),
				on, moduleColor(module), () -> ClientPlayNetworking.send(new com.blockwatch.network.ConsoleModuleTogglePayload(this.console, pos, module.id(), !on)),
				this.tr(on ? "screen.blockwatch.console.hint.module_on" : "screen.blockwatch.console.hint.module_off",
					Component.translatable("item.blockwatch." + module.id() + "_module"), key)));
			y += ROW;
		}
		if (!wide.isEmpty()) {
			out.add(new Text(x0, y + 1, this.tr("screen.blockwatch.console.inspector.all_cameras", String.join(" · ", wide)), 0xFF6F8290, w));
			y += 12;
		} else if (!anyModule) {
			out.add(new Text(x0, y + 1, this.tr("screen.blockwatch.console.inspector.no_modules"), 0xFF52616C, w));
			y += 12;
		}
		y += 6;

		// Motion alarm: an ARMED/OFF switch; while armed, one bar picks what sets it off. Then screen warnings on/off.
		out.add(new Text(x0, y, this.tr("screen.blockwatch.camera.motion").toUpperCase(java.util.Locale.ROOT), Theme.TEXT_DIM, w));
		y += 12;
		CameraBlockEntity.MotionMode current = camera.getMotionMode();
		boolean armed = current != CameraBlockEntity.MotionMode.OFF;
		if (armed) {
			LAST_TRIGGER.put(pos.immutable(), current);
		}
		CameraBlockEntity.MotionMode rearm = LAST_TRIGGER.getOrDefault(pos, CameraBlockEntity.MotionMode.PLAYERS);
		items.add(new Item("motion.arm", x0, y, x1, y + ROW - 2,
			this.tr(armed ? "screen.blockwatch.console.motion.armed" : "screen.blockwatch.console.motion.disarmed"),
			armed ? this.tr("screen.blockwatch.on") : this.tr("screen.blockwatch.off"), armed, Theme.ALARM,
			() -> ClientPlayNetworking.send(new com.blockwatch.network.ConsoleMotionPayload(this.console, pos,
				(armed ? CameraBlockEntity.MotionMode.OFF : rearm).ordinal())),
			this.tr(armed ? "screen.blockwatch.console.hint.motion_disarm" : "screen.blockwatch.console.hint.motion_arm")));
		y += ROW;
		if (armed) {
			out.add(new Text(x0 + 2, y + 1, this.tr("screen.blockwatch.console.motion.triggers"), 0xFF6F8290, w));
			y += 11;
			CameraBlockEntity.MotionMode[] triggers = {CameraBlockEntity.MotionMode.PLAYERS, CameraBlockEntity.MotionMode.HOSTILE, CameraBlockEntity.MotionMode.ALL};
			for (int i = 0; i < triggers.length; i++) {
				CameraBlockEntity.MotionMode mode = triggers[i];
				// One connected bar: segments touch, so it reads as a single "pick one" control.
				int sx0 = x0 + w * i / triggers.length;
				int sx1 = x0 + w * (i + 1) / triggers.length;
				items.add(new Item("motion." + mode.name(), sx0, y, sx1, y + ROW - 2,
					this.tr("screen.blockwatch.console.motion." + mode.name().toLowerCase(java.util.Locale.ROOT)), null, mode == current, Theme.ALARM,
					mode == current ? null : () -> ClientPlayNetworking.send(new com.blockwatch.network.ConsoleMotionPayload(this.console, pos, mode.ordinal())),
					this.tr("screen.blockwatch.console.hint.motion." + mode.name().toLowerCase(java.util.Locale.ROOT))));
			}
			y += ROW;
		}
		y += 3;
		boolean muted = this.muted(pos);
		items.add(new Item("alerts", x0, y, x1, y + ROW - 2, this.tr("screen.blockwatch.console.inspector.warnings"),
			muted ? this.tr("screen.blockwatch.off") : this.tr("screen.blockwatch.on"), !muted, Theme.accent(), this::toggleMute,
			this.tr("screen.blockwatch.console.hint.alerts", "M")));
		y += ROW + 6;

		// Controls.
		out.add(new Text(x0, y, this.tr("screen.blockwatch.console.inspector.controls"), Theme.TEXT_DIM, w));
		y += 12;
		items.add(new Item("scan", x0, y, x1, y + ROW - 2, this.label(ConsoleButton.SCAN), "S", this.scanning(), Theme.accent(),
			() -> this.setScan(!this.scanning()), this.tr("screen.blockwatch.console.hint.scan", "S")));
		y += ROW;
		if (camera.isTracking()) {
			String lock = this.label(ConsoleButton.LOCK);
			if (this.lockedOn()) {
				net.minecraft.world.entity.Entity locked = this.lockedEntityId >= 0 && this.minecraft.level != null ? this.minecraft.level.getEntity(this.lockedEntityId) : null;
				lock = locked != null
					? this.tr("screen.blockwatch.console.locked", locked instanceof net.minecraft.world.entity.player.Player ? locked.getName().getString().toUpperCase(java.util.Locale.ROOT)
						: locked.getType().getDescription().getString().toUpperCase(java.util.Locale.ROOT))
					: this.tr("screen.blockwatch.console.searching");
			}
			items.add(new Item("lock", x0, y, x1, y + ROW - 2, lock, "L", this.lockedOn(), Theme.LOCK,
				() -> this.setLockOn(!this.lockedOn()), this.tr("screen.blockwatch.console.hint.lock", "L")));
			y += ROW;
		}
		if (camera.hasModule(com.blockwatch.block.entity.ConsoleModule.PLAYBACK)) {
			items.add(new Item("replay", x0, y, x1, y + ROW - 2, this.label(ConsoleButton.REPLAY), "R", this.replay, 0xFFFFB040,
				this::toggleReplay, this.tr("screen.blockwatch.console.hint.replay", "R")));
			y += ROW;
		}
		y += 6;

		// Access.
		out.add(new Text(x0, y, this.tr("screen.blockwatch.console.inspector.access"), Theme.TEXT_DIM, w));
		y += 12;
		String owner = console.owner() == null ? this.tr("screen.blockwatch.console.inspector.unowned")
			: this.tr("screen.blockwatch.console.inspector.owner", console.ownerName());
		out.add(new Text(x0, y, owner, 0xFF9AAAB6, w));
		y += 11;
		out.add(new Text(x0, y, this.tr("screen.blockwatch.console.inspector.cards", console.cardsKeyed()), 0xFF9AAAB6, w));
		y += 11;
		return y;
	}

	private void drawInspector(GuiGraphicsExtractor graphics) {
		boolean full = Layout.current() == Layout.FULL;
		this.inspectorShownValue = this.approach(this.inspectorShownValue, this.inspectorShown() ? 1.0F : 0.0F, 14.0F);
		float p = Math.min(this.inspectorShownValue, Anim.easeOut(this.chrome(150L, 550L)));
		if (!Anim.visible(p)) {
			return;
		}
		int[] r = this.inspectorRect();
		int slide = Math.round((1.0F - Anim.easeOut(p)) * 16.0F) * (this.inspectorOnLeft() ? -1 : 1);
		graphics.pose().pushMatrix();
		graphics.pose().translate(slide, 0.0F);
		graphics.fill(r[0], r[1], r[2], r[3], Anim.alpha(full ? 0xE60A1116 : 0xF00A1116, p));
		graphics.fill(r[0], r[1], r[2], r[1] + 1, Anim.alpha(Theme.accent(), p));
		graphics.fill(r[0], r[3] - 1, r[2], r[3], Anim.alpha(Theme.PANEL_EDGE, p));
		graphics.fill(r[0], r[1], r[0] + 1, r[3], Anim.alpha(Theme.PANEL_EDGE, p));
		graphics.fill(r[2] - 1, r[1], r[2], r[3], Anim.alpha(Theme.PANEL_EDGE, p));

		List<Item> items = new ArrayList<>();
		List<Text> texts = new ArrayList<>();
		this.layoutInspector(items, texts);
		graphics.enableScissor(r[0], r[1], r[2], r[3]);
		for (Text text : texts) {
			if (text.y() + 9 > r[3] || text.y() < r[1] + 2) {
				continue;
			}
			this.textFit(graphics, text.text(), text.x(), text.y(), text.room(), Anim.alpha(text.color(), p));
		}
		for (int i = 0; i < items.size(); i++) {
			Item item = items.get(i);
			if (item.y1() > r[3] - 2 || item.y0() < r[1] + 2) {
				continue;
			}
			float pop = Math.min(p, Anim.easeOut(this.chrome(350L + i * 40L, 650L + i * 40L)));
			boolean hovered = item.action() != null && item.contains(this.lastMouseX - slide, this.lastMouseY);
			float glow = this.hover("insp." + item.id(), hovered);
			float lit = this.approach(this.hovers.getOrDefault("insplit." + item.id(), item.lit() ? 1.0F : 0.0F), item.lit() ? 1.0F : 0.0F, 14.0F);
			this.hovers.put("insplit." + item.id(), lit);
			int edge = Theme.mix(Theme.mix(Theme.IDLE_EDGE, Theme.soft(), glow), item.color(), lit);
			int fill = Theme.mix(Theme.mix(0xFF0D151B, 0xFF1C2830, glow), Theme.mix(0xFF0D151B, item.color(), 0.22F), lit);
			graphics.fill(item.x0(), item.y0(), item.x1(), item.y1(), Anim.alpha(fill, pop));
			graphics.fill(item.x0(), item.y0(), item.x0() + 1, item.y1(), Anim.alpha(edge, pop));
			graphics.fill(item.x0(), item.y1() - 1, item.x1(), item.y1(), Anim.alpha(Theme.mix(Theme.PANEL_EDGE, item.color(), lit * 0.7F), pop));
			float flash = this.pressFlash(item.id());
			if (flash > 0.0F) {
				graphics.fill(item.x0(), item.y0(), item.x1(), item.y1(), Anim.alpha(0x80FFFFFF, flash));
			}
			int textColor = Theme.mix(0xFF9AAAB6, Theme.TEXT, Math.max(lit, glow));
			int rightWidth = item.right() == null ? 0 : this.font.width(item.right()) + 6;
			this.textFit(graphics, item.label(), item.x0() + 5, item.y0() + 3, item.x1() - item.x0() - 8 - rightWidth, Anim.alpha(textColor, pop));
			if (item.right() != null) {
				graphics.text(this.font, item.right(), item.x1() - 4 - this.font.width(item.right()), item.y0() + 3,
					Anim.alpha(Theme.mix(0xFF52616C, item.color(), lit), pop), false);
			}
		}
		graphics.disableScissor();
		if (this.inspectorMaxScroll > 0) {
			// A thin scrollbar down the panel's inner edge.
			int track = r[3] - r[1] - 8;
			int thumb = Math.max(10, track * track / (track + this.inspectorMaxScroll));
			int thumbY = r[1] + 4 + Math.round((track - thumb) * (this.shownInspectorScroll / this.inspectorMaxScroll));
			graphics.fill(r[2] - 3, r[1] + 4, r[2] - 2, r[1] + 4 + track, Anim.alpha(Theme.PANEL_EDGE, p));
			graphics.fill(r[2] - 3, thumbY, r[2] - 2, thumbY + thumb, Anim.alpha(Theme.accent(), p));
		}
		graphics.pose().popMatrix();
	}

	private float inspectorShownValue;
	private int inspectorScroll;
	private float shownInspectorScroll;
	private int inspectorMaxScroll;

	// ---- Site map: a tinted top-down map of the cameras' area, in every layout ----

	private static final int MAP_GAP = 6;
	private static final int MAP_HEADER = 13;
	private final SiteMap siteMap = new SiteMap();
	private float mapShown;

	/**
	 * The map's panel {x0, y0, x1, y1}, or null when it's switched off or there's no room. SPLIT and GRID put it at the
	 * top of the camera panel's column; FULL floats a smaller one over a bottom corner of the picture.
	 */
	private int[] mapPanelRect() {
		BlockwatchConfig config = BlockwatchConfig.get();
		if (!config.minimap || this.cameras().isEmpty()) {
			return null;
		}
		int sizeStep = "SMALL".equals(config.minimapSize) ? 0 : "LARGE".equals(config.minimapSize) ? 2 : 1;
		if (Layout.current() != Layout.FULL) {
			int[] column = this.columnRect();
			int w = column[2] - column[0];
			// The map is a square, so the panel is as tall as it is wide (less for the smaller sizes), up to 45% of the column.
			int side = Math.round((w - 10) * new float[] {0.6F, 0.8F, 1.0F}[sizeStep]);
			int h = Math.min(side + MAP_HEADER + 5, Math.round((column[3] - column[1]) * 0.45F));
			return h < 70 ? null : new int[] {column[0], column[1], column[2], column[1] + h};
		}
		int w = Mth.clamp(Math.round(this.width * new float[] {0.14F, 0.19F, 0.25F}[sizeStep]), 110, 300);
		int h = w - 10 + MAP_HEADER + 5;
		if (h > (this.barTop() - 4 * G) * 0.65F) {
			return null;
		}
		boolean left = switch (config.minimapCorner) {
			case "BOTTOM_LEFT" -> true;
			case "BOTTOM_RIGHT" -> false;
			default -> !this.inspectorOnLeft();
		};
		if (this.inspectorShown() && left == this.inspectorOnLeft()) {
			// The camera panel is open on that side.
			left = !left;
		}
		int bottom = this.barTop() - G - (this.replay ? 24 : 0);
		int x0 = left ? G : this.width - G - w;
		return new int[] {x0, bottom - h, x0 + w, bottom};
	}

	private boolean overMapPanel(double x, double y) {
		int[] r = this.mapPanelRect();
		return r != null && x >= r[0] && x < r[2] && y >= r[1] && y < r[3];
	}

	/** The camera whose square is under the point, or -1. */
	private int mapMarkerAt(double x, double y) {
		return this.overMapPanel(x, y) ? this.siteMap.markerAt(x, y) : -1;
	}

	private void drawMinimap(GuiGraphicsExtractor graphics) {
		int[] r = this.mapPanelRect();
		this.mapShown = this.approach(this.mapShown, r != null ? 1.0F : 0.0F, 12.0F);
		List<BlockPos> cameras = this.cameras();
		if (r == null || cameras.isEmpty() || this.minecraft.level == null) {
			return;
		}
		boolean full = Layout.current() == Layout.FULL;
		float p = Math.min(this.mapShown, Anim.easeOut(this.chrome(200L, 600L)));
		if (!Anim.visible(p)) {
			return;
		}
		BlockwatchConfig config = BlockwatchConfig.get();
		this.siteMap.update(this.minecraft.level, cameras, config.minimapSpan);
		int slide = full ? 0 : Math.round((1.0F - Anim.easeOut(p)) * 16.0F) * (this.inspectorOnLeft() ? -1 : 1);
		graphics.pose().pushMatrix();
		graphics.pose().translate(slide, 0.0F);
		graphics.fill(r[0], r[1], r[2], r[3], Anim.alpha(full ? 0xD00A1116 : 0xF00A1116, p));
		graphics.fill(r[0], r[1], r[2], r[1] + 1, Anim.alpha(Theme.accent(), p));
		graphics.fill(r[0], r[3] - 1, r[2], r[3], Anim.alpha(Theme.PANEL_EDGE, p));
		graphics.fill(r[0], r[1], r[0] + 1, r[3], Anim.alpha(Theme.PANEL_EDGE, p));
		graphics.fill(r[2] - 1, r[1], r[2], r[3], Anim.alpha(Theme.PANEL_EDGE, p));
		String title = this.tr("screen.blockwatch.console.map.title");
		graphics.text(this.font, title, r[0] + 6, r[1] + 4, Anim.alpha(Theme.TEXT_DIM, p), false);
		String size = this.siteMap.spanX() + " x " + this.siteMap.spanZ();
		if (this.font.width(title) + this.font.width(size) + 18 < r[2] - r[0]) {
			graphics.text(this.font, size, r[2] - 6 - this.font.width(size), r[1] + 4, Anim.alpha(0xFF52616C, p), false);
		}
		int[] states = new int[cameras.size()];
		for (int i = 0; i < states.length; i++) {
			CameraBlockEntity camera = this.cameraAt(cameras.get(i));
			states[i] = camera == null || camera.isJammed() ? 2 : this.alarmOn(camera, cameras.get(i)) ? 1 : 0;
		}
		// The map scans in a moment after its panel appears.
		float scan = Anim.phase(p, 0.3F, 1.0F);
		this.siteMap.draw(graphics, this.font, r[0] + 5, r[1] + MAP_HEADER, r[2] - 5, r[3] - 5, scan, this.selected, states, config.minimapLabels);
		graphics.pose().popMatrix();
	}

	// ---- Status chips (replaced by the inspector in 0.20) ----

	private record Chip(String id, String text, int color) {
	}

	/** What's switched on for this camera, as small chips in the view's bottom-left corner. */
	private List<Chip> chipList() {
		List<Chip> chips = new ArrayList<>();
		CameraBlockEntity source = this.cameraEntity();
		if (source == null || !this.aimLoaded) {
			return chips;
		}
		boolean minimal = BlockwatchConfig.get().minimalHud;
		int accent = Theme.accent();
		if (!minimal || this.fov < 69.5F) {
			chips.add(new Chip("fov", String.format("FOV %d°  %.1fx", Math.round(this.fov), 70.0F / this.fov), Theme.soft()));
		}
		if (this.scanning()) {
			chips.add(new Chip("scan", Component.translatable("screen.blockwatch.console.chip.scanning").getString(), accent));
		}
		if (source.isTracking() && !minimal) {
			chips.add(new Chip("tracking", Component.translatable("screen.blockwatch.console.tracking").getString(), accent));
		}
		if (source.hasModule(com.blockwatch.block.entity.ConsoleModule.NIGHT_VISION)) {
			chips.add(new Chip("nv", Component.translatable("screen.blockwatch.console.chip.night_vision").getString(), 0xFF8CFF8C));
		}
		if (this.lockedOn()) {
			net.minecraft.world.entity.Entity locked = this.lockedEntityId >= 0 && this.minecraft.level != null ? this.minecraft.level.getEntity(this.lockedEntityId) : null;
			String lock = locked != null
				? Component.translatable("screen.blockwatch.console.locked", locked instanceof net.minecraft.world.entity.player.Player ? locked.getName().getString().toUpperCase(java.util.Locale.ROOT)
					: locked.getType().getDescription().getString().toUpperCase(java.util.Locale.ROOT)).getString()
				: Component.translatable("screen.blockwatch.console.searching").getString();
			chips.add(new Chip("lock", lock, Theme.LOCK));
		}
		if (this.muted(this.camera)) {
			chips.add(new Chip("muted", Component.translatable("screen.blockwatch.console.chip.muted").getString(), 0xFFFF8080));
		}
		return chips;
	}

	private void drawChips(GuiGraphicsExtractor graphics) {
		float base = this.boot(900L, 1150L);
		List<Chip> list = this.chipList();
		java.util.Set<String> shown = new java.util.HashSet<>();
		for (Chip chip : list) {
			shown.add(chip.id());
		}
		// Chips ease in and out as things switch on and off.
		for (String id : List.copyOf(this.chips.keySet())) {
			if (!shown.contains(id)) {
				float v = this.approach(this.chips.get(id), 0.0F, 16.0F);
				if (v <= 0.0F) {
					this.chips.remove(id);
				} else {
					this.chips.put(id, v);
				}
			}
		}
		if (this.viewH < 60 || !Anim.visible(base)) {
			return;
		}
		int x = this.viewX + G;
		int y = this.viewY + this.viewH - G - 12;
		int right = this.viewRight() - G;
		for (int i = 0; i < list.size(); i++) {
			Chip chip = list.get(i);
			float v = this.approach(this.chips.getOrDefault(chip.id(), 0.0F), 1.0F, 16.0F);
			this.chips.put(chip.id(), v);
			float p = v * Anim.phase(base, i * 0.12F, Math.min(1.0F, i * 0.12F + 0.6F));
			if (!Anim.visible(p)) {
				continue;
			}
			int w = this.font.width(chip.text()) + 8;
			if (x + w > right) {
				break;
			}
			int slide = Math.round((1.0F - Anim.easeOut(p)) * -8.0F);
			int cx = x + slide;
			graphics.fill(cx, y, cx + w, y + 12, Anim.alpha(0xB0000000, p));
			graphics.fill(cx, y, cx + 1, y + 12, Anim.alpha(chip.color(), p));
			graphics.fill(cx, y + 11, cx + Math.round(w * Anim.easeOut(p)), y + 12, Anim.alpha(chip.color(), p * 0.6F));
			graphics.text(this.font, chip.text(), cx + 5, y + 2, Anim.alpha(chip.color(), p), false);
			x += Math.round((w + GAP) * Anim.easeOut(v));
		}
	}

	// ---- Bar ----

	private void drawBar(GuiGraphicsExtractor graphics) {
		float rise = Anim.easeOut(this.chrome(250L, 600L));
		if (!Anim.visible(rise)) {
			return;
		}
		int offset = Math.round((1.0F - rise) * BAR_H);
		int top = this.barTop() + offset;
		graphics.fill(0, top, this.width, this.height, Anim.alpha(Theme.PANEL, rise));
		graphics.fill(0, top, this.width, top + 1, Anim.alpha(Theme.PANEL_EDGE, rise));
		// An accent line draws out from the middle along the bar's top edge, then settles to a short marker.
		float line = this.chrome(400L, 900L);
		int cx = this.width / 2;
		int half = Math.round(this.width / 2.0F * Anim.easeOut(Math.min(1.0F, line * 2.0F)) * (1.0F - 0.9F * Anim.easeInOut(Anim.phase(line, 0.5F, 1.0F))));
		graphics.fill(cx - half, top, cx + half, top + 1, Anim.alpha(Theme.accent(), rise * 0.8F));
		int[] tabsSpan = Layout.current() == Layout.FULL ? this.drawTabs(graphics, offset) : new int[] {G, G - GAP};
		int buttonsLeft = this.drawButtons(graphics, offset);
		this.drawHint(graphics, tabsSpan, buttonsLeft, offset);
	}

	/** Returns {left, right} of the tabs. */
	private int[] drawTabs(GuiGraphicsExtractor graphics, int offset) {
		List<BlockPos> cameras = this.cameras();
		int y = this.controlTop() + offset;
		int hoveredTab = this.tabAt(this.lastMouseX, this.lastMouseY);
		// The underline glides to the selected tab.
		float target = this.tabLeft(this.selected);
		this.indicatorX = this.approach(this.indicatorX, target, 16.0F);
		for (int i = 0; i < cameras.size(); i++) {
			float pop = this.chrome(450L + i * 45L, 700L + i * 45L);
			if (!Anim.visible(pop)) {
				continue;
			}
			int x = this.tabLeft(i);
			boolean current = i == this.selected;
			float glow = this.hover("tab" + i, hoveredTab == i);
			CameraBlockEntity camera = this.cameraAt(cameras.get(i));
			boolean present = camera != null;
			boolean alarm = this.alarmOn(camera, cameras.get(i));
			int lift = Math.round((1.0F - Anim.easeOutBack(pop)) * 6.0F) - Math.round(glow);
			int fill = current ? Theme.deep() : Theme.mix(0xFF000000, 0xFF1C2830, glow);
			graphics.fill(x, y + lift, x + TAB_W, y + CTRL_H + lift, Anim.alpha(fill, pop));
			graphics.fill(x, y + lift, x + TAB_W, y + lift + 1, Anim.alpha(Theme.mix(Theme.PANEL_EDGE, Theme.soft(), glow), pop));
			float flash = this.pressFlash("tab" + i);
			if (flash > 0.0F) {
				graphics.fill(x, y + lift, x + TAB_W, y + CTRL_H + lift, Anim.alpha(0x80FFFFFF, flash));
			}
			String label = Integer.toString(i + 1);
			int color = alarm ? Theme.mix(0xFFFFFFFF, Theme.ALARM, pulse(2.0F)) : present ? (current ? Theme.TEXT : Theme.mix(0xFF9AAAB6, Theme.TEXT, glow)) : 0xFFE06060;
			graphics.text(this.font, label, x + (TAB_W - this.font.width(label) + 1) / 2, y + 4 + lift, Anim.alpha(color, pop), false);
			if (alarm) {
				// A red dot in the corner, for when it isn't your turn to look.
				graphics.fill(x + TAB_W - 4, y + 2 + lift, x + TAB_W - 2, y + 4 + lift, Anim.alpha(Theme.ALARM, pop));
			}
		}
		if (!cameras.isEmpty()) {
			float shown = this.chrome(700L, 900L);
			int ix = Math.round(this.indicatorX);
			graphics.fill(ix, y + CTRL_H - 2, ix + TAB_W, y + CTRL_H, Anim.alpha(Theme.accent(), shown));
		}
		return new int[] {G, this.tabLeft(cameras.size()) - GAP};
	}

	/** Returns the left edge of the buttons. */
	private int drawButtons(GuiGraphicsExtractor graphics, int offset) {
		List<ConsoleButton> buttons = this.buttons();
		int[][] spans = this.buttonSpans();
		boolean compact = this.compactBar();
		int y = this.controlTop() + offset;
		ConsoleButton hovered = this.buttonAt(this.lastMouseX, this.lastMouseY);
		for (int i = 0; i < buttons.size(); i++) {
			ConsoleButton button = buttons.get(i);
			// Pop in from the right end, one after another.
			int order = buttons.size() - 1 - i;
			float pop = this.chrome(500L + order * 45L, 750L + order * 45L);
			if (!Anim.visible(pop)) {
				continue;
			}
			int x0 = spans[i][0];
			int x1 = spans[i][1];
			boolean lit = this.lit(button);
			float glow = this.hover(button.name(), hovered == button);
			float on = this.approachLit(button, lit);
			int litColor = litColor(button);
			int lift = Math.round((1.0F - Anim.easeOutBack(pop)) * 6.0F) - Math.round(glow);
			int fill = Theme.mix(Theme.mix(0xFF000000, 0xFF1C2830, glow), Theme.mix(litColor, 0xFF000000, 0.75F), on);
			graphics.fill(x0, y + lift, x1, y + CTRL_H + lift, Anim.alpha(fill, pop));
			int edge = Theme.mix(Theme.mix(Theme.IDLE_EDGE, Theme.soft(), glow), litColor, on);
			// Outline: bright along the bottom, faint elsewhere.
			graphics.fill(x0, y + CTRL_H - 1 + lift, x1, y + CTRL_H + lift, Anim.alpha(edge, pop));
			graphics.fill(x0, y + lift, x1, y + lift + 1, Anim.alpha(edge, pop * 0.35F));
			graphics.fill(x0, y + lift, x0 + 1, y + CTRL_H + lift, Anim.alpha(edge, pop * 0.35F));
			graphics.fill(x1 - 1, y + lift, x1, y + CTRL_H + lift, Anim.alpha(edge, pop * 0.35F));
			float flash = this.pressFlash(button.name());
			if (flash > 0.0F) {
				graphics.fill(x0, y + lift, x1, y + CTRL_H + lift, Anim.alpha(0x80FFFFFF, flash));
			}
			int textColor = Theme.mix(Theme.mix(0xFFD0DAE0, Theme.TEXT, glow), Theme.mix(litColor, 0xFFFFFFFF, 0.35F), on);
			String text = compact ? keyFor(button) : this.label(button);
			int textX = x0 + (x1 - x0 - this.font.width(text) + 1) / 2;
			if (button == ConsoleButton.VIEW && !compact) {
				textX += 6;
				this.drawLayoutIcon(graphics, textX - 13, y + 4 + lift, Anim.alpha(textColor, pop));
			}
			graphics.text(this.font, text, textX, y + 4 + lift, Anim.alpha(textColor, pop), false);
		}
		return buttons.isEmpty() ? this.width - G : spans[0][0];
	}

	private final Map<ConsoleButton, Float> litShown = new java.util.EnumMap<>(ConsoleButton.class);

	/** Switched-on colour fades in and out rather than snapping. */
	private float approachLit(ConsoleButton button, boolean lit) {
		float value = this.approach(this.litShown.getOrDefault(button, lit ? 1.0F : 0.0F), lit ? 1.0F : 0.0F, 14.0F);
		this.litShown.put(button, value);
		return value;
	}

	/** A tiny picture of the current layout (9x8): one big box, a box and a list, or four boxes. */
	private void drawLayoutIcon(GuiGraphicsExtractor graphics, int x, int y, int color) {
		switch (Layout.current()) {
			case FULL -> this.outline(graphics, x, y, x + 9, y + 8, color);
			case SPLIT -> {
				this.outline(graphics, x, y, x + 6, y + 8, color);
				graphics.fill(x + 7, y, x + 9, y + 2, color);
				graphics.fill(x + 7, y + 3, x + 9, y + 5, color);
				graphics.fill(x + 7, y + 6, x + 9, y + 8, color);
			}
			case GRID -> {
				graphics.fill(x, y, x + 4, y + 3, color);
				graphics.fill(x + 5, y, x + 9, y + 3, color);
				graphics.fill(x, y + 5, x + 4, y + 8, color);
				graphics.fill(x + 5, y + 5, x + 9, y + 8, color);
			}
		}
	}

	private void outline(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color) {
		graphics.fill(x0, y0, x1, y0 + 1, color);
		graphics.fill(x0, y1 - 1, x1, y1, color);
		graphics.fill(x0, y0, x0 + 1, y1, color);
		graphics.fill(x1 - 1, y0, x1, y1, color);
	}

	/** What the thing under the mouse does, in the middle of the bar. */
	private String currentHint() {
		if (this.overInspector(this.lastMouseX, this.lastMouseY)) {
			for (Item item : this.inspectorItems()) {
				if (item.hint() != null && this.itemVisible(item) && item.contains(this.lastMouseX, this.lastMouseY)) {
					return item.hint();
				}
			}
		}
		ConsoleButton button = this.buttonAt(this.lastMouseX, this.lastMouseY);
		if (button != null) {
			com.blockwatch.block.entity.ConsoleModule module = this.moduleFor(button);
			if (module != null) {
				return Component.translatable(this.moduleOn(button) ? "screen.blockwatch.console.hint.module_on" : "screen.blockwatch.console.hint.module_off",
					Component.translatable("item.blockwatch." + module.id() + "_module"), keyFor(button)).getString();
			}
			return Component.translatable("screen.blockwatch.console.hint." + button.name().toLowerCase(java.util.Locale.ROOT), keyFor(button)).getString();
		}
		int tab = this.tabAt(this.lastMouseX, this.lastMouseY);
		if (tab < 0) {
			tab = this.tileAt(this.lastMouseX, this.lastMouseY);
		}
		if (tab < 0) {
			tab = this.mapMarkerAt(this.lastMouseX, this.lastMouseY);
		}
		if (tab >= 0 && tab < this.cameras().size()) {
			CameraBlockEntity camera = this.cameraAt(this.cameras().get(tab));
			String name = camera == null ? Component.translatable("screen.blockwatch.no_signal").getString()
				: camera.hasCustomName() ? camera.getDisplayName() : Component.translatable("screen.blockwatch.unnamed_camera").getString();
			return Component.translatable("screen.blockwatch.console.hint.camera", tab + 1, name).getString();
		}
		if (this.replay) {
			return Component.translatable("screen.blockwatch.console.replay_help").getString();
		}
		return Component.translatable(Layout.current() == Layout.FULL ? "screen.blockwatch.console.hint.default_full" : "screen.blockwatch.console.hint.default").getString();
	}

	private void drawHint(GuiGraphicsExtractor graphics, int[] tabs, int buttonsLeft, int offset) {
		float shown = this.chrome(900L, 1150L);
		String hint = this.currentHint();
		if (!hint.equals(this.hintText)) {
			this.hintText = hint;
			this.hintChangedAt = Util.getMillis();
		}
		float fresh = Anim.enabled() ? Anim.phase(Util.getMillis() - this.hintChangedAt, 0.0F, 160.0F) : 1.0F;
		int left = tabs[1] + G;
		int right = buttonsLeft - G;
		int room = right - left;
		if (room < 50 || !Anim.visible(shown * fresh)) {
			return;
		}
		String text = hint;
		if (this.font.width(text) > room) {
			text = this.font.plainSubstrByWidth(text, Math.max(0, room - this.font.width("..."))) + "...";
		}
		int x = left + (room - this.font.width(text)) / 2;
		int rise = Math.round((1.0F - Anim.easeOut(fresh)) * 3.0F);
		graphics.text(this.font, text, x, this.controlTop() + 4 + offset + rise, Anim.alpha(0xFF8FA2AE, shown * fresh), false);
	}

	/** A recorded frame, cropped to the view's shape. */
	private void drawReplayFrame(GuiGraphicsExtractor graphics) {
		com.blockwatch.client.feed.PlaybackRecorder.Recording recording = this.recording();
		Identifier frame = recording != null ? recording.frame(this.replayBack) : null;
		if (frame == null) {
			return;
		}
		this.blitFeed(graphics, frame, this.viewX, this.viewY, this.viewRight(), this.viewY + this.viewH);
		// Old-tape tint, so it's obvious this isn't live.
		graphics.fill(this.viewX, this.viewY, this.viewRight(), this.viewY + this.viewH, 0x22FFB040);
	}

	/** While replaying: the minute of recording, red where the alarm went off, and where you are in it. */
	private void drawTimeline(GuiGraphicsExtractor graphics) {
		com.blockwatch.client.feed.PlaybackRecorder.Recording recording = this.recording();
		if (!this.replay || recording == null) {
			return;
		}
		int left = this.timelineLeft();
		int right = this.timelineRight();
		int top = this.timelineTop();
		int seconds = com.blockwatch.client.feed.PlaybackRecorder.SECONDS;
		float slot = (right - left) / (float) seconds;
		graphics.fill(left - 2, top - 2, right + 2, top + 8, 0xB0000000);
		for (int back = 0; back < recording.length(); back++) {
			int x1 = Math.round(right - back * slot);
			int x0 = Math.round(right - (back + 1) * slot);
			int color = recording.motionAt(back) ? Theme.ALARM : Theme.mix(Theme.accent(), 0xFF000000, 0.55F);
			graphics.fill(x0 + 1, top, x1, top + 6, color);
		}
		int cursor = Math.round(right - (this.replayBack + 0.5F) * slot);
		graphics.fill(cursor - 1, top - 4, cursor + 1, top + 10, Theme.LOCK);
		String label = Component.translatable(this.replayPlaying ? "screen.blockwatch.console.replay_playing" : "screen.blockwatch.console.replay_paused",
			this.replayBack == 0 ? "0" : "-" + this.replayBack).getString();
		boolean blink = (Util.getMillis() / 500L) % 2L == 0L;
		graphics.text(this.font, (blink ? "● " : "  ") + label, left, top - 14, 0xFFFFB040, true);
	}

	@Override
	protected @Nullable String hint() {
		// The bar does this job.
		return null;
	}

	@Override
	public void removed() {
		this.siteMap.close();
		this.sendAim(true);
		super.removed();
	}
}
