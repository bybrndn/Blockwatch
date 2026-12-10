package com.blockwatch.block.entity;

import com.blockwatch.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

/**
 * A desk monitor or the main block of a wall TV. Remembers which cameras it shows.
 *
 * Every screen has four slots, numbered like reading order: 0 top left, 1 top right, 2 bottom left,
 * 3 bottom right. Monitors and the small TV only use slot 0. The large TV shows one camera full screen
 * while at most one slot is linked, and splits into four quarters once two or more are.
 */
public class ScreenBlockEntity extends BlockEntity {
	public static final int SLOTS = 4;

	private final @Nullable BlockPos[] cameras = new BlockPos[SLOTS];
	/** Most cameras one screen can take turns showing (slot 0 plus the rest of the rotation). */
	public static final int MAX_CYCLE = 8;
	public static final int[] CYCLE_SECONDS = {3, 5, 10, 20, 30};
	/** Single-picture screens: more cameras that take turns with slot 0. */
	private final java.util.List<BlockPos> cycle = new java.util.ArrayList<>();
	private int cycleSeconds = 5;

	public ScreenBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.SCREEN, pos, state);
	}

	public @Nullable BlockPos getCamera(int slot) {
		return slot >= 0 && slot < SLOTS ? this.cameras[slot] : null;
	}

	public void setCamera(int slot, @Nullable BlockPos camera) {
		if (slot < 0 || slot >= SLOTS) {
			return;
		}
		this.cameras[slot] = camera == null ? null : camera.immutable();
		this.changed();
	}

	public void clearCameras() {
		for (int slot = 0; slot < SLOTS; slot++) {
			this.cameras[slot] = null;
		}
		this.cycle.clear();
		this.changed();
	}

	/** Every camera this single-picture screen takes turns showing, in order. */
	public java.util.List<BlockPos> rotation() {
		java.util.List<BlockPos> all = new java.util.ArrayList<>();
		if (this.cameras[0] != null) {
			all.add(this.cameras[0]);
		}
		all.addAll(this.cycle);
		return all;
	}

	public boolean isCycling() {
		return this.cameras[0] != null && !this.cycle.isEmpty();
	}

	public int cycleSeconds() {
		return this.cycleSeconds;
	}

	/** Adds a camera to the rotation. Returns the new number of cameras, 0 if it's already in it, -1 if full. */
	public int addToRotation(BlockPos camera) {
		java.util.List<BlockPos> all = this.rotation();
		if (all.contains(camera)) {
			return 0;
		}
		if (all.size() >= MAX_CYCLE) {
			return -1;
		}
		if (this.cameras[0] == null) {
			this.cameras[0] = camera.immutable();
		} else {
			this.cycle.add(camera.immutable());
		}
		this.changed();
		return all.size() + 1;
	}

	/** Steps the time each camera stays on screen to the next choice. Returns the new number of seconds. */
	public int nextCycleSeconds() {
		int index = 0;
		for (int i = 0; i < CYCLE_SECONDS.length; i++) {
			if (CYCLE_SECONDS[i] == this.cycleSeconds) {
				index = i;
			}
		}
		this.cycleSeconds = CYCLE_SECONDS[(index + 1) % CYCLE_SECONDS.length];
		this.changed();
		return this.cycleSeconds;
	}

	/**
	 * The camera a single-picture screen shows right now. With a rotation, it's worked out from world time,
	 * so the server and every player agree without any syncing.
	 */
	public @Nullable BlockPos currentCamera() {
		if (!this.isCycling() || this.level == null) {
			return this.firstCamera();
		}
		java.util.List<BlockPos> all = this.rotation();
		long turn = this.level.getGameTime() / (this.cycleSeconds * 20L);
		return all.get((int) Math.floorMod(turn, (long) all.size()));
	}

	public int linkedCount() {
		int count = 0;
		for (BlockPos camera : this.cameras) {
			if (camera != null) {
				count++;
			}
		}
		return count;
	}

	/** The first linked camera in slot order, which is what a single-picture screen shows. */
	public @Nullable BlockPos firstCamera() {
		for (BlockPos camera : this.cameras) {
			if (camera != null) {
				return camera;
			}
		}
		return null;
	}

	/**
	 * The camera a player means when they click this slot: while the screen shows a single picture,
	 * that picture's camera wherever they click; otherwise the camera in the clicked quarter.
	 */
	public @Nullable BlockPos cameraForView(int slot) {
		return this.linkedCount() <= 1 ? this.currentCamera() : this.getCamera(slot);
	}

	private void changed() {
		this.setChanged();
		if (this.level != null) {
			this.level.sendBlockUpdated(this.getBlockPos(), this.getBlockState(), this.getBlockState(), 3);
		}
		this.updateLight();
	}

	/** Server side: lit while the screen has a camera to show. */
	public void updateLight() {
		if (this.level == null || this.level.isClientSide()) {
			return;
		}
		BlockState state = this.getBlockState();
		boolean lit = this.linkedCount() > 0;
		if (state.hasProperty(com.blockwatch.block.ScreenLight.LIT) && state.getValue(com.blockwatch.block.ScreenLight.LIT) != lit) {
			this.level.setBlock(this.getBlockPos(), state.setValue(com.blockwatch.block.ScreenLight.LIT, lit), 3);
		}
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		for (int slot = 0; slot < SLOTS; slot++) {
			this.cameras[slot] = input.read("camera" + slot, BlockPos.CODEC).orElse(null);
		}
		if (this.linkedCount() == 0) {
			// Worlds saved by 0.1 and 0.2 stored a single "camera".
			this.cameras[0] = input.read("camera", BlockPos.CODEC).orElse(null);
		}
		this.cycle.clear();
		for (int i = 0; i < MAX_CYCLE - 1; i++) {
			input.read("cycle" + i, BlockPos.CODEC).ifPresent(this.cycle::add);
		}
		this.cycleSeconds = input.getIntOr("cycle_seconds", 5);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		for (int slot = 0; slot < SLOTS; slot++) {
			output.storeNullable("camera" + slot, BlockPos.CODEC, this.cameras[slot]);
		}
		for (int i = 0; i < this.cycle.size(); i++) {
			output.store("cycle" + i, BlockPos.CODEC, this.cycle.get(i));
		}
		output.putInt("cycle_seconds", this.cycleSeconds);
	}

	@Override
	public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		return this.saveCustomOnly(registries);
	}
}
