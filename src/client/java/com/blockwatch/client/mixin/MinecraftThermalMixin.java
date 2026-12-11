package com.blockwatch.client.mixin;

import com.blockwatch.client.feed.Thermal;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Thermal feeds: warm bodies count as glowing while the feed is drawn, so the game draws their exact silhouettes into
 * its entity-outline buffer (through walls). Answered here rather than in the entity renderer so that culling mods
 * that keep glowing entities (Entity Culling, Sodium) don't hide bodies the player can't see.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftThermalMixin {
	@Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
	private void blockwatch$warmBodiesGlow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
		if (Thermal.isWarm(entity)) {
			cir.setReturnValue(true);
		}
	}
}
