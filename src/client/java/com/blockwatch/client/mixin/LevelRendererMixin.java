package com.blockwatch.client.mixin;

import com.blockwatch.client.feed.FeedRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.ChunkLoadingRenderState;
import net.minecraft.world.phys.Vec3;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps a feed render from disturbing the player's own view: the section grid stays centred on the player,
 * the occlusion graph stays the player's, and translucent sorting stays sorted for the player.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@Shadow
	private void scheduleTranslucentSectionResort(Vec3 cameraPos) {
	}

	/** Set once another mod's sky code fails inside a camera feed: from then on feeds skip the sky (plain sky colour). */
	private static boolean blockwatch$feedSkyBroken;

	/**
	 * Some sky mods (Immersive VFX's sky fog, for one) assume the sky is drawn once a frame and throw when a camera
	 * feed draws it again. In a feed, a sky that throws is dropped (the feed shows its plain sky colour instead) rather
	 * than taking every feed down; the player's own sky is untouched.
	 */
	@WrapOperation(
		method = "lambda$addSkyPass$0",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/SkyRenderer;render(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lnet/minecraft/client/renderer/state/level/SkyRenderState;)V"
		)
	)
	private void blockwatch$guardFeedSky(SkyRenderer sky, GpuBufferSlice fog, SkyRenderState state, Operation<Void> original) {
		if (!FeedRenderer.isRenderingFeed()) {
			original.call(sky, fog, state);
			return;
		}
		if (blockwatch$feedSkyBroken) {
			return;
		}
		try {
			original.call(sky, fog, state);
		} catch (RuntimeException e) {
			blockwatch$feedSkyBroken = true;
			org.slf4j.LoggerFactory.getLogger("blockwatch").warn("Another mod's sky rendering failed inside a camera feed ({}); camera feeds will show a plain sky from now on", e.toString());
		}
	}

	/** Feeds draw no particles (see LevelExtractorMixin): the player's particle list isn't drawn again from a camera. */
	@WrapOperation(method = "submitFeatures", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/state/level/ParticlesRenderState;submit(Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"))
	private void blockwatch$skipParticlesInFeeds(net.minecraft.client.renderer.state.level.ParticlesRenderState particles, net.minecraft.client.renderer.SubmitNodeCollector collector,
		CameraRenderState camera, Operation<Void> original) {
		if (!FeedRenderer.isRenderingFeed()) {
			original.call(particles, collector, camera);
		}
	}

	/** Thermal feeds run Blockwatch's thermal effect over the picture in place of the Glowing outline. */
	@WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ShaderManager;getPostChain(Lnet/minecraft/resources/Identifier;Ljava/util/Set;)Lnet/minecraft/client/renderer/PostChain;"))
	private net.minecraft.client.renderer.PostChain blockwatch$thermalPostEffect(net.minecraft.client.renderer.ShaderManager shaders, net.minecraft.resources.Identifier id,
		java.util.Set<net.minecraft.resources.Identifier> targets, Operation<net.minecraft.client.renderer.PostChain> original) {
		if (FeedRenderer.isRenderingFeed() && com.blockwatch.client.feed.Thermal.active()) {
			return original.call(shaders, com.blockwatch.client.feed.Thermal.POST_EFFECT, targets);
		}
		return original.call(shaders, id, targets);
	}

	@Inject(method = "repositionCamera", at = @At("HEAD"), cancellable = true)
	private void blockwatch$keepSectionGridOnPlayer(CameraRenderState camera, CallbackInfo ci) {
		if (FeedRenderer.isRenderingFeed()) {
			ci.cancel();
		}
	}

	@Redirect(
		method = "render",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;update(Lnet/minecraft/client/renderer/state/level/CameraRenderState;ILnet/minecraft/client/renderer/state/level/ChunkLoadingRenderState;)V"
		)
	)
	private void blockwatch$skipOcclusionUpdateForFeeds(SectionOcclusionGraph graph, CameraRenderState camera, int fov, ChunkLoadingRenderState chunkLoading) {
		if (!FeedRenderer.isRenderingFeed()) {
			graph.update(camera, fov, chunkLoading);
		}
	}

	@Redirect(
		method = "compileSections",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;scheduleTranslucentSectionResort(Lnet/minecraft/world/phys/Vec3;)V")
	)
	private void blockwatch$skipTranslucentResortForFeeds(LevelRenderer self, Vec3 cameraPos) {
		if (!FeedRenderer.isRenderingFeed()) {
			this.scheduleTranslucentSectionResort(cameraPos);
		}
	}
}
