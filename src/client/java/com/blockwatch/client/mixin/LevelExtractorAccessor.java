package com.blockwatch.client.mixin;

import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelExtractor.class)
public interface LevelExtractorAccessor {
	@Accessor("shouldInvalidateCompiledGeometry")
	boolean blockwatch$shouldInvalidateCompiledGeometry();

	@Accessor("shouldResetLevelRenderData")
	boolean blockwatch$shouldResetLevelRenderData();

	@Accessor("shouldResetSkyRenderer")
	boolean blockwatch$shouldResetSkyRenderer();

	@Accessor("lastViewDistance")
	int blockwatch$lastViewDistance();
}
