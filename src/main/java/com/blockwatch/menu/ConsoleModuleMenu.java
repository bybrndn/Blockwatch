package com.blockwatch.menu;

import com.blockwatch.block.entity.ConsoleBlockEntity;
import com.blockwatch.block.entity.ConsoleModule;
import com.blockwatch.registry.ModMenus;
import net.fabricmc.fabric.api.menu.v1.ExtendedMenuProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * The console's module menu: its two module slots above the player's inventory. Modules go in and come out like any
 * other slot; the console (and its cameras) pick the change up at once.
 */
public class ConsoleModuleMenu extends AbstractContainerMenu {
	public static final int SLOT_SIZE = 18;
	/** Where things sit in the menu, in pixels from its top-left (the screen draws to the same numbers). */
	public static final int WIDTH = 196;
	public static final int HEIGHT = 196;
	public static final int MODULE_X = 20;
	public static final int MODULE_Y = 34;
	public static final int MODULE_GAP = 30;
	public static final int INVENTORY_X = 18;
	public static final int INVENTORY_Y = 112;

	private final BlockPos console;
	private final Container modules;

	/** Client side: built from the console position the server sent. */
	public ConsoleModuleMenu(int id, Inventory inventory, BlockPos console) {
		this(id, inventory, console, new SimpleContainer(ConsoleModule.MAX_PER_CONSOLE));
	}

	private ConsoleModuleMenu(int id, Inventory inventory, BlockPos console, Container modules) {
		super(ModMenus.CONSOLE_MODULES, id);
		this.console = console;
		this.modules = modules;
		for (int i = 0; i < ConsoleModule.MAX_PER_CONSOLE; i++) {
			final int slot = i;
			this.addSlot(new Slot(modules, i, MODULE_X + 1, MODULE_Y + 1 + i * MODULE_GAP) {
				@Override
				public boolean mayPlace(ItemStack stack) {
					ConsoleModule module = ConsoleModule.byItem(stack.getItem());
					if (module == null) {
						return false;
					}
					// Not the same module twice.
					ItemStack other = modules.getItem(1 - slot);
					return other.isEmpty() || ConsoleModule.byItem(other.getItem()) != module;
				}

				@Override
				public int getMaxStackSize() {
					return 1;
				}
			});
		}
		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 9; col++) {
				this.addSlot(new Slot(inventory, 9 + row * 9 + col, INVENTORY_X + 1 + col * SLOT_SIZE, INVENTORY_Y + 1 + row * SLOT_SIZE));
			}
		}
		for (int col = 0; col < 9; col++) {
			this.addSlot(new Slot(inventory, col, INVENTORY_X + 1 + col * SLOT_SIZE, INVENTORY_Y + 1 + 3 * SLOT_SIZE + 4));
		}
	}

	public BlockPos console() {
		return this.console;
	}

	/** Server: opens the menu for a console. */
	public static void open(ServerPlayer player, ConsoleBlockEntity console) {
		BlockPos pos = console.getBlockPos().immutable();
		player.openMenu(new ExtendedMenuProvider<BlockPos>() {
			@Override
			public BlockPos getScreenOpeningData(ServerPlayer opener) {
				return pos;
			}

			@Override
			public Component getDisplayName() {
				return Component.translatable("screen.blockwatch.modules.title");
			}

			@Override
			public AbstractContainerMenu createMenu(int id, Inventory inventory, Player opener) {
				return new ConsoleModuleMenu(id, inventory, pos, new ConsoleSlots(console, opener));
			}
		});
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		Slot slot = this.slots.get(index);
		if (!slot.hasItem()) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = slot.getItem();
		ItemStack copy = stack.copy();
		int moduleSlots = ConsoleModule.MAX_PER_CONSOLE;
		if (index < moduleSlots) {
			if (!this.moveItemStackTo(stack, moduleSlots, this.slots.size(), true)) {
				return ItemStack.EMPTY;
			}
		} else if (ConsoleModule.byItem(stack.getItem()) != null) {
			boolean moved = false;
			for (int i = 0; i < moduleSlots && !moved; i++) {
				Slot target = this.slots.get(i);
				if (!target.hasItem() && target.mayPlace(stack)) {
					target.setByPlayer(stack.split(1));
					moved = true;
				}
			}
			if (!moved) {
				return ItemStack.EMPTY;
			}
		} else {
			return ItemStack.EMPTY;
		}
		if (stack.isEmpty()) {
			slot.setByPlayer(ItemStack.EMPTY);
		} else {
			slot.setChanged();
		}
		return copy;
	}

	@Override
	public boolean stillValid(Player player) {
		return this.modules.stillValid(player);
	}

	/** The console's two slots, as a container. */
	private static final class ConsoleSlots implements Container {
		private final ConsoleBlockEntity console;
		private final Player player;

		ConsoleSlots(ConsoleBlockEntity console, Player player) {
			this.console = console;
			this.player = player;
		}

		@Override
		public int getContainerSize() {
			return ConsoleModule.MAX_PER_CONSOLE;
		}

		@Override
		public boolean isEmpty() {
			return this.console.getModules().isEmpty();
		}

		@Override
		public ItemStack getItem(int slot) {
			@Nullable ConsoleModule module = this.console.getSlot(slot);
			return module == null ? ItemStack.EMPTY : new ItemStack(module.item());
		}

		@Override
		public ItemStack removeItem(int slot, int amount) {
			ItemStack stack = this.getItem(slot);
			if (!stack.isEmpty() && amount > 0) {
				this.console.setSlot(slot, null, this.player);
			}
			return stack;
		}

		@Override
		public ItemStack removeItemNoUpdate(int slot) {
			return this.removeItem(slot, 1);
		}

		@Override
		public void setItem(int slot, ItemStack stack) {
			this.console.setSlot(slot, stack.isEmpty() ? null : ConsoleModule.byItem(stack.getItem()), this.player);
		}

		@Override
		public int getMaxStackSize() {
			return 1;
		}

		@Override
		public void setChanged() {
		}

		@Override
		public boolean stillValid(Player player) {
			return !this.console.isRemoved() && player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(this.console.getBlockPos())) <= 64.0;
		}

		@Override
		public void clearContent() {
		}
	}
}
