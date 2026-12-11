package com.blockwatch.client.mixin.compat;

import com.blockwatch.client.feed.FeedRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Immersive VFX does its per-frame work through VfxHooks: extract (steps its particle and ambient-mote simulation
 * around the camera and rebuilds the frame's batches), submit, afterSky and afterOpaqueBlocks. It assumes one pass per
 * frame, so a camera feed running them again moved its motes around the feed camera and clobbered the player's
 * batches (particles flickered in the player's view). Feeds skip all four; they show no Immersive VFX particles, sky
 * effects or grass, and the player's view is left alone.
 */
@Pseudo
@Mixin(targets = "com.shinyflvres.immersivevfx.client.VfxHooks", remap = false)
public abstract class ImmersiveVfxFeedMixin {
	@Inject(method = "extract", at = @At("HEAD"), cancellable = true, require = 0)
	private static void blockwatch$noExtractInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}

	@Inject(method = "submit", at = @At("HEAD"), cancellable = true, require = 0)
	private static void blockwatch$noSubmitInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}

	@Inject(method = "afterSky", at = @At("HEAD"), cancellable = true, require = 0)
	private static void blockwatch$noSkyInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}

	@Inject(method = "afterOpaqueBlocks", at = @At("HEAD"), cancellable = true, require = 0)
	private static void blockwatch$noOpaqueHookInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}
}
