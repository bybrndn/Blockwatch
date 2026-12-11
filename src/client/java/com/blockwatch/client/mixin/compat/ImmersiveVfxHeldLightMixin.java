package com.blockwatch.client.mixin.compat;

import com.blockwatch.client.feed.FeedRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Immersive VFX lights the view from the item the player holds, placing that light at the camera it draws from. In a
 * feed that's the security camera, so every camera glowed as if it held the player's torch. During a feed the player
 * holds nothing, as far as Immersive VFX's held light is concerned.
 */
@Pseudo
@Mixin(targets = "com.shinyflvres.immersivevfx.client.VfxHeldLight", remap = false)
public abstract class ImmersiveVfxHeldLightMixin {
	@Inject(method = "level()I", at = @At("HEAD"), cancellable = true, require = 0)
	private static void blockwatch$noHeldLightInFeeds(CallbackInfoReturnable<Integer> cir) {
		if (FeedRenderer.isRenderingFeed()) {
			cir.setReturnValue(0);
		}
	}

	@Inject(method = "strongest", at = @At("HEAD"), cancellable = true, require = 0)
	private static void blockwatch$noHeldItemInFeeds(CallbackInfoReturnable<ItemStack> cir) {
		if (FeedRenderer.isRenderingFeed()) {
			cir.setReturnValue(ItemStack.EMPTY);
		}
	}
}
