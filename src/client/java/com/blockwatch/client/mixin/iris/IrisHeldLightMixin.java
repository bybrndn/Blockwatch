package com.blockwatch.client.mixin.iris;

import com.blockwatch.client.feed.FeedRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Iris tells shader packs what the player holds (heldItemId, heldBlockLightValue, ...), and packs light the view from
 * the camera with it. Shaders-in-feeds pipelines update these too, so every security camera glowed with the player's
 * torch. Inside a feed the held item reads as nothing.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.uniforms.IdMapUniforms$HeldItemSupplier", remap = false)
public abstract class IrisHeldLightMixin {
	@Shadow
	private void invalidate() {
	}

	@Inject(method = "update", at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$emptyHandsInFeeds(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			this.invalidate();
			ci.cancel();
		}
	}
}
