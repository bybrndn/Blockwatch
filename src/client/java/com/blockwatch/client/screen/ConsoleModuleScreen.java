package com.blockwatch.client.screen;

import com.blockwatch.ClientHooks;
import com.blockwatch.block.entity.ConsoleModule;
import com.blockwatch.client.anim.Anim;
import com.blockwatch.client.anim.MenuAnimator;
import com.blockwatch.client.ui.Theme;
import com.blockwatch.menu.ConsoleModuleMenu;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * The console's module menu, in the console's look: two module slots, each with the module's name and what it does
 * beside it, above your inventory. Drag modules in and out like any slot. Panels draw in one after another.
 */
public class ConsoleModuleScreen extends AbstractContainerScreen<ConsoleModuleMenu> {
	/** Set when the console's MODULES button opened this, so closing it goes back to the console. */
	static @Nullable BlockPos returnTo;

	private final MenuAnimator animator = new MenuAnimator();
	private final @Nullable BlockPos backTo;
	/** When each module slot last changed, for its flash. */
	private final long[] changedAt = new long[ConsoleModule.MAX_PER_CONSOLE];
	private final @Nullable ConsoleModule[] last = new ConsoleModule[ConsoleModule.MAX_PER_CONSOLE];

	public ConsoleModuleScreen(ConsoleModuleMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title, ConsoleModuleMenu.WIDTH, ConsoleModuleMenu.HEIGHT);
		this.backTo = menu.console().equals(returnTo) ? returnTo : null;
		returnTo = null;
	}

	@Override
	protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		// Drawn in extractBackground instead, in the console's style.
	}

	private float in(long delay, long duration) {
		return this.animator.progress(delay, duration);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		super.extractBackground(graphics, mouseX, mouseY, a);
		int x0 = this.leftPos;
		int y0 = this.topPos;
		int x1 = x0 + this.imageWidth;
		int y1 = y0 + this.imageHeight;
		int accent = Theme.accent();
		float panel = Anim.easeOut(this.in(0L, 250L));
		// The panel, its edge, and an accent line that draws across the top.
		graphics.fill(x0, y0, x1, y1, Anim.alpha(0xF00A1116, panel));
		graphics.fill(x0, y0, x1, y0 + 1, Anim.alpha(Theme.PANEL_EDGE, panel));
		graphics.fill(x0, y1 - 1, x1, y1, Anim.alpha(Theme.PANEL_EDGE, panel));
		graphics.fill(x0, y0, x0 + 1, y1, Anim.alpha(Theme.PANEL_EDGE, panel));
		graphics.fill(x1 - 1, y0, x1, y1, Anim.alpha(Theme.PANEL_EDGE, panel));
		int line = Math.round((x1 - x0) * Anim.easeOut(this.in(120L, 400L)));
		graphics.fill(x0, y0, x0 + line, y0 + 1, accent);

		String title = Component.translatable("screen.blockwatch.modules.title").getString();
		graphics.text(this.font, this.animator.typed(title, 150L, 300L), x0 + 12, y0 + 12, Theme.TEXT, false);
		int used = 0;
		for (int i = 0; i < ConsoleModule.MAX_PER_CONSOLE; i++) {
			if (this.menu.getSlot(i).hasItem()) {
				used++;
			}
		}
		String count = Component.translatable("screen.blockwatch.modules.count", used, ConsoleModule.MAX_PER_CONSOLE).getString();
		float countIn = this.in(250L, 250L);
		graphics.text(this.font, count, x1 - 12 - this.font.width(count), y0 + 12, Anim.alpha(Theme.TEXT_DIM, countIn), false);
		graphics.fill(x0 + 12, y0 + 23, x0 + 12 + Math.round(16 * Anim.easeOut(this.in(250L, 250L))), y0 + 24, accent);

		for (int i = 0; i < ConsoleModule.MAX_PER_CONSOLE; i++) {
			this.drawModuleRow(graphics, i, mouseX, mouseY);
		}

		// Inventory.
		float inv = this.in(420L, 300L);
		int iy = y0 + ConsoleModuleMenu.INVENTORY_Y;
		graphics.text(this.font, Component.translatable("screen.blockwatch.modules.inventory").getString(), x0 + ConsoleModuleMenu.INVENTORY_X, iy - 11,
			Anim.alpha(Theme.TEXT_DIM, inv), false);
		for (Slot slot : this.menu.slots) {
			if (slot.container instanceof Inventory) {
				this.drawSlotFrame(graphics, x0 + slot.x - 1, y0 + slot.y - 1, false, inv);
			}
		}
	}

	private void drawModuleRow(GuiGraphicsExtractor graphics, int index, int mouseX, int mouseY) {
		Slot slot = this.menu.getSlot(index);
		ItemStack stack = slot.getItem();
		ConsoleModule module = stack.isEmpty() ? null : ConsoleModule.byItem(stack.getItem());
		if (module != this.last[index]) {
			this.last[index] = module;
			this.changedAt[index] = Util.getMillis();
		}
		float row = Anim.easeOut(this.in(220L + index * 90L, 320L));
		if (!Anim.visible(row)) {
			return;
		}
		int sx = this.leftPos + slot.x - 1;
		int sy = this.topPos + slot.y - 1;
		boolean hovered = this.isHovering(slot.x, slot.y, 16, 16, mouseX, mouseY);
		int accent = Theme.accent();
		// The slot: a bigger, brighter frame than the inventory's, lit in the accent when it holds a module.
		graphics.fill(sx - 2, sy - 2, sx + 20, sy + 20, Anim.alpha(module != null ? Theme.deep() : 0xFF0D151B, row));
		int edge = module != null ? accent : hovered ? Theme.soft() : Theme.IDLE_EDGE;
		graphics.fill(sx - 2, sy - 2, sx + 20, sy - 1, Anim.alpha(edge, row));
		graphics.fill(sx - 2, sy + 19, sx + 20, sy + 20, Anim.alpha(edge, row));
		graphics.fill(sx - 2, sy - 2, sx - 1, sy + 20, Anim.alpha(edge, row));
		graphics.fill(sx + 19, sy - 2, sx + 20, sy + 20, Anim.alpha(edge, row));
		float flash = Anim.enabled() ? 1.0F - Anim.phase(Util.getMillis() - this.changedAt[index], 0.0F, 350.0F) : 0.0F;
		if (flash > 0.0F && this.animator.elapsed() > 400L) {
			graphics.fill(sx - 2, sy - 2, sx + 20, sy + 20, Anim.alpha(0x60FFFFFF, flash));
		}
		// Name and description, sliding in from the right.
		int tx = sx + 28 + Math.round((1.0F - row) * 10.0F);
		int width = this.leftPos + this.imageWidth - 12 - tx;
		if (module == null) {
			graphics.text(this.font, Component.translatable("screen.blockwatch.modules.empty").getString(), tx, sy + 1, Anim.alpha(Theme.TEXT_DIM, row), false);
			graphics.text(this.font, Component.translatable("screen.blockwatch.modules.empty_hint").getString(), tx, sy + 11, Anim.alpha(0xFF52616C, row), false);
			return;
		}
		String id = module.id();
		graphics.text(this.font, Component.translatable("item.blockwatch." + id + "_module").getString().toUpperCase(Locale.ROOT), tx, sy + 1, Anim.alpha(accent, row), false);
		List<FormattedCharSequence> lines = this.font.split(Component.translatable("screen.blockwatch.modules.desc." + id), width);
		for (int l = 0; l < lines.size() && l < 2; l++) {
			graphics.text(this.font, lines.get(l), tx, sy + 11 + l * 9, Anim.alpha(0xFF9AAAB6, row), false);
		}
	}

	private void drawSlotFrame(GuiGraphicsExtractor graphics, int x, int y, boolean lit, float alpha) {
		graphics.fill(x, y, x + 18, y + 18, Anim.alpha(0xFF0D151B, alpha));
		graphics.fill(x, y, x + 18, y + 1, Anim.alpha(0xFF050A0E, alpha));
		graphics.fill(x, y, x + 1, y + 18, Anim.alpha(0xFF050A0E, alpha));
		graphics.fill(x, y + 17, x + 18, y + 18, Anim.alpha(lit ? Theme.accent() : 0xFF22313B, alpha));
		graphics.fill(x + 17, y, x + 18, y + 18, Anim.alpha(0xFF22313B, alpha));
	}

	@Override
	public void onClose() {
		super.onClose();
		if (this.backTo != null) {
			ClientHooks.openConsole(this.backTo);
		}
	}
}
