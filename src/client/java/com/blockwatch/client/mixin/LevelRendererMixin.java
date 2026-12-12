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

	/** Set once the cloud renderer fails inside a camera feed: from then on feeds draw no clouds. */
	private static boolean blockwatch$feedCloudsBroken;

	/**
	 * The cloud renderer keeps a small ring of buffers and waits on a fence when it wraps. A feed prepares the clouds a
	 * second (third, ...) time in one frame, which can wrap it and throw "Cannot wait on a fence for the current submit".
	 * That used to take every feed down. Now a feed that hits it just drops its clouds; the player's own clouds are untouched.
	 */
	@WrapOperation(
		method = "prepareTranslucents",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/CloudRenderer;prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V"
		)
	)
	private void blockwatch$guardFeedCloudPrepare(net.minecraft.client.renderer.CloudRenderer clouds, int color, net.minecraft.client.CloudStatus status, float height, int range, Vec3 pos, long time, float partial, Operation<Void> original) {
		if (!FeedRenderer.isRenderingFeed()) {
			original.call(clouds, color, status, height, range, pos, time, partial);
			return;
		}
		if (blockwatch$feedCloudsBroken) {
			return;
		}
		try {
			original.call(clouds, color, status, height, range, pos, time, partial);
		} catch (RuntimeException e) {
			blockwatch$feedCloudsBroken = true;
			org.slf4j.LoggerFactory.getLogger("blockwatch").warn("Cloud rendering failed inside a camera feed ({}); camera feeds will draw no clouds from now on", e.toString());
		}
	}

	@WrapOperation(
		method = "executeClassicTransparency",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/CloudRenderer;render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V"
		)
	)
	private void blockwatch$guardFeedCloudsClassic(net.minecraft.client.renderer.CloudRenderer clouds, net.minecraft.client.CloudStatus status, com.mojang.renderpearl.api.commands.RenderPass pass, Operation<Void> original) {
		if (FeedRenderer.isRenderingFeed() && blockwatch$feedCloudsBroken) {
			return;
		}
		original.call(clouds, status, pass);
	}

	@WrapOperation(
		method = "executeOit",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/CloudRenderer;renderOit(Lnet/minecraft/client/CloudStatus;Lnet/minecraft/client/renderer/oit/OitStage;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lnet/minecraft/client/renderer/oit/OitRenderPassProvider$Parameters;)V"
		)
	)
	private void blockwatch$guardFeedCloudsOit(net.minecraft.client.renderer.CloudRenderer clouds, net.minecraft.client.CloudStatus status, net.minecraft.client.renderer.oit.OitStage stage, com.mojang.renderpearl.api.textures.GpuTextureView view, net.minecraft.client.renderer.oit.OitRenderPassProvider.Parameters parameters, Operation<Void> original) {
		if (FeedRenderer.isRenderingFeed() && blockwatch$feedCloudsBroken) {
			return;
		}
		original.call(clouds, status, stage, view, parameters);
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
