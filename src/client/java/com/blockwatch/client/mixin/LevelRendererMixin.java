package com.blockwatch.client.mixin;

import com.blockwatch.client.feed.FeedRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.ChunkLoadingRenderState;
import net.minecraft.world.phys.Vec3;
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
