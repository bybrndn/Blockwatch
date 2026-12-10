package com.blockwatch.client.mixin;

import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(FeatureRenderDispatcher.class)
public interface FeatureRenderDispatcherAccessor {
	/** The one reusable frame the world renderer opens at the start of each render and closes at the end. */
	@Accessor("preparedFrame")
	FeatureRenderDispatcher.PreparedFrame blockwatch$preparedFrame();
}
