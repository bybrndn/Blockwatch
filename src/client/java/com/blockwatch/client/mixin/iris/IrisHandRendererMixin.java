package com.blockwatch.client.mixin.iris;

import com.blockwatch.client.feed.FeedRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With shaders on, Iris draws the player's hand inside the world render; a camera feed has no hand. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pathways.HandRenderer", remap = false)
public class IrisHandRendererMixin {
	@Inject(method = {"renderSolid", "renderTranslucent"}, at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$noHandInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}
}
