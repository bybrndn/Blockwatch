package com.blockwatch.client.mixin.iris;

import com.blockwatch.client.config.BlockwatchConfig;
import com.blockwatch.client.feed.FeedRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The shadow pass draws the whole world again from the sun, for every feed: the biggest cost of shaders in feeds.
 * Unless "Shadows in feeds" is on, feeds skip it; the feed's shadow map then stays empty, so nothing in it is shadowed.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.IrisRenderingPipeline", remap = false)
public class IrisShadowMixin {
	@Inject(method = "renderShadows", at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$skipShadowsInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed() && !BlockwatchConfig.get().shadowsInFeeds) {
			ci.cancel();
		}
	}
}
