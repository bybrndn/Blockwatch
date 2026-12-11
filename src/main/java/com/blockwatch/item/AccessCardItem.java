package com.blockwatch.item;

import com.blockwatch.block.entity.ConsoleBlockEntity;
import com.blockwatch.registry.ModComponents;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Access Card: opens one Camera Console for whoever carries it (anywhere in the inventory). The console's owner keys
 * a card by right-clicking the console with it; sneak-right-clicking with one of its cards revokes every card for
 * that console (and re-keys the one in hand).
 */
public class AccessCardItem extends Item {
	public AccessCardItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Level level = context.getLevel();
		Player player = context.getPlayer();
		if (player == null || !(level.getBlockEntity(context.getClickedPos()) instanceof ConsoleBlockEntity console)) {
			return InteractionResult.PASS;
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		ItemStack stack = context.getItemInHand();
		console.claim(player);
		AccessKey key = stack.get(ModComponents.ACCESS_KEY);
		GlobalPos here = GlobalPos.of(level.dimension(), context.getClickedPos());
		boolean forThis = key != null && key.console().equals(here);
		if (!console.isOwner(player)) {
			if (forThis && key.version() == console.keyVersion()) {
				player.sendOverlayMessage(Component.translatable("message.blockwatch.card_valid"));
			} else {
				player.sendOverlayMessage(Component.translatable("message.blockwatch.card_not_owner", console.ownerName()).withStyle(ChatFormatting.RED));
				level.playSound(null, context.getClickedPos(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 0.6F, 0.5F);
			}
			return InteractionResult.SUCCESS;
		}
		if (player.isSecondaryUseActive() && forThis) {
			console.revokeCards();
			stack.set(ModComponents.ACCESS_KEY, new AccessKey(here, console.keyVersion(), console.ownerName()));
			console.addKeyedCards(stack.getCount());
			player.sendOverlayMessage(Component.translatable("message.blockwatch.cards_revoked").withStyle(ChatFormatting.GOLD));
			level.playSound(null, context.getClickedPos(), SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 0.7F, 1.4F);
			return InteractionResult.SUCCESS;
		}
		if (forThis && key.version() == console.keyVersion()) {
			player.sendOverlayMessage(Component.translatable("message.blockwatch.card_already"));
			return InteractionResult.SUCCESS;
		}
		stack.set(ModComponents.ACCESS_KEY, new AccessKey(here, console.keyVersion(), console.ownerName()));
		console.addKeyedCards(stack.getCount());
		player.sendOverlayMessage(Component.translatable("message.blockwatch.card_keyed").withStyle(ChatFormatting.GREEN));
		level.playSound(null, context.getClickedPos(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.6F, 1.6F);
		return InteractionResult.SUCCESS;
	}

	@Override
	public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
		AccessKey key = stack.get(ModComponents.ACCESS_KEY);
		if (key == null) {
			tooltip.accept(Component.translatable("item.blockwatch.access_card.blank").withStyle(ChatFormatting.GRAY));
			return;
		}
		var pos = key.console().pos();
		tooltip.accept(Component.translatable("item.blockwatch.access_card.keyed", pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.GRAY));
		tooltip.accept(Component.translatable("item.blockwatch.access_card.owner", key.owner()).withStyle(ChatFormatting.DARK_GRAY));
	}

	@Override
	public boolean isFoil(ItemStack stack) {
		return stack.has(ModComponents.ACCESS_KEY);
	}
}
