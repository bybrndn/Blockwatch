package com.blockwatch.client.mixin.compat;

import com.blockwatch.client.feed.FeedRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Swinging Lanterns logs a line whenever its off-screen cull switches on or off. A feed camera reports a captured
 * frustum (so the game doesn't re-cull for it), which Swinging Lanterns reads as the debug frustum capture, so it
 * logged "off" for every feed and "on" for the next player frame. Its reports are skipped during feeds; what it does
 * is unchanged.
 */
@Pseudo
@Mixin(targets = "dev.rilith.swinginglanterns.client.util.LanternDrawCull", remap = false)
public abstract class SwingingLanternsFeedMixin {
	@Inject(method = "report", at = @At("HEAD"), cancellable = true, require = 0)
	private static void blockwatch$quietInFeeds(int state, CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}
}
