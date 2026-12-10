package com.blockwatch.client.mixin.sodium;

import net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = UniformBufferManager.class, remap = false)
public interface UniformBufferManagerAccessor {
	@Accessor("hasUpdatedThisFrame")
	void blockwatch$setHasUpdatedThisFrame(boolean updated);
}
