package com.blockwatch.client.mixin.compat;

import com.blockwatch.client.compat.DistantHorizonsCompat;
import com.blockwatch.client.feed.FeedRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons' draw calls, as they run inside a camera feed.
 *
 * With "Distant Horizons terrain in feeds" off, they are skipped. With it on, DH is told it is drawing for the feed
 * (so it reads the feed's camera, see GameRendererMixin and DistantHorizonsRenderWrapperMixin), and its camera speed
 * tracker is paused: DH measures speed between the cameras it sees, and the jump from the player to a camera would
 * read as extreme speed and shrink DH's overlap with real chunks. DH's edge fade passes are skipped in feeds: they
 * work on the game's main picture, which in a feed is a different size.
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.api.internal.ClientApi", remap = false)
public abstract class DistantHorizonsFeedMixin {
	@Shadow
	private long msSinceLastSpeedCheck;

	@Unique
	private long blockwatch$savedSpeedStamp;

	@Unique
	private boolean blockwatch$inFeed;

	@Inject(method = {"renderLods", "renderDeferredLodsForShaders"}, at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$enterFeed(CallbackInfo ci) {
		if (!FeedRenderer.isRenderingFeed()) {
			return;
		}
		if (!DistantHorizonsCompat.lodsInFeeds()) {
			ci.cancel();
			return;
		}
		this.blockwatch$savedSpeedStamp = this.msSinceLastSpeedCheck;
		this.msSinceLastSpeedCheck = System.currentTimeMillis();
		this.blockwatch$inFeed = true;
		DistantHorizonsCompat.enterLodRender();
	}

	@Inject(method = {"renderLods", "renderDeferredLodsForShaders"}, at = @At("RETURN"), require = 0)
	private void blockwatch$leaveFeed(CallbackInfo ci) {
		if (this.blockwatch$inFeed) {
			this.blockwatch$inFeed = false;
			this.msSinceLastSpeedCheck = this.blockwatch$savedSpeedStamp;
			DistantHorizonsCompat.exitLodRender();
		}
	}

	@Inject(method = {"renderFadeOpaque", "renderFadeTransparent"}, at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$noFadeInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}
}
