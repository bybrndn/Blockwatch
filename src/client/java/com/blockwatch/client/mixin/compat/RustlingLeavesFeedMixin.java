package com.blockwatch.client.mixin.compat;

import com.blockwatch.client.feed.FeedRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets Rustling Leaves' ground leaves show in camera feeds without disturbing the player's view.
 *
 * Each draw, Rustling Leaves collects leaf tiles around the camera it was given, rebuilds the changed ones, and
 * rebuilds its falling-leaf mesh in place (positions relative to that camera). Doing that again for a feed made the
 * player's tiles churn (flicker) and overwrote the falling-leaf mesh the player's view had already queued to draw, so
 * the player saw the feed's falling leaves in the wrong place (inside blocks, unlit). During a feed: tiles are
 * neither collected nor rebuilt (the feed draws the player's existing tiles from its own point of view), the
 * falling-leaf meshes aren't rebuilt, and they aren't drawn in the feed (they'd be placed relative to the player).
 */
@Pseudo
@Mixin(targets = "com.pockyl.rustling_leaves.client.LeafRenderer", remap = false)
public abstract class RustlingLeavesFeedMixin {
	@Shadow
	private boolean movingEmpty;

	@Shadow
	private boolean movingShadowsEmpty;

	@Unique
	private boolean blockwatch$savedMovingEmpty;

	@Unique
	private boolean blockwatch$savedMovingShadowsEmpty;

	@Inject(method = "collectTiles", at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$keepPlayerTiles(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}

	@Inject(method = "rebuildTiles", at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$noRebuildInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}

	@Inject(method = "buildMoving", at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$keepPlayerFallingLeaves(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}

	@Inject(method = "render", at = @At("HEAD"), require = 0)
	private void blockwatch$hideFallingLeavesInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			this.blockwatch$savedMovingEmpty = this.movingEmpty;
			this.blockwatch$savedMovingShadowsEmpty = this.movingShadowsEmpty;
			this.movingEmpty = true;
			this.movingShadowsEmpty = true;
		}
	}

	@Inject(method = "render", at = @At("RETURN"), require = 0)
	private void blockwatch$restoreFallingLeaves(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			this.movingEmpty = this.blockwatch$savedMovingEmpty;
			this.movingShadowsEmpty = this.blockwatch$savedMovingShadowsEmpty;
		}
	}
}
