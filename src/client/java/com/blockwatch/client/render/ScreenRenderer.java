package com.blockwatch.client.render;

import com.blockwatch.Blockwatch;
import com.blockwatch.block.DeskMonitorBlock;
import com.blockwatch.block.LargeWallTvBlock;
import com.blockwatch.block.TvMount;
import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.block.entity.ScreenBlockEntity;
import com.blockwatch.client.anim.Anim;
import com.blockwatch.client.config.BlockwatchConfig;
import com.blockwatch.client.feed.FeedManager;
import com.blockwatch.client.feed.FeedRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Draws the picture on a desk monitor or wall TV: the camera's live feed with a caption strip,
 * or static with a status message when there is nothing to show. A large TV with two or more
 * cameras linked splits into four quarters.
 */
public class ScreenRenderer implements BlockEntityRenderer<ScreenBlockEntity, ScreenRenderer.State> {
	private static final Identifier STATIC = Blockwatch.id("textures/screen/static.png");
	private static final Identifier SOLID = Blockwatch.id("textures/screen/opaque.png");
	/** Length of the link animation; clearing plays it backwards. */
	private static final long ANIM_MILLIS = 1200L;
	/** Per screen quarter: which camera it showed last, and when that changed. Client only, never saved. */
	private static final Map<Long, Track> TRACKS = new HashMap<>();
	private static final int FULL_BRIGHT = 0xF000F0;
	private static final float FEED_ASPECT = 2.0F;

	/** Screen rectangles in model pixels, for a screen facing north. Left/right are as seen by the viewer. */
	private static final Rect MONITOR = new Rect(0.0F, 16.0F, 3.0F, 11.0F, 9.1F);
	/** The 2x1 TV is centred on its main block: its picture covers x -7.5..23.5. */
	private static final Rect TV = new Rect(-7.5F, 23.5F, 1.0F, 15.0F, 15.0F);
	/** Your large TV model: the picture covers x -16..32, y 2..26 at z 13, leaving a 1-pixel bottom bezel for the power button. */
	private static final Rect LARGE_TV = new Rect(-16.0F, 32.0F, 2.0F, 26.0F, 13.1F);
	/** The same TV mounted flat against the wall: the model sits 1.9 pixels further back. */
	private static final Rect LARGE_TV_FLUSH = new Rect(-16.0F, 32.0F, 2.0F, 26.0F, 15.0F);
	/** The tilted TV turns about this point (model pixels), as large_wall_tv_tilted.json does. */
	private static final float TILT_ORIGIN_Y = 1.0F;
	private static final float TILT_ORIGIN_Z = 14.1F;

	/** Gap between the quarters of a split screen, in model pixels. */
	private static final float QUARTER_GAP = 0.35F;

	public enum Mode {
		NOT_LINKED,
		NO_CAMERA,
		NO_SIGNAL,
		STANDBY,
		LIVE,
		SELF,
		SHADERS,
		/** A Signal Jammer is blocking the camera. */
		JAMMED
	}

	/** What one picture on the screen shows. A split large TV has four of these. */
	public static class Panel {
		Mode mode = Mode.NOT_LINKED;
		@Nullable Identifier picture;
		String name = "";
		String coords = "";
		String heading = "";
		/** 0..1 through a link (or, when clearing, unlink) animation; 1 means settled. */
		float anim = 1.0F;
		boolean clearing;
		/** The camera's motion sensor is going off. */
		boolean motion;
		boolean nightVision;
		/** Tracking boxes, when the camera has tracking. */
		java.util.List<com.blockwatch.client.feed.Tracking.Box> boxes = java.util.List.of();
		/** Heat shapes, when the camera has a Thermal Module (null without one). */
		java.util.@Nullable List<com.blockwatch.client.feed.Tracking.Box> heat = null;
	}

	/** What a screen quarter showed, to notice when it gets or loses a camera. */
	private static final class Track {
		@Nullable BlockPos camera;
		long changedAt;
		/** Shown while a clear animation plays, so the picture can fold away. */
		@Nullable BlockPos lastCamera;
		String lastName = "";
		String lastCoords = "";
		String lastHeading = "";
		/** Was the camera jammed last frame: when the jam ends, the picture switches back on. */
		boolean jammed;
	}

	public static class State extends BlockEntityRenderState {
		/** Degrees clockwise from north that the screen faces. */
		float angle;
		/** Shift of a hinged desk monitor, in model pixels (x east, z south). */
		float offsetX;
		float offsetZ;
		Rect screen = MONITOR;
		/** Degrees the picture tilts forward about the x axis (the tilted Large Wall TV); 0 otherwise. */
		float tilt;
		/** A corner TV's size: its frame is drawn here too, turned 45° into the corner. Null for other screens. */
		com.blockwatch.block.CornerTvBlock.@Nullable Size corner;
		/** 1 for a single picture, 4 for a screen split into quarters. */
		int panelCount = 1;
		final Panel[] panels = {new Panel(), new Panel(), new Panel(), new Panel()};
		long millis;
	}

	private record Rect(float minX, float maxX, float minY, float maxY, float z) {
		float width() {
			return this.maxX - this.minX;
		}

		float height() {
			return this.maxY - this.minY;
		}
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(
		ScreenBlockEntity screen, State state, float partialTicks, Vec3 cameraPosition, ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress
	) {
		BlockEntityRenderState.extractBase(screen, state, breakProgress);
		BlockState blockState = screen.getBlockState();
		state.offsetX = 0.0F;
		state.offsetZ = 0.0F;
		state.corner = null;
		if (blockState.getBlock() instanceof com.blockwatch.block.CornerTvBlock cornerTv) {
			Direction facing = blockState.getValue(HorizontalDirectionalBlock.FACING);
			state.angle = com.blockwatch.block.CornerTvBlock.turns(facing) * 90.0F;
			state.corner = cornerTv.size();
			state.screen = cornerTv.size() == com.blockwatch.block.CornerTvBlock.LARGE ? LARGE_TV : TV;
			state.tilt = blockState.getValue(com.blockwatch.block.CornerTvBlock.MOUNT) == TvMount.TILTED ? -TvMount.TILT_DEGREES : 0.0F;
		} else if (blockState.getBlock() instanceof DeskMonitorBlock) {
			state.angle = DeskMonitorBlock.screenAngle(blockState);
			state.screen = MONITOR;
			state.tilt = 0.0F;
			float[] offset = DeskMonitorBlock.hingeOffset(blockState);
			state.offsetX = offset[0];
			state.offsetZ = offset[1];
		} else {
			Direction facing = blockState.hasProperty(HorizontalDirectionalBlock.FACING) ? blockState.getValue(HorizontalDirectionalBlock.FACING) : Direction.NORTH;
			state.angle = facing.toYRot() + 180.0F;
			state.screen = TV;
			state.tilt = 0.0F;
			if (blockState.getBlock() instanceof LargeWallTvBlock) {
				TvMount mount = blockState.getValue(LargeWallTvBlock.MOUNT);
				state.screen = mount == TvMount.FLUSH ? LARGE_TV_FLUSH : LARGE_TV;
				state.tilt = mount == TvMount.TILTED ? -TvMount.TILT_DEGREES : 0.0F;
			}
		}
		state.millis = Util.getMillis();

		boolean split = blockState.getBlock() instanceof com.blockwatch.block.MultiblockScreenBlock multiblock && multiblock.cameraSlots() >= 4 && screen.linkedCount() >= 2;
		if (split) {
			state.panelCount = 4;
			for (int slot = 0; slot < 4; slot++) {
				extractPanel(state.panels[slot], screen, slot, screen.getCamera(slot), cameraPosition, Mode.NO_CAMERA, state.millis);
			}
		} else {
			state.panelCount = 1;
			extractPanel(state.panels[0], screen, 0, screen.currentCamera(), cameraPosition, Mode.NOT_LINKED, state.millis);
		}
	}

	static void extractPanel(
		Panel panel, net.minecraft.world.level.block.entity.BlockEntity screen, int slot, @Nullable BlockPos cameraPos, Vec3 viewerPosition, Mode whenEmpty, long millis
	) {
		panel.picture = null;
		panel.name = "";
		panel.coords = "";
		panel.heading = "";
		panel.anim = 1.0F;
		panel.clearing = false;
		panel.motion = false;
		panel.nightVision = false;
		panel.boxes = java.util.List.of();
		panel.heat = null;
		Track track = track(screen.getBlockPos(), slot, cameraPos, millis);
		if (Anim.enabled() && track.changedAt != 0L) {
			panel.anim = Math.min(1.0F, (millis - track.changedAt) / (float) ANIM_MILLIS);
		}
		if (cameraPos == null || screen.getLevel() == null) {
			panel.mode = whenEmpty;
			if (panel.anim < 1.0F && track.lastCamera != null) {
				// Fold the old picture away before the empty screen shows.
				panel.clearing = true;
				panel.picture = FeedManager.get().pictureFor(track.lastCamera);
				panel.name = track.lastName;
				panel.coords = track.lastCoords;
				panel.heading = track.lastHeading;
			}
			return;
		}
		if (!(screen.getLevel().getBlockEntity(cameraPos) instanceof CameraBlockEntity camera)) {
			panel.mode = Mode.NO_SIGNAL;
			return;
		}
		panel.name = camera.hasCustomName() ? camera.getDisplayName() : Component.translatable("screen.blockwatch.unnamed_camera").getString();
		boolean jammed = camera.isJammed();
		if (track.jammed != jammed) {
			track.jammed = jammed;
			if (!jammed && Anim.enabled()) {
				// Signal back: play the switch-on again.
				track.changedAt = millis;
				panel.anim = 0.0F;
			}
		}
		if (jammed) {
			panel.mode = Mode.JAMMED;
			panel.anim = 1.0F;
			return;
		}
		panel.motion = camera.showsAlert();
		panel.nightVision = camera.hasModule(com.blockwatch.block.entity.ConsoleModule.NIGHT_VISION);
		panel.coords = cameraPos.getX() + " " + cameraPos.getY() + " " + cameraPos.getZ();
		panel.heading = CameraBlockEntity.compass(camera.getYaw());
		track.lastName = panel.name;
		track.lastCoords = panel.coords;
		track.lastHeading = panel.heading;
		if (FeedManager.get().pausedForShaders()) {
			panel.mode = Mode.SHADERS;
			return;
		}
		if (cameraPos.equals(FeedRenderer.activeCamera()) && !FeedRenderer.isRenderingView()) {
			// This camera can see a screen showing itself; drawing its own target here would read and write it at once.
			// The full-screen view is a separate picture, so there the screen shows the normal feed instead:
			// you see the camera twice, and the inner copy has this screen black, so it never repeats endlessly.
			panel.mode = Mode.SELF;
			return;
		}
		double distanceSqr = viewerPosition.distanceToSqr(Vec3.atCenterOf(screen.getBlockPos()));
		int maxDistance = BlockwatchConfig.get().screenUpdateDistance;
		if (distanceSqr <= (double) maxDistance * maxDistance) {
			FeedManager.get().request(cameraPos, distanceSqr);
		}
		panel.picture = FeedManager.get().pictureFor(cameraPos);
		if (FeedRenderer.isDrawingInto(panel.picture)) {
			panel.picture = null;
			panel.mode = Mode.SELF;
			return;
		}
		panel.mode = panel.picture != null ? Mode.LIVE : Mode.STANDBY;
		if (panel.mode == Mode.LIVE && !FeedRenderer.isRenderingFeed()) {
			panel.boxes = com.blockwatch.client.feed.Tracking.boxes(camera, FEED_ASPECT);
			if (camera.hasModule(com.blockwatch.block.entity.ConsoleModule.THERMAL)) {
				panel.heat = com.blockwatch.client.feed.Tracking.heat(camera, FEED_ASPECT);
			}
		}
	}

	/** Fills the state for one monitor-shaped picture showing a single camera, as on a console's monitor. */
	static void extractMonitor(
		State state, net.minecraft.world.level.block.entity.BlockEntity owner, float angle, float[] hingeOffset, @Nullable BlockPos camera, Vec3 viewerPosition
	) {
		state.angle = angle;
		state.offsetX = hingeOffset[0];
		state.offsetZ = hingeOffset[1];
		state.tilt = 0.0F;
		state.screen = MONITOR;
		state.millis = Util.getMillis();
		state.panelCount = 1;
		extractPanel(state.panels[0], owner, 0, camera, viewerPosition, Mode.NOT_LINKED, state.millis);
	}

	private static Track track(BlockPos screenPos, int slot, @Nullable BlockPos cameraPos, long millis) {
		long key = screenPos.asLong() * 4L + slot;
		Track track = TRACKS.get(key);
		if (track == null) {
			// First time this screen is seen (world load, chunk coming into view): show it settled, no animation.
			track = new Track();
			track.camera = cameraPos;
			track.lastCamera = cameraPos;
			TRACKS.put(key, track);
			if (TRACKS.size() > 4096) {
				TRACKS.clear();
				TRACKS.put(key, track);
			}
			return track;
		}
		if (!java.util.Objects.equals(track.camera, cameraPos)) {
			if (track.camera != null) {
				track.lastCamera = track.camera;
			}
			track.camera = cameraPos;
			track.changedAt = millis;
		}
		return track;
	}

	/** Forget every screen, for example when leaving a world. */
	public static void clearTracks() {
		TRACKS.clear();
	}

	@Override
	public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
		if (state.panelCount == 0) {
			return;
		}
		Rect screen = state.screen;
		poseStack.pushPose();
		// Turn the north-facing layout clockwise to the screen's angle, then work in model pixels.
		// A hinged monitor is also shifted, exactly as its block model is.
		poseStack.translate(state.offsetX / 16.0F, 0.0F, state.offsetZ / 16.0F);
		poseStack.translate(0.5F, 0.0F, 0.5F);
		poseStack.rotateDegrees(Axis.YP, -state.angle);
		poseStack.translate(-0.5F, 0.0F, -0.5F);
		poseStack.scale(1.0F / 16.0F, 1.0F / 16.0F, 1.0F / 16.0F);
		if (state.corner != null) {
			// Corner TV: from the TV's own north-facing frame into the corner. The back of the screen's middle (bottom edge)
			// goes to the middle of the diagonal line whose ends touch both walls; turned 135° clockwise so it faces out
			// of the corner, and tilted about that same point, exactly as a tilted Large Wall TV is.
			com.blockwatch.block.CornerTvBlock.Size size = state.corner;
			float half = size.backLine() / 2.0F;
			poseStack.translate(half, size.bottom(), half);
			poseStack.rotateDegrees(Axis.YP, -135.0F);
			poseStack.rotateDegrees(Axis.XP, state.tilt);
			poseStack.translate(-8.0F, -size.bottom(), -size.back());
			drawCornerFrame(collector, poseStack, size, state.lightCoords);
		} else if (state.tilt != 0.0F) {
			poseStack.translate(0.0F, TILT_ORIGIN_Y, TILT_ORIGIN_Z);
			poseStack.rotateDegrees(Axis.XP, state.tilt);
			poseStack.translate(0.0F, -TILT_ORIGIN_Y, -TILT_ORIGIN_Z);
		}
		// Sit right on the model's face. Overlay layers stack a few hundredths of a pixel in front of each other.
		float z = screen.z() - 0.02F;

		if (state.panelCount == 1) {
			drawPanel(collector, poseStack, screen, z, state.panels[0], state.millis);
		} else {
			// A black backing shows as thin dividing lines between the quarters.
			quad(collector, poseStack, STATIC, screen, z + 0.01F, 0.0F, 0.0F, 1.0F, 1.0F, 0xFF000000);
			for (int slot = 0; slot < state.panelCount; slot++) {
				drawPanel(collector, poseStack, quarter(screen, slot), z, state.panels[slot], state.millis);
			}
		}
		poseStack.popPose();
	}

	private static void drawPanel(SubmitNodeCollector collector, PoseStack poseStack, Rect screen, float z, Panel panel, long millis) {
		if (panel.anim < 1.0F && (panel.clearing || panel.mode == Mode.LIVE || panel.mode == Mode.STANDBY)) {
			// Linking plays forwards; clearing plays the same sequence backwards.
			float t = panel.clearing ? 1.0F - panel.anim : panel.anim;
			drawSwitchOn(collector, poseStack, screen, z, panel, t, millis);
			return;
		}
		switch (panel.mode) {
			case LIVE -> {
				drawPicture(collector, poseStack, screen, z, panel.picture, 1.0F);
				drawHeat(collector, poseStack, screen, z, panel, millis);
				drawTrackingBoxes(collector, poseStack, screen, z, panel);
				drawCaption(collector, poseStack, screen, z, panel, 1.0F, millis);
				drawMotionAlarm(collector, poseStack, screen, z, panel, millis);
			}
			case SELF -> quad(collector, poseStack, STATIC, screen, z, 0.0F, 0.0F, 1.0F, 1.0F, 0xFF050505);
			case STANDBY -> {
				drawStatic(collector, poseStack, screen, z, millis, 0xFF5A5A5A);
				drawMessage(collector, poseStack, screen, z, Component.translatable("screen.blockwatch.standby"));
				drawCaption(collector, poseStack, screen, z, panel, 1.0F, millis);
			}
			case SHADERS -> {
				drawStatic(collector, poseStack, screen, z, millis, 0xFF303848);
				drawMessage(collector, poseStack, screen, z, Component.translatable("screen.blockwatch.shaders_paused"));
				drawCaption(collector, poseStack, screen, z, panel, 1.0F, millis);
			}
			case JAMMED -> {
				// Heavy static that surges, with a red tint flickering through it.
				drawStatic(collector, poseStack, screen, z, millis, 0xFFD0D0D0);
				float surge = 0.5F + 0.5F * Mth.sin(millis / 90.0F) * Mth.sin(millis / 37.0F);
				drawStatic(collector, poseStack, screen, z - 0.004F, millis + 35L, Anim.alpha(0xFFB02020, 0.25F + 0.3F * surge));
				drawMessage(collector, poseStack, screen, z, Component.translatable("screen.blockwatch.jammed"));
				drawCaption(collector, poseStack, screen, z, panel, 1.0F, millis);
			}
			case NO_SIGNAL -> {
				drawStatic(collector, poseStack, screen, z, millis, 0xFFB0B0B0);
				drawMessage(collector, poseStack, screen, z, Component.translatable("screen.blockwatch.no_signal"));
			}
			case NO_CAMERA -> {
				drawStatic(collector, poseStack, screen, z, millis, 0xFF303030);
				drawMessage(collector, poseStack, screen, z, Component.translatable("screen.blockwatch.no_camera"));
			}
			case NOT_LINKED -> {
				drawStatic(collector, poseStack, screen, z, millis, 0xFF404040);
				drawMessage(collector, poseStack, screen, z, Component.translatable("screen.blockwatch.not_linked"));
			}
		}
	}

	/** One quarter of a split screen: 0 top left, 1 top right, 2 bottom left, 3 bottom right as the viewer sees it. */
	private static Rect quarter(Rect screen, int slot) {
		float midX = (screen.minX() + screen.maxX()) / 2.0F;
		float midY = (screen.minY() + screen.maxY()) / 2.0F;
		float half = QUARTER_GAP / 2.0F;
		boolean top = slot < 2;
		boolean viewersRight = (slot & 1) == 1;
		// The viewer's left edge is maxX.
		float minX = viewersRight ? screen.minX() : midX + half;
		float maxX = viewersRight ? midX - half : screen.maxX();
		float minY = top ? midY + half : screen.minY();
		float maxY = top ? screen.maxY() : midY - half;
		return new Rect(minX, maxX, minY, maxY, screen.z());
	}

	private static void drawPicture(SubmitNodeCollector collector, PoseStack poseStack, Rect screen, float z, @Nullable Identifier picture, float alpha) {
		if (picture == null) {
			return;
		}
		// Crop the 2:1 feed to the screen's shape instead of stretching it.
		float screenAspect = screen.width() / screen.height();
		float u0 = 0.0F, u1 = 1.0F, v0 = 0.0F, v1 = 1.0F;
		if (screenAspect > FEED_ASPECT) {
			float keep = FEED_ASPECT / screenAspect;
			v0 = (1.0F - keep) / 2.0F;
			v1 = 1.0F - v0;
		} else {
			float keep = screenAspect / FEED_ASPECT;
			u0 = (1.0F - keep) / 2.0F;
			u1 = 1.0F - u0;
		}
		// Render targets store rows bottom-up, so the top of the screen samples v = 1 (as vanilla's picture-in-picture does).
		boolean flip = BlockwatchConfig.get().flipFeedVertically;
		float top = flip ? v0 : v1;
		float bottom = flip ? v1 : v0;
		quad(collector, poseStack, picture, screen, z, u0, top, u1, bottom, Anim.alpha(0xFFFFFFFF, alpha));
	}

	private static void drawStatic(SubmitNodeCollector collector, PoseStack poseStack, Rect screen, float z, long millis, int color) {
		// Jump the noise texture around a few times a second so it reads as static.
		long frame = millis / 70L;
		float du = (float) ((frame * 0.37) % 1.0);
		float dv = (float) ((frame * 0.61) % 1.0);
		float repeatU = screen.width() / 8.0F;
		float repeatV = screen.height() / 8.0F;
		quad(collector, poseStack, STATIC, screen, z, du, dv, du + repeatU, dv + repeatV, color);
	}

	private static void drawMessage(SubmitNodeCollector collector, PoseStack poseStack, Rect screen, float z, Component message) {
		Font font = Minecraft.getInstance().font;
		FormattedCharSequence text = message.getVisualOrderText();
		float textWidth = font.width(text);
		float scale = Math.min(screen.height() * 0.22F / font.lineHeight, screen.width() * 0.8F / Math.max(1.0F, textWidth));
		float centerX = (screen.minX() + screen.maxX()) / 2.0F;
		float centerY = (screen.minY() + screen.maxY()) / 2.0F;
		float boxHalfW = textWidth * scale / 2.0F + 0.4F;
		float boxHalfH = font.lineHeight * scale / 2.0F + 0.3F;
		Rect box = new Rect(centerX - boxHalfW, centerX + boxHalfW, centerY - boxHalfH, centerY + boxHalfH, screen.z());
		quad(collector, poseStack, STATIC, box, z - 0.03F, 0.0F, 0.0F, 1.0F, 1.0F, 0xE0000000);
		// Text is laid out from the viewer's left edge, which is +x for a north-facing screen.
		text(collector, poseStack, font, text, centerX + textWidth * scale / 2.0F, centerY + font.lineHeight * scale / 2.0F, z - 0.045F, scale, 0xFFFFFFFF);
	}

	/**
	 * The caption strip: a blinking REC dot and the camera's name on the viewer's left, and the coordinates
	 * (if shown) and heading dimmer on the right. slide 0..1 slides it in from the left and fades it in.
	 */
	private static void drawCaption(SubmitNodeCollector collector, PoseStack poseStack, Rect screen, float z, Panel panel, float slide, long millis) {
		if (panel.name.isEmpty() && panel.heading.isEmpty()) {
			return;
		}
		if (slide <= 0.0F) {
			return;
		}
		Font font = Minecraft.getInstance().font;
		float ease = Anim.easeOut(slide);
		String info = BlockwatchConfig.get().showCoordinates && !panel.coords.isEmpty() ? panel.coords + "  " + panel.heading : panel.heading;
		if (panel.nightVision) {
			info = "NV  " + info;
		}
		if (panel.motion) {
			info = Component.translatable("screen.blockwatch.motion").getString() + "  " + info;
		}
		// A slim strip with small text, so the picture stays the main thing.
		float stripHeight = screen.height() * 0.11F;
		// Slide in a little from the inside (towards -x, the viewer's right) so nothing ever leaves the screen,
		// while the name types out.
		float shift = -(1.0F - ease) * screen.width() * 0.06F;
		String name = panel.name.substring(0, Math.round(panel.name.length() * Anim.phase(slide, 0.0F, 0.8F)));
		Rect strip = new Rect(screen.minX(), screen.maxX(), screen.minY(), screen.minY() + stripHeight, screen.z());
		quad(collector, poseStack, SOLID, strip, z - 0.03F, 0.0F, 0.0F, 1.0F, 1.0F, Anim.alpha(0x99000000, ease));
		// A thin accent line along the top of the strip.
		Rect accent = new Rect(screen.minX(), screen.maxX() - (1.0F - ease) * screen.width(), strip.maxY(), strip.maxY() + stripHeight * 0.06F, screen.z());
		quad(collector, poseStack, SOLID, accent, z - 0.035F, 0.0F, 0.0F, 1.0F, 1.0F, Anim.alpha(com.blockwatch.client.ui.Theme.accent(), 0.55F * ease));

		float padding = stripHeight * 0.4F;
		float dot = stripHeight * 0.36F;
		float available = screen.width() - padding * 3.0F - dot;
		float gap = 8.0F;
		float textUnits = font.width(panel.name) + font.width(info) + gap;
		float scale = Math.min(stripHeight * 0.58F / font.lineHeight, available / Math.max(1.0F, textUnits));
		float top = strip.maxY() - (stripHeight - font.lineHeight * scale) / 2.0F;
		float left = screen.maxX() - padding + shift;
		float right = screen.minX() + padding;
		boolean blink = (millis / 600L) % 2L == 0L;
		float dotMidY = (strip.minY() + strip.maxY()) / 2.0F;
		if (blink) {
			Rect recDot = new Rect(left - dot, left, dotMidY - dot / 2.0F, dotMidY + dot / 2.0F, screen.z());
			quad(collector, poseStack, SOLID, recDot, z - 0.04F, 0.0F, 0.0F, 1.0F, 1.0F, Anim.alpha(0xFFE02020, ease));
		}
		if (Anim.visible(ease)) {
			text(collector, poseStack, font, Component.literal(name).getVisualOrderText(), left - dot - padding * 0.6F, top, z - 0.045F, scale, Anim.alpha(0xFFFFFFFF, ease));
			text(collector, poseStack, font, Component.literal(info).getVisualOrderText(), right + font.width(info) * scale, top, z - 0.045F, scale,
				Anim.alpha(panel.motion ? 0xFFFF6060 : 0xA0B8D8FF, ease));
		}
	}

	/**
	 * The switch-on sequence, t from 0 to 1: a burst of static, a bright line that opens into the picture,
	 * corner brackets popping in, the picture fading in through scanlines, then the caption sliding in.
	 */
	private static void drawSwitchOn(SubmitNodeCollector collector, PoseStack poseStack, Rect screen, float z, Panel panel, float t, long millis) {
		float midX = (screen.minX() + screen.maxX()) / 2.0F;
		float midY = (screen.minY() + screen.maxY()) / 2.0F;
		// Black underneath everything.
		quad(collector, poseStack, SOLID, screen, z, 0.0F, 0.0F, 1.0F, 1.0F, 0xFF000000);

		// 1. Static burst.
		float burst = t < 0.12F ? 1.0F : 1.0F - Anim.phase(t, 0.12F, 0.3F);
		if (burst > 0.0F) {
			drawStatic(collector, poseStack, screen, z - 0.004F, millis, Anim.alpha(0xFFD8D8D8, burst));
		}

		// 4. Picture fading in (drawn early so the overlays sit on top of it).
		float fade = Anim.easeInOut(Anim.phase(t, 0.45F, 0.85F));
		if (fade > 0.0F && panel.picture != null) {
			drawPicture(collector, poseStack, screen, z - 0.008F, panel.picture, fade);
		} else if (fade > 0.0F) {
			drawStatic(collector, poseStack, screen, z - 0.008F, millis, Anim.alpha(0xFF5A5A5A, fade));
		}

		// 2. Switch-on line: grows across, then opens up to the full height and fades.
		float across = Anim.easeOut(Anim.phase(t, 0.15F, 0.27F));
		float open = Anim.easeOut(Anim.phase(t, 0.27F, 0.45F));
		if (across > 0.0F && open < 1.0F) {
			float halfW = screen.width() / 2.0F * across;
			float lineHalfH = 0.25F + (screen.height() / 2.0F - 0.25F) * open;
			Rect line = new Rect(midX - halfW, midX + halfW, midY - lineHalfH, midY + lineHalfH, screen.z());
			quad(collector, poseStack, SOLID, line, z - 0.012F, 0.0F, 0.0F, 1.0F, 1.0F, Anim.alpha(0xFFE8FBFF, 1.0F - open * 0.9F));
		}

		// 4b. Scanlines over the picture while it fades in, plus one bright sweep. They thin out and fade together,
		// so they melt away rather than vanish.
		float scan = Anim.easeInOut(1.0F - Anim.phase(t, 0.55F, 1.0F));
		if (fade > 0.0F && scan > 0.0F) {
			float spacing = Math.max(0.5F, screen.height() / 24.0F);
			float offset = (millis % 1500L) / 1500.0F * spacing * 2.0F;
			float thickness = spacing * scan;
			for (float y = screen.minY() + offset % (spacing * 2.0F); y < screen.maxY(); y += spacing * 2.0F) {
				Rect stripe = new Rect(screen.minX(), screen.maxX(), y, Math.min(screen.maxY(), y + thickness), screen.z());
				quad(collector, poseStack, SOLID, stripe, z - 0.016F, 0.0F, 0.0F, 1.0F, 1.0F, Anim.alpha(0xFF000000, 0.45F * scan));
			}
			float sweepY = screen.maxY() - screen.height() * Anim.phase(t, 0.45F, 0.85F);
			Rect sweep = new Rect(screen.minX(), screen.maxX(), Math.max(screen.minY(), sweepY - spacing), sweepY, screen.z());
			quad(collector, poseStack, SOLID, sweep, z - 0.02F, 0.0F, 0.0F, 1.0F, 1.0F, Anim.alpha(com.blockwatch.client.ui.Theme.accent(), 0.5F * scan));
		}

		// 3. Corner brackets pop in, hold, and fade once the picture is up.
		float pop = Anim.phase(t, 0.3F, 0.5F);
		float bracketAlpha = Math.min(pop * 2.0F, 1.0F) * (1.0F - Anim.phase(t, 0.88F, 1.0F));
		if (bracketAlpha > 0.0F) {
			float grow = 1.25F - 0.25F * Anim.easeOutBack(pop);
			drawBrackets(collector, poseStack, screen, z - 0.024F, grow, Anim.alpha(com.blockwatch.client.ui.Theme.accent(), bracketAlpha));
		}

		// 5. Caption slides in.
		float slide = Anim.phase(t, 0.75F, 1.0F);
		if (slide > 0.0F) {
			drawCaption(collector, poseStack, screen, z, panel, slide, millis);
		}
	}

	/**
	 * The part of the 2:1 feed a screen shows: {first u, last u, rows cropped off top and bottom (as a fraction)}.
	 * drawPicture crops the same way.
	 */
	private static float[] crop(Rect screen) {
		float screenAspect = screen.width() / screen.height();
		if (screenAspect > FEED_ASPECT) {
			return new float[] {0.0F, 1.0F, (1.0F - FEED_ASPECT / screenAspect) / 2.0F};
		}
		float u0 = (1.0F - screenAspect / FEED_ASPECT) / 2.0F;
		return new float[] {u0, 1.0F - u0, 0.0F};
	}

	/** Thermal Module: a cold blue wash over the picture, with warm bodies glowing through it in rings. */
	private static void drawHeat(SubmitNodeCollector collector, PoseStack poseStack, Rect screen, float z, Panel panel, long millis) {
		if (panel.heat == null) {
			return;
		}
		quad(collector, poseStack, SOLID, screen, z - 0.02F, 0.0F, 0.0F, 1.0F, 1.0F, 0x8A06183A);
		float[] c = crop(screen);
		float shimmer = 0.9F + 0.1F * Mth.sin(millis / 90.0F);
		float[][] rings = {{1.15F, 1.05F, 0.45F}, {0.85F, 0.85F, 0.6F}, {0.6F, 0.65F, 0.75F}, {0.32F, 0.4F, 0.9F}};
		int[] colors = {0xFF8A1030, 0xFFFF3A1A, 0xFFFFA020, 0xFFFFF0A0};
		for (com.blockwatch.client.feed.Tracking.Box box : panel.heat) {
			float x0 = screen.maxX() - (box.left() - c[0]) / (c[1] - c[0]) * screen.width();
			float x1 = screen.maxX() - (box.right() - c[0]) / (c[1] - c[0]) * screen.width();
			float y0 = screen.maxY() - (box.top() - c[2]) / (1.0F - 2.0F * c[2]) * screen.height();
			float y1 = screen.maxY() - (box.bottom() - c[2]) / (1.0F - 2.0F * c[2]) * screen.height();
			float cx = (x0 + x1) / 2.0F;
			float cy = (y0 + y1) / 2.0F;
			float hw = Math.abs(x1 - x0) / 2.0F;
			float hh = Math.abs(y1 - y0) / 2.0F;
			for (int r = 0; r < rings.length; r++) {
				float w = hw * rings[r][0];
				float h = hh * rings[r][1];
				float minX = Math.max(screen.minX(), cx - w);
				float maxX = Math.min(screen.maxX(), cx + w);
				float minY = Math.max(screen.minY(), cy - h);
				float maxY = Math.min(screen.maxY(), cy + h);
				if (maxX - minX > 0.01F && maxY - minY > 0.01F) {
					quad(collector, poseStack, SOLID, new Rect(minX, maxX, minY, maxY, screen.z()), z - 0.022F - r * 0.002F, 0.0F, 0.0F, 1.0F, 1.0F,
						Anim.alpha(colors[r], rings[r][2] * shimmer));
				}
			}
		}
	}

	/**
	 * Boxes round what a tracking camera sees: a thin full rectangle with short, slightly heavier corners. Red if it
	 * sets off the alarm, blue otherwise. Line weight follows the box's size, so far-away things get fine lines.
	 * No labels on screens.
	 */
	private static void drawTrackingBoxes(SubmitNodeCollector collector, PoseStack poseStack, Rect screen, float z, Panel panel) {
		if (panel.boxes.isEmpty()) {
			return;
		}
		float[] c = crop(screen);
		for (com.blockwatch.client.feed.Tracking.Box box : panel.boxes) {
			// The viewer's left edge is maxX; picture top is maxY.
			float x0 = screen.maxX() - (box.left() - c[0]) / (c[1] - c[0]) * screen.width();
			float x1 = screen.maxX() - (box.right() - c[0]) / (c[1] - c[0]) * screen.width();
			float y0 = screen.maxY() - (box.top() - c[2]) / (1.0F - 2.0F * c[2]) * screen.height();
			float y1 = screen.maxY() - (box.bottom() - c[2]) / (1.0F - 2.0F * c[2]) * screen.height();
			float minX = Math.max(screen.minX(), Math.min(x0, x1));
			float maxX = Math.min(screen.maxX(), Math.max(x0, x1));
			float minY = Math.max(screen.minY(), Math.min(y0, y1));
			float maxY = Math.min(screen.maxY(), Math.max(y0, y1));
			if (maxX - minX < 0.05F || maxY - minY < 0.05F) {
				continue;
			}
			// Lock on: the box starts wide and snaps in.
			float grow = 1.0F + 0.6F * (1.0F - Anim.easeOut(box.lockOn()));
			float cx = (minX + maxX) / 2.0F;
			float cy = (minY + maxY) / 2.0F;
			float hw = (maxX - minX) / 2.0F * grow;
			float hh = (maxY - minY) / 2.0F * grow;
			float size = Math.min(hw, hh);
			float line = Mth.clamp(size * 0.04F, 0.03F, screen.height() * 0.005F);
			float corner = line * 2.2F;
			float arm = size * 0.45F;
			int base = box.alarm() ? 0xFFFF4040 : com.blockwatch.client.ui.Theme.accent();
			float fade = 0.4F + 0.6F * box.lockOn();
			int lineColor = Anim.alpha(base, 0.6F * fade);
			int cornerColor = Anim.alpha(base, fade);
			float l = cx - hw;
			float r = cx + hw;
			float b = cy - hh;
			float t = cy + hh;
			float zz = z - 0.028F;
			// Full rectangle.
			quad(collector, poseStack, SOLID, new Rect(l, r, t - line, t, screen.z()), zz, 0.0F, 0.0F, 1.0F, 1.0F, lineColor);
			quad(collector, poseStack, SOLID, new Rect(l, r, b, b + line, screen.z()), zz, 0.0F, 0.0F, 1.0F, 1.0F, lineColor);
			quad(collector, poseStack, SOLID, new Rect(l, l + line, b + line, t - line, screen.z()), zz, 0.0F, 0.0F, 1.0F, 1.0F, lineColor);
			quad(collector, poseStack, SOLID, new Rect(r - line, r, b + line, t - line, screen.z()), zz, 0.0F, 0.0F, 1.0F, 1.0F, lineColor);
			// Heavier corners on top.
			for (int sx = -1; sx <= 1; sx += 2) {
				for (int sy = -1; sy <= 1; sy += 2) {
					float px = cx + sx * hw;
					float py = cy + sy * hh;
					float hx0 = sx < 0 ? px : px - arm;
					float hy0 = sy < 0 ? py : py - corner;
					quad(collector, poseStack, SOLID, new Rect(hx0, hx0 + arm, hy0, hy0 + corner, screen.z()), zz - 0.004F, 0.0F, 0.0F, 1.0F, 1.0F, cornerColor);
					float vx0 = sx < 0 ? px : px - corner;
					float vy0 = sy < 0 ? py : py - arm;
					quad(collector, poseStack, SOLID, new Rect(vx0, vx0 + corner, vy0, vy0 + arm, screen.z()), zz - 0.004F, 0.0F, 0.0F, 1.0F, 1.0F, cornerColor);
				}
			}
		}
	}

	/** A red border that pulses while the camera's motion sensor is going off. */
	private static void drawMotionAlarm(SubmitNodeCollector collector, PoseStack poseStack, Rect screen, float z, Panel panel, long millis) {
		if (!panel.motion) {
			return;
		}
		float pulse = 0.5F + 0.5F * Mth.sin(millis / 1000.0F * Mth.TWO_PI * 1.5F);
		int color = Anim.alpha(0xFFFF3030, 0.35F + 0.55F * pulse);
		float t = Math.max(0.25F, Math.min(screen.width(), screen.height()) * 0.025F);
		float zz = z - 0.05F;
		quad(collector, poseStack, SOLID, new Rect(screen.minX(), screen.maxX(), screen.maxY() - t, screen.maxY(), screen.z()), zz, 0.0F, 0.0F, 1.0F, 1.0F, color);
		quad(collector, poseStack, SOLID, new Rect(screen.minX(), screen.maxX(), screen.minY(), screen.minY() + t, screen.z()), zz, 0.0F, 0.0F, 1.0F, 1.0F, color);
		quad(collector, poseStack, SOLID, new Rect(screen.minX(), screen.minX() + t, screen.minY(), screen.maxY(), screen.z()), zz, 0.0F, 0.0F, 1.0F, 1.0F, color);
		quad(collector, poseStack, SOLID, new Rect(screen.maxX() - t, screen.maxX(), screen.minY(), screen.maxY(), screen.z()), zz, 0.0F, 0.0F, 1.0F, 1.0F, color);
	}

	/** Four L-shaped corner marks, scaled around the middle by grow (1 = on the screen's corners). */
	private static void drawBrackets(SubmitNodeCollector collector, PoseStack poseStack, Rect screen, float z, float grow, int color) {
		float inset = Math.min(screen.width(), screen.height()) * 0.08F;
		float midX = (screen.minX() + screen.maxX()) / 2.0F;
		float midY = (screen.minY() + screen.maxY()) / 2.0F;
		float halfW = (screen.width() / 2.0F - inset) * grow;
		float halfH = (screen.height() / 2.0F - inset) * grow;
		float arm = Math.min(screen.width(), screen.height()) * 0.18F;
		float thick = Math.max(0.2F, Math.min(screen.width(), screen.height()) * 0.025F);
		for (int sx = -1; sx <= 1; sx += 2) {
			for (int sy = -1; sy <= 1; sy += 2) {
				float cx = midX + sx * halfW;
				float cy = midY + sy * halfH;
				// Horizontal arm runs inwards from the corner, vertical arm likewise.
				float hx0 = sx < 0 ? cx : cx - arm;
				float hy0 = sy < 0 ? cy : cy - thick;
				quad(collector, poseStack, SOLID, new Rect(hx0, hx0 + arm, hy0, hy0 + thick, screen.z()), z, 0.0F, 0.0F, 1.0F, 1.0F, color);
				float vx0 = sx < 0 ? cx : cx - thick;
				float vy0 = sy < 0 ? cy : cy - arm;
				quad(collector, poseStack, SOLID, new Rect(vx0, vx0 + thick, vy0, vy0 + arm, screen.z()), z, 0.0F, 0.0F, 1.0F, 1.0F, color);
			}
		}
	}

	/** Draws text whose top-left corner (as the viewer sees it) is at x, y. */
	private static void text(
		SubmitNodeCollector collector, PoseStack poseStack, Font font, FormattedCharSequence text, float x, float y, float z, float scale, int color
	) {
		poseStack.pushPose();
		poseStack.translate(x, y, z);
		poseStack.rotateDegrees(Axis.YP, 180.0F);
		poseStack.scale(scale, -scale, scale);
		collector.submitText(poseStack, 0.0F, 0.0F, text, false, Font.DisplayMode.POLYGON_OFFSET, FULL_BRIGHT, color, 0, 0);
		poseStack.popPose();
	}

	/**
	 * A textured quad over a screen rectangle, facing north (towards -z). The viewer's left edge is maxX.
	 * Drawn from both sides so it shows whatever the render type's face culling is.
	 */
	private static void quad(
		SubmitNodeCollector collector, PoseStack poseStack, Identifier texture, Rect r, float z, float uLeft, float vTop, float uRight, float vBottom, int color
	) {
		// Polygon offset (as sign text uses) keeps the picture on top of the model face at any distance.
		collector.submitCustomGeometry(poseStack, RenderTypes.textPolygonOffset(texture), (pose, buffer) -> {
			vertex(buffer, pose, r.maxX(), r.maxY(), z, uLeft, vTop, color);
			vertex(buffer, pose, r.maxX(), r.minY(), z, uLeft, vBottom, color);
			vertex(buffer, pose, r.minX(), r.minY(), z, uRight, vBottom, color);
			vertex(buffer, pose, r.minX(), r.maxY(), z, uRight, vTop, color);

			vertex(buffer, pose, r.minX(), r.maxY(), z, uRight, vTop, color);
			vertex(buffer, pose, r.minX(), r.minY(), z, uRight, vBottom, color);
			vertex(buffer, pose, r.maxX(), r.minY(), z, uLeft, vBottom, color);
			vertex(buffer, pose, r.maxX(), r.maxY(), z, uLeft, vTop, color);
		});
	}

	private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, float x, float y, float z, float u, float v, int color) {
		buffer.addVertex(pose, x, y, z).setColor(color).setUv(u, v).setLight(FULL_BRIGHT);
	}

	private static final Identifier FRAME = Identifier.withDefaultNamespace("textures/block/black_concrete.png");
	private static final Identifier TRIM = Identifier.withDefaultNamespace("textures/block/polished_blackstone.png");
	private static final Identifier LED = Identifier.withDefaultNamespace("textures/block/lime_concrete.png");

	/** The corner TV's body, power light and a bracket arm back to the corner, in the TV's own frame. */
	private static void drawCornerFrame(SubmitNodeCollector collector, PoseStack poseStack, com.blockwatch.block.CornerTvBlock.Size size, int light) {
		if (size == com.blockwatch.block.CornerTvBlock.LARGE) {
			box(collector, poseStack, FRAME, -16.0F, 1.0F, 13.1F, 32.0F, 26.0F, 14.1F, light);
			box(collector, poseStack, LED, -14.75F, 1.25F, 12.85F, -14.25F, 1.75F, 13.1F, light);
			box(collector, poseStack, TRIM, 6.0F, 11.0F, 14.1F, 10.0F, 14.0F, 37.5F, light);
		} else {
			box(collector, poseStack, FRAME, -8.0F, 0.5F, 15.0F, 24.0F, 15.5F, 16.0F, light);
			box(collector, poseStack, TRIM, 4.0F, 0.0F, 14.75F, 12.0F, 0.75F, 16.0F, light);
			box(collector, poseStack, LED, 21.5F, 0.75F, 14.85F, 22.0F, 1.0F, 15.0F, light);
			box(collector, poseStack, TRIM, 6.0F, 6.0F, 16.0F, 10.0F, 9.0F, 31.5F, light);
		}
	}

	/** A solid box lit by the world's light, with simple shading so its sides read as sides. */
	private static void box(SubmitNodeCollector collector, PoseStack poseStack, Identifier texture, float x0, float y0, float z0, float x1, float y1, float z1, int light) {
		collector.submitCustomGeometry(poseStack, RenderTypes.text(texture), (pose, buffer) -> {
			int top = 0xFFFFFFFF;
			int front = 0xFFD8D8D8;
			int side = 0xFFB0B0B0;
			int bottom = 0xFF808080;
			// Each face both ways round, so face culling never hides it.
			face(buffer, pose, light, front, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0);
			face(buffer, pose, light, front, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
			face(buffer, pose, light, side, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
			face(buffer, pose, light, side, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0);
			face(buffer, pose, light, top, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1);
			face(buffer, pose, light, bottom, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
		});
	}

	private static void face(
		VertexConsumer buffer, PoseStack.Pose pose, int light, int color,
		float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz, float dx, float dy, float dz
	) {
		buffer.addVertex(pose, ax, ay, az).setColor(color).setUv(0.0F, 1.0F).setLight(light);
		buffer.addVertex(pose, bx, by, bz).setColor(color).setUv(1.0F, 1.0F).setLight(light);
		buffer.addVertex(pose, cx, cy, cz).setColor(color).setUv(1.0F, 0.0F).setLight(light);
		buffer.addVertex(pose, dx, dy, dz).setColor(color).setUv(0.0F, 0.0F).setLight(light);
		buffer.addVertex(pose, dx, dy, dz).setColor(color).setUv(0.0F, 0.0F).setLight(light);
		buffer.addVertex(pose, cx, cy, cz).setColor(color).setUv(1.0F, 0.0F).setLight(light);
		buffer.addVertex(pose, bx, by, bz).setColor(color).setUv(1.0F, 1.0F).setLight(light);
		buffer.addVertex(pose, ax, ay, az).setColor(color).setUv(0.0F, 1.0F).setLight(light);
	}

	/** Large and corner TVs reach well past their main block; keep drawing them when that block is off-screen. */
	@Override
	public boolean shouldRenderOffScreen() {
		return true;
	}

	@Override
	public int getViewDistance() {
		return 128;
	}
}
