package com.blockwatch.client.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SkyRenderer;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelRenderer.class)
public interface LevelRendererAccessor {
	@Accessor("skyRenderer")
	@Nullable SkyRenderer blockwatch$getSkyRenderer();

	@Accessor("skyRenderer")
	void blockwatch$setSkyRenderer(@Nullable SkyRenderer skyRenderer);

	@Accessor("featureRenderDispatcher")
	net.minecraft.client.renderer.feature.FeatureRenderDispatcher blockwatch$featureRenderDispatcher();
}
