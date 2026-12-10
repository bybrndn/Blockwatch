package com.blockwatch.client.feed;

import com.blockwatch.Blockwatch;
import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.block.entity.ConsoleModule;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.renderpearl.api.GpuFormat;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * Playback module: keeps the last minute of each camera on a console with a Playback Module, one frame a second,
 * on this player's game (in graphics memory, about 8 MB per camera at the default feed size).
 * Frames are copied from the camera's live feed, so cameras being recorded keep updating while you're within
 * 48 blocks, even with no screen showing them.
 */
public final class PlaybackRecorder {
	public static final int SECONDS = 60;
	private static final long FRAME_MILLIS = 1000L;
	private static final double RECORD_DISTANCE = 48.0;
	private static final int MAX_RECORDINGS = 8;

	/** One camera's last minute: a ring of frames, oldest overwritten first. */
	public static final class Recording {
		private final BlockPos camera;
		private final int width;
		private final int height;
		private final @Nullable TextureTarget[] frames = new TextureTarget[SECONDS];
		private final Identifier[] ids = new Identifier[SECONDS];
		private final long[] times = new long[SECONDS];
		private final boolean[] motion = new boolean[SECONDS];
		/** How many frames have been captured in total; the newest is at (count - 1) % SECONDS. */
		private int count;
		private long lastUsed = Util.getMillis();

		Recording(BlockPos camera, int width, int height) {
			this.camera = camera;
			this.width = width;
			this.height = height;
		}

		/** Frames available, up to a minute's worth. */
		public int length() {
			return Math.min(this.count, SECONDS);
		}

		private int slot(int secondsBack) {
			return Math.floorMod(this.count - 1 - secondsBack, SECONDS);
		}

		/** The frame from this many seconds back (0 = newest), or null. */
		public @Nullable Identifier frame(int secondsBack) {
			if (secondsBack < 0 || secondsBack >= this.length()) {
				return null;
			}
			this.lastUsed = Util.getMillis();
			return this.ids[this.slot(secondsBack)];
		}

		public boolean motionAt(int secondsBack) {
			return secondsBack >= 0 && secondsBack < this.length() && this.motion[this.slot(secondsBack)];
		}

		/** Real time the frame was captured, in milliseconds. */
		public long timeAt(int secondsBack) {
			return secondsBack >= 0 && secondsBack < this.length() ? this.times[this.slot(secondsBack)] : 0L;
		}

		void capture(Feed feed, boolean motionNow) {
			int slot = this.count % SECONDS;
			TextureTarget frame = this.frames[slot];
			if (frame == null) {
				frame = new TextureTarget("Blockwatch playback " + this.camera.toShortString(), this.width, this.height, GpuFormat.RGBA8_UNORM, null);
				this.frames[slot] = frame;
				this.ids[slot] = Blockwatch.id("playback/" + this.camera.getX() + "_" + this.camera.getY() + "_" + this.camera.getZ() + "_" + slot);
				Minecraft.getInstance().getTextureManager().register(this.ids[slot], new FeedTexture(frame));
			}
			frame.copyColorFrom(feed.target);
			this.times[slot] = Util.getMillis();
			this.motion[slot] = motionNow;
			this.count++;
		}

		void close() {
			for (int i = 0; i < SECONDS; i++) {
				if (this.frames[i] != null) {
					Minecraft.getInstance().getTextureManager().release(this.ids[i]);
					this.frames[i].destroyBuffers();
					this.frames[i] = null;
				}
			}
		}
	}

	private static final Map<BlockPos, Recording> RECORDINGS = new HashMap<>();
	private static final Map<BlockPos, Long> LAST_CAPTURE = new HashMap<>();
	/** Cameras loaded on this client, to find the ones to keep recording. */
	private static final Set<BlockPos> CAMERAS = new HashSet<>();

	private PlaybackRecorder() {
	}

	public static void cameraLoaded(BlockPos pos) {
		CAMERAS.add(pos.immutable());
	}

	public static void cameraUnloaded(BlockPos pos) {
		CAMERAS.remove(pos);
	}

	/** Keeps recorded cameras near the player live, as if a screen showed them. Called before feeds are chosen. */
	static void requestFeeds() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null || minecraft.player == null) {
			return;
		}
		for (BlockPos pos : CAMERAS) {
			double distanceSqr = minecraft.player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos));
			if (distanceSqr <= RECORD_DISTANCE * RECORD_DISTANCE
				&& minecraft.level.getBlockEntity(pos) instanceof CameraBlockEntity camera && camera.hasModule(ConsoleModule.PLAYBACK)) {
				FeedManager.get().request(pos, distanceSqr);
			}
		}
	}

	/** After a camera's feed redraws: keep a frame a second if it has playback. */
	static void afterRender(Feed feed, CameraBlockEntity camera) {
		if (!camera.hasModule(ConsoleModule.PLAYBACK)) {
			return;
		}
		long now = Util.getMillis();
		Long last = LAST_CAPTURE.get(feed.camera);
		if (last != null && now - last < FRAME_MILLIS) {
			return;
		}
		LAST_CAPTURE.put(feed.camera, now);
		Recording recording = RECORDINGS.get(feed.camera);
		if (recording != null && (recording.width != feed.width || recording.height != feed.height)) {
			// Feed resolution changed: start again at the new size.
			recording.close();
			recording = null;
		}
		if (recording == null) {
			if (RECORDINGS.size() >= MAX_RECORDINGS) {
				forgetOldest();
			}
			recording = new Recording(feed.camera, feed.width, feed.height);
			RECORDINGS.put(feed.camera, recording);
		}
		recording.capture(feed, camera.seesMotion());
	}

	private static void forgetOldest() {
		Iterator<Map.Entry<BlockPos, Recording>> iterator = RECORDINGS.entrySet().iterator();
		Map.Entry<BlockPos, Recording> oldest = null;
		while (iterator.hasNext()) {
			Map.Entry<BlockPos, Recording> entry = iterator.next();
			if (oldest == null || entry.getValue().lastUsed < oldest.getValue().lastUsed) {
				oldest = entry;
			}
		}
		if (oldest != null) {
			oldest.getValue().close();
			RECORDINGS.remove(oldest.getKey());
		}
	}

	public static @Nullable Recording recording(BlockPos camera) {
		return RECORDINGS.get(camera);
	}

	public static void clear() {
		for (Recording recording : RECORDINGS.values()) {
			recording.close();
		}
		RECORDINGS.clear();
		LAST_CAPTURE.clear();
		CAMERAS.clear();
	}
}
