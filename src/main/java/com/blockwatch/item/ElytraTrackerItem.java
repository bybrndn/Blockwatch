package com.blockwatch.item;

import com.blockwatch.registry.ModComponents;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

/**
 * Elytra Tracker: carry it anywhere in your inventory. Right-click an Elytra Launcher with it to bind it. If you fall
 * while it's bound to a launcher in range, it burns out (and recharges slowly) and calls that launcher's elytra to you.
 */
public class ElytraTrackerItem extends Item {
	public ElytraTrackerItem(Item.Properties properties) {
		super(properties);
	}

	@Override
	public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
		GlobalPos bound = stack.get(ModComponents.LINKED_LAUNCHER);
		if (bound == null) {
			tooltip.accept(Component.translatable("item.blockwatch.elytra_tracker.unbound").withStyle(ChatFormatting.GRAY));
			return;
		}
		var pos = bound.pos();
		tooltip.accept(Component.translatable("item.blockwatch.elytra_tracker.bound", pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.GRAY));
	}

	@Override
	public boolean isFoil(ItemStack stack) {
		return stack.has(ModComponents.LINKED_LAUNCHER);
	}
}
