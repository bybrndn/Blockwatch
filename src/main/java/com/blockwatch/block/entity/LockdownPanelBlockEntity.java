package com.blockwatch.block.entity;

import com.blockwatch.shield.BlastShieldEntity;
import net.minecraft.core.Direction;
import com.blockwatch.block.LockdownPanelBlock;
import com.blockwatch.registry.ModBlockEntities;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

/** A lockdown panel: the blast shields linked to it, whether it's locked down, and when it was last pressed. */
public class LockdownPanelBlockEntity extends BlockEntity {
	public static final int MAX_SHIELDS = 64;
	/** Ticks between one shield (or joined row) starting and the next: they overlap. */
	public static final int STAGGER_TICKS = 6;
	/** The button's press takes this long before the first shield moves. */
	public static final int PRESS_TICKS = 8;

	/** A linked shield: the top of its opening, and which side its shutter is on. */
	public record Link(BlockPos top, Direction facing) {
	}

	private final List<Link> shields = new ArrayList<>();
	private boolean lockdown;
	private long pressedAt = Long.MIN_VALUE / 2;

	public LockdownPanelBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.LOCKDOWN_PANEL, pos, state);
	}

	public boolean isLockdown() {
		return this.lockdown;
	}

	public long pressedAt() {
		return this.pressedAt;
	}

	public int shieldCount() {
		return this.shields.size();
	}

	/** Server: links a whole joined row of shields. Returns how many were new, or -1 if the panel is full. */
	public int link(List<BlastShieldEntity> group) {
		int added = 0;
		for (BlastShieldEntity shield : group) {
			Link link = new Link(shield.top().immutable(), shield.facing());
			if (!this.shields.contains(link)) {
				if (this.shields.size() >= MAX_SHIELDS) {
					return added == 0 ? -1 : added;
				}
				this.shields.add(link);
				added++;
			}
		}
		this.sync();
		return added;
	}

	public boolean unlink(List<BlastShieldEntity> group) {
		boolean removed = false;
		for (BlastShieldEntity shield : group) {
			removed |= this.shields.remove(new Link(shield.top(), shield.facing()));
		}
		this.sync();
		return removed;
	}

	public void clear() {
		this.shields.clear();
		this.sync();
	}

	/** Server: the button. Flips lockdown and sends the shields on their way. */
	public void press(@Nullable Player player) {
		Level level = this.level;
		if (level == null) {
			return;
		}
		if (this.shields.isEmpty()) {
			if (player != null) {
				player.sendOverlayMessage(Component.translatable("message.blockwatch.panel_empty"));
			}
			return;
		}
		long now = level.getGameTime();
		if (now - this.pressedAt < PRESS_TICKS + 4) {
			// Still mid-press.
			return;
		}
		this.lockdown = !this.lockdown;
		this.pressedAt = now;
		level.setBlock(this.getBlockPos(), this.getBlockState().setValue(LockdownPanelBlock.ACTIVE, this.lockdown), 3);
		level.playSound(null, this.getBlockPos(), SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.8F, 0.6F);
		level.playSound(null, this.getBlockPos(), this.lockdown ? SoundEvents.NOTE_BLOCK_BIT.value() : SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.7F, this.lockdown ? 0.5F : 1.2F);
		this.trigger(now + PRESS_TICKS);
		this.sync();
	}

	/**
	 * Closing: rows over doors go first, then the rest by distance from the panel, each a little after the last so
	 * they overlap. Opening is the same list backwards, so the doors are last to open.
	 */
	private void trigger(long firstTick) {
		Level level = this.level;
		Set<BlastShieldEntity> seen = new HashSet<>();
		List<List<BlastShieldEntity>> groups = new ArrayList<>();
		for (Link link : this.shields) {
			if (!level.isLoaded(link.top())) {
				continue;
			}
			BlastShieldEntity shield = BlastShieldEntity.at(level, link.top(), link.facing(), null);
			if (shield == null || seen.contains(shield)) {
				continue;
			}
			List<BlastShieldEntity> group = shield.connected();
			seen.addAll(group);
			groups.add(group);
		}
		BlockPos panel = this.getBlockPos();
		Comparator<List<BlastShieldEntity>> order = Comparator.<List<BlastShieldEntity>, Boolean>comparing(group -> !hasDoor(group))
			.thenComparingDouble(group -> group.get(group.size() / 2).top().distSqr(panel));
		groups.sort(order);
		if (!this.lockdown) {
			java.util.Collections.reverse(groups);
		}
		for (int i = 0; i < groups.size(); i++) {
			BlastShieldEntity.moveGroup(groups.get(i), this.lockdown, firstTick + (long) i * STAGGER_TICKS);
		}
	}

	private static boolean hasDoor(List<BlastShieldEntity> group) {
		for (BlastShieldEntity shield : group) {
			if (shield.coversDoor()) {
				return true;
			}
		}
		return false;
	}

	/** Broken while locked down: everything it closed opens again, so nothing is left shut for good. */
	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		super.preRemoveSideEffects(pos, state);
		if (this.lockdown && this.level != null && !this.level.isClientSide()) {
			this.lockdown = false;
			this.trigger(this.level.getGameTime());
		}
	}

	private void sync() {
		this.setChanged();
		if (this.level != null) {
			this.level.sendBlockUpdated(this.getBlockPos(), this.getBlockState(), this.getBlockState(), 3);
		}
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		this.lockdown = input.getBooleanOr("lockdown", false);
		this.pressedAt = input.getLongOr("pressed_at", Long.MIN_VALUE / 2);
		this.shields.clear();
		int count = input.getIntOr("count", 0);
		for (int i = 0; i < count && i < MAX_SHIELDS; i++) {
			int facing = input.getIntOr("facing" + i, Direction.NORTH.get3DDataValue());
			input.read("shield" + i, BlockPos.CODEC).ifPresent(pos -> this.shields.add(new Link(pos, Direction.from3DDataValue(facing))));
		}
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putBoolean("lockdown", this.lockdown);
		output.putLong("pressed_at", this.pressedAt);
		output.putInt("count", this.shields.size());
		for (int i = 0; i < this.shields.size(); i++) {
			output.store("shield" + i, BlockPos.CODEC, this.shields.get(i).top());
			output.putInt("facing" + i, this.shields.get(i).facing().get3DDataValue());
		}
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		return this.saveCustomOnly(registries);
	}
}
