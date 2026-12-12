package com.blockwatch.block.entity;

import com.blockwatch.registry.ModBlockEntities;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * What an Elytra Launcher holds: a few elytras and a stock of firework rockets. A rescue uses one elytra and
 * {@link #ROCKETS_PER_RESCUE} rocket (to get it into the air).
 */
public class ElytraLauncherBlockEntity extends BlockEntity {
	public static final int MAX_ELYTRAS = 4;
	public static final int MAX_ROCKETS = 64;
	public static final int ROCKETS_PER_RESCUE = 1;

	/** Why a launcher can't deploy right now (READY if it can). */
	public enum Status {
		READY, NO_ELYTRA, NO_ROCKETS, BLOCKED
	}

	private final List<ItemStack> elytras = new ArrayList<>();
	private int rockets;

	public ElytraLauncherBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.ELYTRA_LAUNCHER, pos, state);
	}

	public int elytraCount() {
		return this.elytras.size();
	}

	public int rockets() {
		return this.rockets;
	}

	/** Puts one elytra in. False if it's full or the elytra is broken. */
	public boolean addElytra(ItemStack stack) {
		if (this.elytras.size() >= MAX_ELYTRAS || stack.isEmpty() || !LivingEntity.canGlideUsing(stack, EquipmentSlot.CHEST)) {
			return false;
		}
		this.elytras.add(stack.copyWithCount(1));
		this.setChanged();
		return true;
	}

	/** Puts a returning elytra back in, even a worn-out one (it flew home; don't lose it). */
	public boolean returnElytra(ItemStack stack) {
		if (this.elytras.size() >= MAX_ELYTRAS || stack.isEmpty()) {
			return false;
		}
		this.elytras.add(stack.copyWithCount(1));
		this.setChanged();
		return true;
	}

	/** How many rockets fit. Returns how many went in. */
	public int addRockets(int count) {
		int added = Math.max(0, Math.min(count, MAX_ROCKETS - this.rockets));
		if (added > 0) {
			this.rockets += added;
			this.setChanged();
		}
		return added;
	}

	/** Takes out the elytra that was put in last (for a sneak-click). */
	public ItemStack takeLastElytra() {
		if (this.elytras.isEmpty()) {
			return ItemStack.EMPTY;
		}
		this.setChanged();
		return this.elytras.remove(this.elytras.size() - 1);
	}

	/** The elytra with the most life left. */
	private int bestIndex() {
		int best = -1;
		int bestLeft = -1;
		for (int i = 0; i < this.elytras.size(); i++) {
			ItemStack stack = this.elytras.get(i);
			int left = stack.getMaxDamage() - stack.getDamageValue();
			if (left > bestLeft) {
				bestLeft = left;
				best = i;
			}
		}
		return best;
	}

	/** Open sky above the launcher: nothing solid over it, so the elytra can shoot straight up. */
	public boolean skyClear() {
		if (this.level == null) {
			return false;
		}
		BlockPos pos = this.getBlockPos();
		return this.level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ()) <= pos.getY() + 1;
	}

	public Status status() {
		if (this.bestIndex() < 0) {
			return Status.NO_ELYTRA;
		}
		if (this.rockets < ROCKETS_PER_RESCUE) {
			return Status.NO_ROCKETS;
		}
		return this.skyClear() ? Status.READY : Status.BLOCKED;
	}

	/** Takes the elytra and rockets for a rescue. Only call when status() is READY. */
	public ItemStack consumeForRescue() {
		int index = this.bestIndex();
		if (index < 0) {
			return ItemStack.EMPTY;
		}
		this.rockets -= ROCKETS_PER_RESCUE;
		this.setChanged();
		return this.elytras.remove(index);
	}

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		super.preRemoveSideEffects(pos, state);
		if (this.level == null) {
			return;
		}
		for (ItemStack stack : this.elytras) {
			Block.popResource(this.level, pos, stack);
		}
		this.elytras.clear();
		int left = this.rockets;
		while (left > 0) {
			int n = Math.min(64, left);
			Block.popResource(this.level, pos, new ItemStack(Items.FIREWORK_ROCKET, n));
			left -= n;
		}
		this.rockets = 0;
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		this.elytras.clear();
		input.read("elytras", ItemStack.CODEC.listOf()).ifPresent(list -> {
			for (ItemStack stack : list) {
				if (this.elytras.size() < MAX_ELYTRAS) {
					this.elytras.add(stack);
				}
			}
		});
		this.rockets = Math.max(0, Math.min(MAX_ROCKETS, input.getIntOr("rockets", 0)));
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.store("elytras", ItemStack.CODEC.listOf(), new ArrayList<>(this.elytras));
		output.putInt("rockets", this.rockets);
	}
}
