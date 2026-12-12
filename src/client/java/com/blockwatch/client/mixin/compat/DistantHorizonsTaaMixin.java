package com.blockwatch.client.mixin.compat;

import com.blockwatch.client.feed.FeedRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distant Horizons' anti-aliasing (TAA) blends each picture with the previous one, kept in a single history image along
 * with the previous camera. Feeds and the player's view take turns, so each blended in the other's last picture: the
 * distant terrain vibrated. TAA writes its result back into DH's colour image, so skipping it in a feed simply leaves
 * the feed's plain picture, and the player's history is untouched.
 */
@Pseudo
@Mixin(targets = {
	"com.seibel.distanthorizons.common.render.blaze.postProcessing.BlazeDhTaaRenderer",
	"com.seibel.distanthorizons.common.render.openGl.postProcessing.antialiasing.GlDhTaaRenderer"
}, remap = false)
public abstract class DistantHorizonsTaaMixin {
	@Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$noTaaInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}
}
