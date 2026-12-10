package com.blockwatch.client.mixin;

import com.blockwatch.client.feed.FeedRenderer;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stops a feed's extraction pass from consuming state that belongs to the player's view. */
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
	@Redirect(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/SectionUpdateTracker;repositionCamera(Lnet/minecraft/core/SectionPos;)V"))
	private void blockwatch$keepUpdateTrackerOnPlayer(SectionUpdateTracker tracker, SectionPos pos) {
		if (!FeedRenderer.isRenderingFeed()) {
			tracker.repositionCamera(pos);
		}
	}

	/** Chunk load and unload notices are double-buffered; leave them for the player's next frame. */
	@Redirect(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientChunkCache;flipUpdateTrackingSets()V"))
	private void blockwatch$keepChunkLoadNotices(ClientChunkCache cache) {
		if (!FeedRenderer.isRenderingFeed()) {
			cache.flipUpdateTrackingSets();
		}
	}

	@Inject(method = "extractGizmos", at = @At("HEAD"), cancellable = true)
	private void blockwatch$skipGizmos(CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}
}
