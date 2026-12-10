package com.blockwatch.client.mixin.sodium;

import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = SodiumWorldRenderer.class, remap = false)
public interface SodiumWorldRendererAccessor {
	@Accessor("renderSectionManager")
	RenderSectionManager blockwatch$getRenderSectionManager();

	@Accessor("uniformBufferManager")
	UniformBufferManager blockwatch$getUniformBufferManager();

	@Accessor("useEntityCulling")
	boolean blockwatch$getUseEntityCulling();

	@Accessor("useEntityCulling")
	void blockwatch$setUseEntityCulling(boolean useEntityCulling);

	@Accessor("lastFogParameters")
	FogParameters blockwatch$getLastFogParameters();

	@Accessor("lastFogParameters")
	void blockwatch$setLastFogParameters(FogParameters fogParameters);
}
