package com.blockwatch.client.mixin.sodium;

import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.SortedRenderLists;
import net.caffeinemc.mods.sodium.client.render.chunk.tree.RemovableMultiForest;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = RenderSectionManager.class, remap = false)
public interface RenderSectionManagerAccessor {
	@Accessor("renderLists")
	SortedRenderLists blockwatch$getRenderLists();

	@Accessor("renderLists")
	void blockwatch$setRenderLists(SortedRenderLists renderLists);

	/** Every section Sodium has meshed with something to draw, whether or not the player can see it. */
	@Accessor("renderableSectionTree")
	RemovableMultiForest blockwatch$getRenderableSectionTree();

	@Invoker("invalidateRenderLists")
	void blockwatch$invalidateRenderLists();
}
