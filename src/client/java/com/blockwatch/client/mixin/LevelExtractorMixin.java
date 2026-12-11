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

	/**
	 * Particles aren't gathered for feeds. Particle mods (Immersive VFX, falling-leaf mods) keep per-frame data that
	 * assumes one gathering per frame; doing it again for a camera made their particles flicker in the player's view.
	 */
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/ParticleEngine;extract(Lnet/minecraft/client/renderer/state/level/ParticlesRenderState;Lnet/minecraft/client/renderer/culling/Frustum;Lnet/minecraft/client/Camera;F)V"))
	private void blockwatch$skipParticlesForFeeds(net.minecraft.client.particle.ParticleEngine engine, net.minecraft.client.renderer.state.level.ParticlesRenderState state,
		net.minecraft.client.renderer.culling.Frustum frustum, net.minecraft.client.Camera camera, float partialTicks,
		com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		if (!FeedRenderer.isRenderingFeed()) {
			original.call(engine, state, frustum, camera, partialTicks);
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
