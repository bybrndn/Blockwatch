package com.blockwatch.item;

import com.blockwatch.block.CameraConsoleBlock;
import com.blockwatch.block.DeskMonitorBlock;
import com.blockwatch.block.DomeCameraBlock;
import com.blockwatch.block.MultiblockScreenBlock;
import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.block.entity.ConsoleBlockEntity;
import com.blockwatch.block.entity.ScreenBlockEntity;
import com.blockwatch.registry.ModComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Right-click a camera to copy its link, then right-click a monitor or TV to show that camera.
 * On the large TV, the quarter you aim at gets the camera. Sneak and right-click a screen to clear it
 * (or the aimed quarter), and sneak-right-click the air to forget the copied camera.
 */
public class CameraLinkerItem extends Item {
	public CameraLinkerItem(Item.Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Level level = context.getLevel();
		BlockPos pos = context.getClickedPos();
		BlockState state = level.getBlockState(pos);
		Player player = context.getPlayer();
		ItemStack stack = context.getItemInHand();

		if (state.getBlock() instanceof DomeCameraBlock) {
			if (!level.isClientSide() && level.getBlockEntity(pos) instanceof CameraBlockEntity camera) {
				if (player != null && player.isSecondaryUseActive()) {
					clearSelection(stack, player);
				} else {
					toggleSelected(stack, player, GlobalPos.of(level.dimension(), pos.immutable()), camera.getDisplayName());
				}
			}
			return InteractionResult.SUCCESS;
		}

		if (state.getBlock() instanceof com.blockwatch.block.LockdownPanelBlock) {
			if (!level.isClientSide() && level.getBlockEntity(pos) instanceof com.blockwatch.block.entity.LockdownPanelBlockEntity panel) {
				if (player != null && player.isSecondaryUseActive()) {
					panel.clear();
					message(player, Component.translatable("message.blockwatch.panel_cleared"));
				} else {
					stack.set(ModComponents.LINKED_PANEL, GlobalPos.of(level.dimension(), pos.immutable()));
					message(player, Component.translatable("message.blockwatch.panel_copied", panel.shieldCount()));
				}
			}
			return InteractionResult.SUCCESS;
		}

		if (state.getBlock() instanceof CameraConsoleBlock) {
			if (!level.isClientSide() && level.getBlockEntity(pos) instanceof ConsoleBlockEntity console) {
				linkConsole(console, level, player, stack);
			}
			return InteractionResult.SUCCESS;
		}

		boolean isScreen = state.getBlock() instanceof DeskMonitorBlock || state.getBlock() instanceof MultiblockScreenBlock;
		if (!isScreen) {
			return InteractionResult.PASS;
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}

		BlockPos screenPos = pos;
		int slot = 0;
		boolean quarters = false;
		if (state.getBlock() instanceof MultiblockScreenBlock multiblock) {
			screenPos = multiblock.mainPos(state, pos);
			slot = multiblock.slotAt(state, pos, context.getClickLocation());
			quarters = multiblock.cameraSlots() >= 4;
		}
		if (!(level.getBlockEntity(screenPos) instanceof ScreenBlockEntity screen)) {
			return InteractionResult.SUCCESS;
		}

		if (player != null && player.isSecondaryUseActive()) {
			// Sneak-click clears: the whole screen while it shows one picture, otherwise the clicked quarter.
			if (screen.linkedCount() == 0) {
				message(player, Component.translatable("message.blockwatch.nothing_linked"));
			} else if (!quarters || screen.linkedCount() == 1) {
				screen.clearCameras();
				message(player, Component.translatable("message.blockwatch.unlinked"));
			} else if (screen.getCamera(slot) == null) {
				message(player, Component.translatable("message.blockwatch.quarter_empty", quarterName(slot)));
			} else {
				screen.setCamera(slot, null);
				message(player, Component.translatable("message.blockwatch.unlinked_quarter", quarterName(slot)));
			}
			return InteractionResult.SUCCESS;
		}

		java.util.List<CameraBlockEntity> cameras = usableSelection(level, player, stack);
		if (cameras.isEmpty()) {
			return InteractionResult.SUCCESS;
		}
		if (quarters) {
			// From the aimed quarter on, one camera per quarter (up to four).
			int count = Math.min(4, cameras.size());
			for (int i = 0; i < count; i++) {
				screen.setCamera((slot + i) % 4, cameras.get(i).getBlockPos());
			}
			if (count == 1) {
				message(player, Component.translatable("message.blockwatch.linked_quarter", cameras.get(0).getDisplayName(), quarterName(slot)));
			} else {
				message(player, Component.translatable("message.blockwatch.linked_many", count));
			}
		} else if (cameras.size() == 1) {
			CameraBlockEntity camera = cameras.get(0);
			// A screen that already shows a camera gets this one added: they take turns.
			int count = screen.addToRotation(camera.getBlockPos());
			if (count == 0) {
				message(player, Component.translatable("message.blockwatch.already_on_screen", camera.getDisplayName()));
			} else if (count < 0) {
				message(player, Component.translatable("message.blockwatch.rotation_full", ScreenBlockEntity.MAX_CYCLE));
			} else if (count == 1) {
				message(player, Component.translatable("message.blockwatch.linked", camera.getDisplayName()));
			} else {
				message(player, Component.translatable("message.blockwatch.rotation_added", camera.getDisplayName(), count, screen.cycleSeconds()));
			}
		} else {
			// Several selected: they all go on, taking turns.
			int total = 0;
			for (CameraBlockEntity camera : cameras) {
				int count = screen.addToRotation(camera.getBlockPos());
				if (count < 0) {
					message(player, Component.translatable("message.blockwatch.rotation_full", ScreenBlockEntity.MAX_CYCLE));
					return InteractionResult.SUCCESS;
				}
				total = Math.max(total, count);
			}
			message(player, Component.translatable("message.blockwatch.rotation_many", Math.max(total, cameras.size()), screen.cycleSeconds()));
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		if (player.isShiftKeyDown() && !selection(stack).isEmpty()) {
			if (!level.isClientSide()) {
				clearSelection(stack, player);
			}
			return InteractionResult.SUCCESS;
		}
		return InteractionResult.PASS;
	}

	/** Sneak-click clears the console; a normal click adds the copied camera to it. */
	private static void linkConsole(ConsoleBlockEntity console, Level level, Player player, ItemStack stack) {
		if (player != null) {
			console.claim(player);
			if (!console.hasAccess(player)) {
				message(player, Component.translatable("message.blockwatch.access_denied", console.ownerName()));
				return;
			}
		}
		if (player != null && player.isSecondaryUseActive()) {
			if (console.getCameras().isEmpty()) {
				message(player, Component.translatable("message.blockwatch.console_empty"));
			} else {
				console.clearCameras();
				message(player, Component.translatable("message.blockwatch.console_cleared"));
			}
			return;
		}
		int added = 0;
		for (CameraBlockEntity camera : usableSelection(level, player, stack)) {
			if (console.hasCamera(camera.getBlockPos())) {
				continue;
			}
			int index = console.addCamera(camera.getBlockPos());
			if (index < 0) {
				message(player, Component.translatable("message.blockwatch.console_full", ConsoleBlockEntity.MAX_CAMERAS));
				return;
			}
			added++;
			if (added == 1) {
				message(player, Component.translatable("message.blockwatch.console_linked", camera.getDisplayName(), index + 1));
			}
		}
		if (added > 1) {
			message(player, Component.translatable("message.blockwatch.console_linked_many", added, console.getCameras().size()));
		} else if (added == 0 && !selection(stack).isEmpty()) {
			message(player, Component.translatable("message.blockwatch.console_already_all"));
		}
	}

	// ---- Camera selection ----

	public static final int MAX_SELECTED = 8;

	/** The selected cameras (also reads a linker from before multi-select, which held just one). */
	public static java.util.List<GlobalPos> selection(ItemStack stack) {
		java.util.List<GlobalPos> list = stack.get(ModComponents.LINKED_CAMERAS);
		if (list != null) {
			return list;
		}
		GlobalPos old = stack.get(ModComponents.LINKED_CAMERA);
		return old != null ? java.util.List.of(old) : java.util.List.of();
	}

	private static void setSelection(ItemStack stack, java.util.List<GlobalPos> list) {
		stack.remove(ModComponents.LINKED_CAMERA);
		stack.remove(ModComponents.LINKED_CAMERA_NAME);
		if (list.isEmpty()) {
			stack.remove(ModComponents.LINKED_CAMERAS);
		} else {
			stack.set(ModComponents.LINKED_CAMERAS, java.util.List.copyOf(list));
		}
	}

	/** Right-click a camera: select it, or deselect it if it's already selected. */
	private static void toggleSelected(ItemStack stack, Player player, GlobalPos camera, String name) {
		java.util.List<GlobalPos> list = new java.util.ArrayList<>(selection(stack));
		if (list.remove(camera)) {
			setSelection(stack, list);
			message(player, Component.translatable("message.blockwatch.deselected", name, list.size()));
		} else if (list.size() >= MAX_SELECTED) {
			message(player, Component.translatable("message.blockwatch.selection_full", MAX_SELECTED));
		} else {
			list.add(camera);
			setSelection(stack, list);
			message(player, Component.translatable("message.blockwatch.selected", name, list.size()));
		}
	}

	private static void clearSelection(ItemStack stack, Player player) {
		if (selection(stack).isEmpty()) {
			message(player, Component.translatable("message.blockwatch.selection_empty"));
		} else {
			setSelection(stack, java.util.List.of());
			message(player, Component.translatable("message.blockwatch.cleared"));
		}
	}

	/** The selected cameras that are here and loaded; says so if none are, or some had to be skipped. */
	private static java.util.List<CameraBlockEntity> usableSelection(Level level, Player player, ItemStack stack) {
		java.util.List<GlobalPos> list = selection(stack);
		java.util.List<CameraBlockEntity> cameras = new java.util.ArrayList<>();
		if (list.isEmpty()) {
			message(player, Component.translatable("message.blockwatch.no_link"));
			return cameras;
		}
		for (GlobalPos link : list) {
			if (link.dimension().equals(level.dimension()) && level.isLoaded(link.pos()) && level.getBlockEntity(link.pos()) instanceof CameraBlockEntity camera) {
				cameras.add(camera);
			}
		}
		if (cameras.isEmpty()) {
			message(player, Component.translatable("message.blockwatch.camera_missing"));
		} else if (cameras.size() < list.size()) {
			message(player, Component.translatable("message.blockwatch.some_skipped", list.size() - cameras.size()));
		}
		return cameras;
	}

	/** Links (or with sneak, unlinks) a shield's whole joined row to the copied lockdown panel. */
	public static void linkShield(Level level, com.blockwatch.shield.BlastShieldEntity shield, Player player, ItemStack stack) {
		GlobalPos link = stack.get(ModComponents.LINKED_PANEL);
		if (link == null) {
			message(player, Component.translatable("message.blockwatch.no_panel"));
			return;
		}
		if (!link.dimension().equals(level.dimension()) || !level.isLoaded(link.pos())
			|| !(level.getBlockEntity(link.pos()) instanceof com.blockwatch.block.entity.LockdownPanelBlockEntity panel)) {
			message(player, Component.translatable("message.blockwatch.panel_missing"));
			return;
		}
		java.util.List<com.blockwatch.shield.BlastShieldEntity> group = shield.connected();
		if (player != null && player.isSecondaryUseActive()) {
			message(player, Component.translatable(panel.unlink(group) ? "message.blockwatch.shield_unlinked" : "message.blockwatch.shield_not_linked", group.size()));
			return;
		}
		int added = panel.link(group);
		if (added < 0) {
			message(player, Component.translatable("message.blockwatch.panel_full", com.blockwatch.block.entity.LockdownPanelBlockEntity.MAX_SHIELDS));
		} else if (added == 0) {
			message(player, Component.translatable("message.blockwatch.shield_already", panel.shieldCount()));
		} else {
			message(player, Component.translatable("message.blockwatch.shield_linked", group.size(), panel.shieldCount()));
		}
	}

	private static Component quarterName(int slot) {
		return Component.translatable("screen.blockwatch.quarter." + slot);
	}

	private static void message(Player player, Component text) {
		if (player != null) {
			player.sendOverlayMessage(text);
		}
	}
}
