package com.blockwatch.client.mixin.iris;

import com.blockwatch.client.compat.IrisShaderFeeds;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * When Iris tears down its pipelines (shaders turned off, pack changed or reloaded), Blockwatch's shaders-in-feeds
 * copies go first, the way Iris destroys all of its own shader pipelines before making the next one. They used to be
 * freed on the next feed pass, after Iris had already switched to its plain pipeline, and the player's view was left
 * with stretched, laggy geometry until shaders were turned back on.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.PipelineManager", remap = false)
public abstract class IrisPipelineManagerMixin {
	@Inject(method = "destroyPipeline", at = @At("HEAD"), require = 0)
	private void blockwatch$destroyFeedCopiesFirst(CallbackInfo ci) {
		IrisShaderFeeds.destroyCopiesIfIdle();
	}
}
