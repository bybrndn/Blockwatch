package com.blockwatch.client.mixin;

import com.blockwatch.client.feed.FeedManager;
import com.blockwatch.client.feed.FeedRenderer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.GameRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Shadow
	@Final
	private GameRenderState gameRenderState;

	/** While a feed renders, everything that asks for the main target draws into the feed's target instead. */
	@Inject(method = "mainRenderTarget", at = @At("HEAD"), cancellable = true)
	private void blockwatch$redirectMainTarget(CallbackInfoReturnable<RenderTarget> cir) {
		RenderTarget feedTarget = FeedRenderer.activeTarget();
		if (feedTarget != null) {
			cir.setReturnValue(feedTarget);
		}
	}

	/** While Distant Horizons draws its terrain for a feed, it reads the feed's camera instead of the player's. */
	@Inject(method = "mainCamera", at = @At("HEAD"), cancellable = true)
	private void blockwatch$cameraForDistantHorizons(CallbackInfoReturnable<net.minecraft.client.Camera> cir) {
		if (com.blockwatch.client.compat.DistantHorizonsCompat.cameraSwapActive()) {
			cir.setReturnValue(FeedRenderer.activeFeedCamera());
		}
	}

	/** After the world is drawn for this frame and before the HUD, redraw any feeds that are due. */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/fog/FogRenderer;endFrame()V"))
	private void blockwatch$renderFeeds(CallbackInfo ci) {
		if (this.gameRenderState.shouldRenderLevel) {
			FeedManager.get().renderDueFeeds();
		}
	}
}
