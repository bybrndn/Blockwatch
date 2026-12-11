package com.blockwatch.client.mixin;

import com.blockwatch.client.feed.Thermal;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Thermal feeds: warm bodies' outlines are plain white (see MinecraftThermalMixin for why they glow). */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererThermalMixin {
	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getTeamColor()I"))
	private int blockwatch$warmBodiesWhite(Entity entity, Operation<Integer> original) {
		return Thermal.isWarm(entity) ? 0xFFFFFF : original.call(entity);
	}
}
