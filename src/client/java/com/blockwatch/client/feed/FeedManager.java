package com.blockwatch.client.feed;

import com.blockwatch.Blockwatch;
import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.client.compat.IrisShaderFeeds;
import com.blockwatch.client.compat.ModCompat;
import com.blockwatch.client.config.BlockwatchConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Decides which cameras get a fresh picture each frame.
 *
 * Screens report the cameras they show while the world is extracted. After the world is drawn, the nearest
 * cameras (up to the live-feed limit) are redrawn when due, at most two per frame. An adaptive scale slows
 * every feed down whenever feeds take more than the configured share of frame time.
 */
public final class FeedManager {
	private static final FeedManager INSTANCE = new FeedManager();
	private static final int MAX_FEEDS_PER_FRAME = 2;
	private static final long FORGET_AFTER_NANOS = 10_000_000_000L;

	private final Map<BlockPos, Feed> feeds = new HashMap<>();
	private final Map<BlockPos, Double> requests = new HashMap<>();
	private Set<BlockPos> live = new HashSet<>();
	private final FeedRenderer renderer = new FeedRenderer();
	private @Nullable ClientLevel lastLevel;
	private long lastFrameNanos;
	private double frameNanosAverage = 16_000_000.0;
	private double feedNanosAverage;
	private double budgetScale = 1.0;
	private boolean failed;
	/** Iris draws the world through its own shader pipeline, which feeds can't share yet. */
	private boolean pausedForShaders;
	/** Test build: a shader pack is on and feeds draw through a copy of it. */
	private boolean drawWithShaders;
	private boolean hadShaders;

	/** The full-screen camera view, rendered every frame at window size while it is open. */
	private @Nullable Feed viewFeed;
	private @Nullable BlockPos viewCamera;
	private int viewWidth;
	private int viewHeight;
	private boolean viewRequested;
	private long lastViewRequestNanos;

	public static FeedManager get() {
		return INSTANCE;
	}

	/** Called by screens during the player's view extraction. */
	public void request(BlockPos camera, double distanceSqr) {
		// Screens the full-screen view can see count too, so they stay live inside it.
		if (!FeedRenderer.isRenderingFeed() || FeedRenderer.isRenderingView()) {
			this.requests.merge(camera.immutable(), distanceSqr, Math::min);
		}
	}

	/** The texture to draw for a camera, or null if it has no picture yet. */
	public @Nullable Identifier pictureFor(BlockPos camera) {
		Feed feed = this.feeds.get(camera);
		return feed != null && feed.hasPicture ? feed.textureId : null;
	}

	/** The full-screen view asks for its camera every frame. Returns its picture once one exists. */
	public @Nullable Identifier requestView(BlockPos camera, int width, int height) {
		this.viewCamera = camera.immutable();
		this.viewWidth = width;
		this.viewHeight = height;
		this.viewRequested = true;
		Feed feed = this.viewFeed;
		return feed != null && feed.camera.equals(camera) && feed.hasPicture ? feed.textureId : null;
	}

	/** True while feeds are paused because a shader pack is on. Screens show a paused notice meanwhile. */
	public boolean pausedForShaders() {
		return this.pausedForShaders;
	}

	public boolean drawWithShaders() {
		return this.drawWithShaders;
	}

	/** Current slow-down applied by the frame-rate budget: 1 means full speed. */
	public double budgetScale() {
		return this.budgetScale;
	}

	public void renderDueFeeds() {
		long now = System.nanoTime();
		if (this.lastFrameNanos != 0L) {
			this.frameNanosAverage = this.frameNanosAverage * 0.9 + (now - this.lastFrameNanos) * 0.1;
		}
		this.lastFrameNanos = now;

		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level != this.lastLevel) {
			this.clear();
			this.lastLevel = minecraft.level;
		}
		boolean shadersOn = ModCompat.shaderPackInUse();
		this.drawWithShaders = shadersOn && BlockwatchConfig.get().shadersInFeeds && IrisShaderFeeds.usable();
		this.pausedForShaders = shadersOn && !this.drawWithShaders;
		if (!shadersOn && this.hadShaders) {
			IrisShaderFeeds.destroyCopies();
			this.renderer.closeShaderSurfaces();
		}
		this.hadShaders = shadersOn;
		if (minecraft.level == null || this.failed || this.pausedForShaders) {
			this.requests.clear();
			this.viewRequested = false;
			com.blockwatch.client.compat.EntityCullingCompat.feedsRunning(false);
			return;
		}
		// While any feed runs, mobs the player can't see keep moving and animating (they may be on a screen).
		com.blockwatch.client.compat.EntityCullingCompat.feedsRunning(!this.requests.isEmpty() || this.viewRequested);

		BlockwatchConfig config = BlockwatchConfig.get();
		PlaybackRecorder.requestFeeds();
		// Creating a feed's fog renderer rebinds the shader fog, so put back whatever the frame had.
		GpuBufferSlice fogBefore = RenderSystem.getShaderFog();
		this.updateLiveSet(config, now);
		this.updateViewFeed(now);
		// Requests made while the feeds below draw (screens seen by the full-screen view) count next frame.
		this.requests.clear();
		if (fogBefore != null) {
			RenderSystem.setShaderFog(fogBefore);
		}

		double rate = Math.max(0.2, config.updatesPerSecond * this.budgetScale);
		long interval = (long) (1_000_000_000L / rate);
		List<Feed> due = new ArrayList<>();
		for (BlockPos camera : this.live) {
			Feed feed = this.feeds.get(camera);
			if (feed != null && (!feed.hasPicture || now - feed.lastRenderNanos >= interval)) {
				due.add(feed);
			}
		}
		due.sort(Comparator.comparingLong(feed -> feed.lastRenderNanos));

		long start = System.nanoTime();
		int rendered = 0;
		int maxThisFrame = MAX_FEEDS_PER_FRAME;
		if (this.viewRequested && this.viewFeed != null) {
			// While looking through a camera, the view comes first; screens it can see keep updating, one per frame.
			maxThisFrame = 1;
			if (minecraft.level.getBlockEntity(this.viewFeed.camera) instanceof CameraBlockEntity camera) {
				try {
					if (this.renderer.render(this.viewFeed, camera, config)) {
						this.viewFeed.hasPicture = true;
						this.viewFeed.lastRenderNanos = now;
					}
				} catch (RuntimeException e) {
					this.renderFailed(e);
				}
			}
		}
		for (Feed feed : due) {
			if (rendered >= maxThisFrame) {
				break;
			}
			if (!(minecraft.level.getBlockEntity(feed.camera) instanceof CameraBlockEntity camera)) {
				continue;
			}
			try {
				if (this.renderer.render(feed, camera, config)) {
					feed.hasPicture = true;
					feed.lastRenderNanos = now;
					rendered++;
					PlaybackRecorder.afterRender(feed, camera);
				}
			} catch (RuntimeException e) {
				this.renderFailed(e);
				break;
			}
		}
		long spent = System.nanoTime() - start;
		this.feedNanosAverage = this.feedNanosAverage * 0.9 + spent * 0.1;
		this.adjustBudget(config);
		this.renderer.endFrame();
		this.viewRequested = false;
	}

	/** Never take the game down over a feed: switch feeds off (or just the shader path) and say why in the log. */
	private void renderFailed(RuntimeException e) {
		if (this.drawWithShaders) {
			IrisShaderFeeds.disable(e);
			return;
		}
		Blockwatch.LOGGER.error("Blockwatch feed rendering failed; live feeds are off until you rejoin the world", e);
		this.failed = true;
	}

	private void updateViewFeed(long now) {
		if (this.viewRequested && this.viewCamera != null) {
			Feed feed = this.viewFeed;
			if (feed == null || !feed.camera.equals(this.viewCamera) || feed.width != this.viewWidth || feed.height != this.viewHeight) {
				if (feed != null) {
					feed.close();
				}
				this.viewFeed = new Feed(this.viewCamera, this.viewWidth, this.viewHeight, "view");
			}
			this.lastViewRequestNanos = now;
		} else if (this.viewFeed != null && now - this.lastViewRequestNanos > 1_000_000_000L) {
			this.viewFeed.close();
			this.viewFeed = null;
		}
	}

	private void updateLiveSet(BlockwatchConfig config, long now) {
		List<Map.Entry<BlockPos, Double>> wanted = new ArrayList<>(this.requests.entrySet());
		wanted.sort(Map.Entry.comparingByValue());
		Set<BlockPos> newLive = new HashSet<>();
		for (int i = 0; i < wanted.size() && i < config.maxLiveFeeds; i++) {
			newLive.add(wanted.get(i).getKey());
		}
		for (Map.Entry<BlockPos, Double> entry : wanted) {
			Feed feed = this.feeds.get(entry.getKey());
			if (feed != null) {
				feed.lastRequestNanos = now;
			}
		}
		for (BlockPos camera : newLive) {
			Feed feed = this.feeds.get(camera);
			if (feed != null && feed.width != config.feedWidth) {
				feed.close();
				this.feeds.remove(camera);
				feed = null;
			}
			if (feed == null) {
				feed = new Feed(camera, config.feedWidth, config.feedHeight());
				feed.lastRequestNanos = now;
				this.feeds.put(camera, feed);
			}
		}
		Iterator<Map.Entry<BlockPos, Feed>> iterator = this.feeds.entrySet().iterator();
		while (iterator.hasNext()) {
			Feed feed = iterator.next().getValue();
			if (now - feed.lastRequestNanos > FORGET_AFTER_NANOS) {
				feed.close();
				iterator.remove();
			}
		}
		this.live = newLive;
	}

	private void adjustBudget(BlockwatchConfig config) {
		double budget = config.frameBudgetPercent / 100.0;
		double share = this.feedNanosAverage / Math.max(1.0, this.frameNanosAverage);
		if (share > budget) {
			this.budgetScale = Math.max(0.05, this.budgetScale * 0.92);
		} else if (share < budget * 0.75) {
			this.budgetScale = Math.min(1.0, this.budgetScale * 1.04);
		}
	}

	/** Frees every feed, for example when leaving a world. */
	public void clear() {
		for (Feed feed : this.feeds.values()) {
			feed.close();
		}
		this.feeds.clear();
		this.requests.clear();
		if (this.viewFeed != null) {
			this.viewFeed.close();
			this.viewFeed = null;
		}
		this.viewRequested = false;
		this.live = new HashSet<>();
		this.budgetScale = 1.0;
		this.failed = false;
		IrisShaderFeeds.destroyCopies();
		this.renderer.closeShaderSurfaces();
	}
}
