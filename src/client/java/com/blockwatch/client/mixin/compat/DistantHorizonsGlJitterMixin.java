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
 * With anti-aliasing on, Distant Horizons shifts its terrain by a fraction of a pixel every frame (8 positions) and lets
 * TAA average them out. Feeds skip TAA (DistantHorizonsTaaMixin), so in a feed the shift showed as vibration. While a
 * feed draws, the frame index is set so DH's own step lands on a negative value, which its shader reads as "no shift"
 * ((-2 + 1) % 8 is -1; a pass that doesn't step sees -2, also negative). The player's index is put back afterwards.
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.render.openGl.terrain.GlDhTerrainShaderProgram", remap = false)
public abstract class DistantHorizonsGlJitterMixin {
	@Shadow
	private int frameIndexMod8;

	@Unique
	private int blockwatch$playerFrameIndex;

	@Unique
	private boolean blockwatch$inFeed;

	@Inject(method = "fillUniformData", at = @At("HEAD"), require = 0)
	private void blockwatch$noJitterInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			this.blockwatch$inFeed = true;
			this.blockwatch$playerFrameIndex = this.frameIndexMod8;
			this.frameIndexMod8 = -2;
		}
	}

	@Inject(method = "fillUniformData", at = @At("RETURN"), require = 0)
	private void blockwatch$restoreJitter(CallbackInfo ci) {
		if (this.blockwatch$inFeed) {
			this.blockwatch$inFeed = false;
			this.frameIndexMod8 = this.blockwatch$playerFrameIndex;
		}
	}
}
