package com.blockwatch.block.entity;

import com.blockwatch.network.JammerPayloads;
import com.blockwatch.registry.ModBlockEntities;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

/**
 * The Signal Jammer's state: when it can jam again, and when someone last used it (the lid shuts when nobody has for
 * a while). Scanning and jamming run here, on the server.
 */
public class SignalJammerBlockEntity extends BlockEntity {
	/** How far it reaches, in blocks. */
	public static final int RANGE = 32;
	/** How long a jam lasts, and how long before it can jam again, in ticks. */
	public static final int JAM_TICKS = 600;
	public static final int COOLDOWN_TICKS = 1200;
	/** Scan statuses. */
	public static final int OPEN = 0;
	public static final int ENCRYPTED = 1;
	public static final int FRIENDLY = 2;
	public static final int JAMMED = 3;

	private long cooldownUntil;
	private long lastUsed;

	public SignalJammerBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.SIGNAL_JAMMER, pos, state);
	}

	public long cooldownUntil() {
		return this.cooldownUntil;
	}

	public void used() {
		if (this.level != null) {
			this.lastUsed = this.level.getGameTime();
		}
	}

	public static void serverTick(Level level, BlockPos pos, BlockState state, SignalJammerBlockEntity jammer) {
		// While it's cooling down after a jam, its screen flickers a few sparks.
		if (level instanceof ServerLevel server && level.getGameTime() < jammer.cooldownUntil && level.getGameTime() % 30L == 0L
			&& state.getValue(com.blockwatch.block.SignalJammerBlock.OPEN)) {
			server.sendParticles(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 2, 0.2, 0.15, 0.2, 0.02);
		}
	}

	/** Every loaded camera within range, nearest first, with what this player can do to it. */
	public List<JammerPayloads.Entry> scan(ServerPlayer player) {
		ServerLevel level = (ServerLevel) this.level;
		BlockPos here = this.getBlockPos();
		List<CameraBlockEntity> cameras = new ArrayList<>();
		Set<BlockPos> friendly = new HashSet<>();
		int reach = RANGE + 16;
		for (int cx = (here.getX() - reach) >> 4; cx <= (here.getX() + reach) >> 4; cx++) {
			for (int cz = (here.getZ() - reach) >> 4; cz <= (here.getZ() + reach) >> 4; cz++) {
				LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
				if (chunk == null) {
					continue;
				}
				for (BlockEntity entity : chunk.getBlockEntities().values()) {
					if (entity instanceof CameraBlockEntity camera && camera.getBlockPos().distSqr(here) <= (double) RANGE * RANGE) {
						cameras.add(camera);
					} else if (entity instanceof ConsoleBlockEntity console && (console.isOwner(player) || console.hasCard(player))) {
						// Your own (or one you have a card for): its cameras are yours too.
						friendly.addAll(console.getCameras());
					}
				}
			}
		}
		cameras.sort(java.util.Comparator.comparingDouble(camera -> camera.getBlockPos().distSqr(here)));
		List<JammerPayloads.Entry> entries = new ArrayList<>();
		for (CameraBlockEntity camera : cameras) {
			int status = camera.isJammed() ? JAMMED
				: friendly.contains(camera.getBlockPos()) ? FRIENDLY
				: camera.hasModule(ConsoleModule.ENCRYPTION) ? ENCRYPTED
				: OPEN;
			String name = camera.hasCustomName() ? camera.getDisplayName() : "";
			int distance = (int) Math.round(Math.sqrt(camera.getBlockPos().distSqr(here)));
			entries.add(new JammerPayloads.Entry(camera.getBlockPos(), name, distance, status));
			if (entries.size() >= 64) {
				break;
			}
		}
		return entries;
	}

	/** Jams these cameras (or every open one if empty). Returns how many were jammed; -2 if still cooling down. */
	public int jam(ServerPlayer player, List<BlockPos> wanted) {
		ServerLevel level = (ServerLevel) this.level;
		long now = level.getGameTime();
		if (now < this.cooldownUntil) {
			return -2;
		}
		int count = 0;
		for (JammerPayloads.Entry entry : this.scan(player)) {
			if (entry.status() != OPEN || (!wanted.isEmpty() && !wanted.contains(entry.pos()))) {
				continue;
			}
			if (level.getBlockEntity(entry.pos()) instanceof CameraBlockEntity camera) {
				camera.jam(JAM_TICKS);
				count++;
			}
		}
		// Encrypted cameras that were picked: whoever gets the console's alerts hears about it.
		for (JammerPayloads.Entry entry : this.scan(player)) {
			if (entry.status() == ENCRYPTED && (wanted.isEmpty() || wanted.contains(entry.pos()))
				&& level.getBlockEntity(entry.pos()) instanceof CameraBlockEntity camera) {
				camera.intrusionBlocked();
			}
		}
		if (count > 0) {
			this.cooldownUntil = now + COOLDOWN_TICKS;
			this.setChanged();
			level.sendBlockUpdated(this.getBlockPos(), this.getBlockState(), this.getBlockState(), 3);
			level.playSound(null, this.getBlockPos(), SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.8F, 1.8F);
		}
		return count;
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		this.cooldownUntil = input.getLongOr("cooldown_until", 0L);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putLong("cooldown_until", this.cooldownUntil);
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
