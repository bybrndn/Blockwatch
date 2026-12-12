package com.blockwatch.client.mixin.compat;

import com.blockwatch.client.compat.DistantHorizonsCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tells Distant Horizons how far real chunks reach around a camera while it draws for that camera's feed. DH starts
 * its terrain a little inside "the vanilla render distance"; the feed's real chunks end sooner than the player's.
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftRenderWrapper", remap = false)
public abstract class DistantHorizonsRenderWrapperMixin {
	@Inject(method = "getRenderDistance", at = @At("HEAD"), cancellable = true, require = 0)
	private void blockwatch$feedRenderDistance(CallbackInfoReturnable<Integer> cir) {
		int distance = DistantHorizonsCompat.renderDistanceOverride();
		if (distance > 0) {
			cir.setReturnValue(distance);
		}
	}
}
