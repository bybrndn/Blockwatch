package com.blockwatch.client.mixin;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.Lightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
	/** The world's lightmap. Night-vision feeds swap in their own while they draw. */
	@Accessor("lightmap")
	Lightmap blockwatch$lightmap();

	@Mutable
	@Accessor("lightmap")
	void blockwatch$setLightmap(Lightmap lightmap);
}
