package com.blockwatch.shield;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Blocks behind a closed blast shield (panes, doors, trapdoors): doors can't be opened and nothing there is blown up
 * (the shutter takes the blast) until it opens again. They can still be broken by hand. Server side only; each shield adds and removes its own column.
 */
public final class ShieldProtection {
	private static final Map<ResourceKey<Level>, Set<BlockPos>> CELLS = new HashMap<>();

	private ShieldProtection() {
	}

	public static void add(Level level, Collection<BlockPos> cells) {
		if (!level.isClientSide() && !cells.isEmpty()) {
			CELLS.computeIfAbsent(level.dimension(), key -> new HashSet<>()).addAll(cells);
		}
	}

	public static void remove(Level level, Collection<BlockPos> cells) {
		Set<BlockPos> set = CELLS.get(level.dimension());
		if (set != null) {
			set.removeAll(cells);
		}
	}

	public static boolean any(Level level) {
		Set<BlockPos> set = CELLS.get(level.dimension());
		return set != null && !set.isEmpty();
	}

	public static boolean isProtected(Level level, BlockPos pos) {
		Set<BlockPos> set = CELLS.get(level.dimension());
		return set != null && set.contains(pos);
	}

	private static boolean opens(BlockState state) {
		return state.getBlock() instanceof DoorBlock || state.getBlock() instanceof TrapDoorBlock || state.getBlock() instanceof FenceGateBlock;
	}

	public static void init() {
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!level.isClientSide() && isProtected(level, hit.getBlockPos()) && opens(level.getBlockState(hit.getBlockPos()))) {
				return InteractionResult.FAIL;
			}
			return InteractionResult.PASS;
		});
		ServerLevelEvents.UNLOAD.register((server, level) -> CELLS.remove(level.dimension()));
	}
}
