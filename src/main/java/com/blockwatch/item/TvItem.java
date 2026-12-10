package com.blockwatch.item;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** A TV item: places the TV flat on a wall, or the corner version (turned 45°) when you sneak. */
public class TvItem extends BlockItem {
	private final Block corner;

	public TvItem(Block block, Block corner, Properties properties) {
		super(block, properties);
		this.corner = corner;
	}

	@Override
	protected @Nullable BlockState getPlacementState(BlockPlaceContext context) {
		if (context.getPlayer() != null && context.getPlayer().isSecondaryUseActive()) {
			BlockState state = this.corner.getStateForPlacement(context);
			return state != null && this.canPlace(context, state) ? state : null;
		}
		return super.getPlacementState(context);
	}
}
