package com.blockwatch.client.mixin.sodium;

import com.blockwatch.client.compat.SodiumCompat;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While a camera feed draws through Sodium, Sodium still runs its per-frame terrain setup. Seeing a different camera
 * from the player's, it would rebuild its render list from the player's own culling (so anything the player isn't
 * looking at vanished from the feed), start a new culling pass from the feed's camera, and re-sort translucent
 * geometry for it. During a feed these steps are skipped: the camera's own list (from SodiumCompat) is drawn, and
 * the player's culling and sorting carry on untouched.
 */
@Mixin(value = RenderSectionManager.class, remap = false)
public abstract class RenderSectionManagerFeedMixin {
	@Inject(method = "notifyChangedCamera", at = @At("HEAD"), cancellable = true)
	private void blockwatch$keepCameraForFeed(CallbackInfo ci) {
		if (SodiumCompat.isActive()) {
			ci.cancel();
		}
	}

	@Inject(method = "prepareFrame", at = @At("HEAD"), cancellable = true)
	private void blockwatch$skipPrepareFrameForFeed(CallbackInfo ci) {
		if (SodiumCompat.isActive()) {
			ci.cancel();
		}
	}

	@Inject(method = "prepareRenderTrees", at = @At("HEAD"), cancellable = true)
	private void blockwatch$skipCullingForFeed(CallbackInfo ci) {
		if (SodiumCompat.isActive()) {
			ci.cancel();
		}
	}

	@Inject(method = "finalizeRenderLists", at = @At("HEAD"), cancellable = true)
	private void blockwatch$keepFeedRenderLists(CallbackInfo ci) {
		if (SodiumCompat.isActive()) {
			ci.cancel();
		}
	}

	@Inject(method = "processGFNIMovement", at = @At("HEAD"), cancellable = true)
	private void blockwatch$skipSortingForFeed(CallbackInfo ci) {
		if (SodiumCompat.isActive()) {
			ci.cancel();
		}
	}
}
