package com.blockwatch.client.mixin.compat;

import com.blockwatch.client.feed.FeedRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons loads extra detail where the player's camera is zoomed in (a spyglass, a zoom mod), judged by how
 * narrow the field of view is. A camera's lens is narrower than the player's, so every feed looked like a zoom, and the
 * one shared zoom state flipped between "zoomed" and "not" every frame, which made its terrain keep changing detail.
 * Feeds leave the zoom state as the player's view set it.
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.CameraZoom", remap = false)
public abstract class DistantHorizonsZoomMixin {
	@Inject(method = "update", at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$ignoreFeedLens(@org.spongepowered.asm.mixin.injection.Coerce Object renderState, CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}
}
