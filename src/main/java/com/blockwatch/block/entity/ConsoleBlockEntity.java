package com.blockwatch.block.entity;

import com.blockwatch.registry.ModBlockEntities;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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

/** A Camera Console: remembers up to 8 cameras, in the order they were linked. */
public class ConsoleBlockEntity extends BlockEntity {
	public static final int MAX_CAMERAS = 8;
	private final List<BlockPos> cameras = new ArrayList<>();
	/** Mutes saved by consoles before 0.10.2; handed to the cameras themselves once loaded (see spreadModules). */
	private final java.util.Set<BlockPos> muted = new java.util.HashSet<>();

	/** Muting lives on the camera, so every screen showing it goes quiet, not just this console. */
	public boolean isMuted(BlockPos camera) {
		return this.level != null && this.level.getBlockEntity(camera) instanceof CameraBlockEntity entity && entity.alertsMuted();
	}

	/** Server side: mutes or unmutes one camera's warnings (on every screen). */
	public void setMuted(BlockPos camera, boolean mute) {
		if (this.level != null && this.level.isLoaded(camera) && this.level.getBlockEntity(camera) instanceof CameraBlockEntity entity) {
			entity.setAlertsMuted(mute);
		}
	}

	/** The two module slots (null = empty). Slots keep their place, so the module menu shows them where you put them. */
	private final @Nullable ConsoleModule[] slots = new ConsoleModule[ConsoleModule.MAX_PER_CONSOLE];
	/** The installed modules, in slot order, without the empty ones. Rebuilt whenever a slot changes. */
	private final List<ConsoleModule> modules = new ArrayList<>();
	/** Per-camera modules switched on for each camera (see ConsoleModule.perCamera). Missing means all off. */
	private final java.util.Map<BlockPos, java.util.EnumSet<ConsoleModule>> cameraModules = new java.util.HashMap<>();
	/** Who put the Alert module in: they get its motion pings. */
	private java.util.@Nullable UUID alertOwner;

	// ---- Ownership and Access Cards ----

	/** Who owns the console (whoever placed it, or claimed it first if it was placed before ownership existed). */
	private java.util.@Nullable UUID owner;
	private String ownerName = "";
	/** Cards carry this number; bumping it (revoking) makes every card handed out so far stop working. */
	private int keyVersion;
	/** Cards keyed at the current key version (a keyed stack counts each card). Back to 0 when cards are revoked. */
	private int cardsKeyed;

	public int cardsKeyed() {
		return this.cardsKeyed;
	}

	/** Server: this many more cards were keyed to the console. */
	public void addKeyedCards(int count) {
		this.cardsKeyed += Math.max(0, count);
		this.syncOwnership();
	}

	public java.util.@Nullable UUID owner() {
		return this.owner;
	}

	public String ownerName() {
		return this.ownerName;
	}

	public int keyVersion() {
		return this.keyVersion;
	}

	public boolean isOwner(net.minecraft.world.entity.player.Player player) {
		return this.owner != null && this.owner.equals(player.getUUID());
	}

	/** Server: becomes this player's console if it has no owner yet. */
	public void claim(net.minecraft.world.entity.player.Player player) {
		if (this.owner == null) {
			this.owner = player.getUUID();
			this.ownerName = player.getName().getString();
			this.syncOwnership();
		}
	}

	/** Server: every card keyed so far stops working. */
	public void revokeCards() {
		this.keyVersion++;
		this.cardsKeyed = 0;
		this.syncOwnership();
	}

	private void syncOwnership() {
		this.setChanged();
		if (this.level != null) {
			this.level.sendBlockUpdated(this.getBlockPos(), this.getBlockState(), this.getBlockState(), 3);
		}
	}

	/** Can this player use the console: its owner, unowned, or carrying one of its current cards. Client and server. */
	public boolean hasAccess(net.minecraft.world.entity.player.Player player) {
		return this.owner == null || this.isOwner(player) || this.hasCard(player);
	}

	/** Carrying a card for this console at its current key version (anywhere in the inventory). */
	public boolean hasCard(net.minecraft.world.entity.player.Player player) {
		if (this.level == null) {
			return false;
		}
		net.minecraft.core.GlobalPos here = net.minecraft.core.GlobalPos.of(this.level.dimension(), this.getBlockPos());
		net.minecraft.world.entity.player.Inventory inventory = player.getInventory();
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			com.blockwatch.item.AccessKey key = inventory.getItem(i).get(com.blockwatch.registry.ModComponents.ACCESS_KEY);
			if (key != null && key.console().equals(here) && key.version() == this.keyVersion) {
				return true;
			}
		}
		return false;
	}

	public boolean hasModule(ConsoleModule module) {
		return this.modules.contains(module);
	}

	/** Does this module cover this camera: installed, the camera is linked, and (for per-camera modules) switched on. */
	public boolean moduleOn(BlockPos camera, ConsoleModule module) {
		if (!this.modules.contains(module) || !this.cameras.contains(camera)) {
			return false;
		}
		if (!module.perCamera()) {
			return true;
		}
		java.util.EnumSet<ConsoleModule> on = this.cameraModules.get(camera);
		return on != null && on.contains(module);
	}

	/** Server side: switches a per-camera module on or off for one camera. False if that isn't possible. */
	public boolean setCameraModule(BlockPos camera, ConsoleModule module, boolean on) {
		if (!module.perCamera() || !this.modules.contains(module) || !this.cameras.contains(camera)) {
			return false;
		}
		java.util.EnumSet<ConsoleModule> set = this.cameraModules.computeIfAbsent(camera.immutable(), c -> java.util.EnumSet.noneOf(ConsoleModule.class));
		boolean changed = on ? set.add(module) : set.remove(module);
		if (set.isEmpty()) {
			this.cameraModules.remove(camera);
		}
		if (changed) {
			this.changed();
			this.spreadModules();
		}
		return true;
	}

	public @Nullable ConsoleModule getSlot(int slot) {
		return slot >= 0 && slot < this.slots.length ? this.slots[slot] : null;
	}

	public java.util.@Nullable UUID alertOwner() {
		return this.alertOwner;
	}

	/** Server side: puts a module in a slot (or empties it with null). False if that module is already in the other slot. */
	public boolean setSlot(int slot, @Nullable ConsoleModule module, net.minecraft.world.entity.player.@Nullable Player by) {
		if (slot < 0 || slot >= this.slots.length || this.slots[slot] == module) {
			return this.slots[slot] == module;
		}
		if (module != null) {
			for (int i = 0; i < this.slots.length; i++) {
				if (i != slot && this.slots[i] == module) {
					return false;
				}
			}
		}
		ConsoleModule old = this.slots[slot];
		this.slots[slot] = module;
		if (module == ConsoleModule.ALERT && by != null) {
			this.alertOwner = by.getUUID();
		}
		this.rebuildModules();
		this.changed();
		if (old != null && !this.modules.contains(old)) {
			// Taken out: its per-camera switches go, so it starts off for every camera if it goes back in.
			for (java.util.EnumSet<ConsoleModule> on : this.cameraModules.values()) {
				on.remove(old);
			}
			this.cameraModules.values().removeIf(java.util.EnumSet::isEmpty);
		}
		this.spreadModules();
		return true;
	}

	private void rebuildModules() {
		this.modules.clear();
		for (ConsoleModule module : this.slots) {
			if (module != null) {
				this.modules.add(module);
			}
		}
	}

	public boolean hasTracking() {
		return this.hasModule(ConsoleModule.TRACKING);
	}

	public List<ConsoleModule> getModules() {
		return Collections.unmodifiableList(this.modules);
	}

	/** Server side: installs a module. False if it's already in or the console is full. */
	public boolean installModule(ConsoleModule module, net.minecraft.world.entity.player.@Nullable Player by) {
		if (this.modules.contains(module)) {
			return false;
		}
		for (int i = 0; i < this.slots.length; i++) {
			if (this.slots[i] == null) {
				return this.setSlot(i, module, by);
			}
		}
		return false;
	}

	/** Server side: takes the most recently installed module out and returns it, or null if there are none. */
	public @Nullable ConsoleModule removeLastModule() {
		for (int i = this.slots.length - 1; i >= 0; i--) {
			ConsoleModule module = this.slots[i];
			if (module != null) {
				this.setSlot(i, null, null);
				return module;
			}
		}
		return null;
	}

	/** Gives the console's modules to its cameras. */
	public void spreadModules() {
		if (!this.muted.isEmpty() && this.level != null) {
			for (BlockPos camera : this.muted) {
				this.setMuted(camera, true);
			}
			this.muted.clear();
			this.changed();
		}
		if (this.level == null || this.level.isClientSide()) {
			return;
		}
		for (BlockPos camera : this.cameras) {
			if (this.level.isLoaded(camera) && this.level.getBlockEntity(camera) instanceof CameraBlockEntity entity) {
				for (ConsoleModule module : ConsoleModule.values()) {
					entity.setModuleFrom(this.getBlockPos(), module, this.moduleOn(camera, module));
				}
			}
		}
	}

	private void setModuleOnCameras(ConsoleModule module, boolean on) {
		if (this.level == null || this.level.isClientSide()) {
			return;
		}
		for (BlockPos camera : this.cameras) {
			if (this.level.isLoaded(camera) && this.level.getBlockEntity(camera) instanceof CameraBlockEntity entity) {
				entity.setModuleFrom(this.getBlockPos(), module, on);
			}
		}
	}

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		super.preRemoveSideEffects(pos, state);
		// The modules go with the console: its cameras lose them (unless another console has them), and they drop.
		for (ConsoleModule module : this.modules) {
			this.setModuleOnCameras(module, false);
			if (this.level != null) {
				net.minecraft.world.level.block.Block.popResource(this.level, pos, new net.minecraft.world.item.ItemStack(module.item()));
			}
		}
	}

	public ConsoleBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.CONSOLE, pos, state);
	}

	public List<BlockPos> getCameras() {
		return Collections.unmodifiableList(this.cameras);
	}

	public boolean hasCamera(BlockPos camera) {
		return this.cameras.contains(camera);
	}

	public int indexOf(BlockPos camera) {
		return this.cameras.indexOf(camera);
	}

	/** Adds a camera. Returns its number from 0, or -1 if the console is full. A camera already on it keeps its number. */
	public int addCamera(BlockPos camera) {
		int existing = this.cameras.indexOf(camera);
		if (existing >= 0) {
			return existing;
		}
		if (this.cameras.size() >= MAX_CAMERAS) {
			return -1;
		}
		this.cameras.add(camera.immutable());
		this.changed();
		this.spreadModules();
		return this.cameras.size() - 1;
	}

	public void clearCameras() {
		for (ConsoleModule module : this.modules) {
			this.setModuleOnCameras(module, false);
		}
		this.cameras.clear();
		this.cameraModules.clear();
		this.muted.clear();
		this.changed();
	}

	private void changed() {
		this.setChanged();
		if (this.level != null) {
			this.level.sendBlockUpdated(this.getBlockPos(), this.getBlockState(), this.getBlockState(), 3);
		}
		this.updateLight();
	}

	/** Server side: a fitted monitor glows while the console has cameras. */
	public void updateLight() {
		if (this.level == null || this.level.isClientSide()) {
			return;
		}
		BlockState state = this.getBlockState();
		boolean lit = state.hasProperty(com.blockwatch.block.CameraConsoleBlock.MONITOR) && state.getValue(com.blockwatch.block.CameraConsoleBlock.MONITOR) && !this.cameras.isEmpty();
		if (state.hasProperty(com.blockwatch.block.ScreenLight.LIT) && state.getValue(com.blockwatch.block.ScreenLight.LIT) != lit) {
			this.level.setBlock(this.getBlockPos(), state.setValue(com.blockwatch.block.ScreenLight.LIT, lit), 3);
		}
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		this.muted.clear();
		for (int i = 0; i < MAX_CAMERAS; i++) {
			input.read("muted" + i, BlockPos.CODEC).ifPresent(this.muted::add);
		}
		java.util.Arrays.fill(this.slots, null);
		for (int i = 0; i < ConsoleModule.MAX_PER_CONSOLE; i++) {
			ConsoleModule module = ConsoleModule.byId(input.getStringOr("module" + i, ""));
			if (module != null && !java.util.Arrays.asList(this.slots).contains(module)) {
				this.slots[i] = module;
			}
		}
		if (input.getBooleanOr("tracking", false) && !java.util.Arrays.asList(this.slots).contains(ConsoleModule.TRACKING)) {
			// 0.8/0.9 kept a single tracking flag.
			for (int i = 0; i < this.slots.length; i++) {
				if (this.slots[i] == null) {
					this.slots[i] = ConsoleModule.TRACKING;
					break;
				}
			}
		}
		this.rebuildModules();
		this.alertOwner = input.read("alert_owner", net.minecraft.core.UUIDUtil.CODEC).orElse(null);
		this.owner = input.read("owner", net.minecraft.core.UUIDUtil.CODEC).orElse(null);
		this.ownerName = input.getStringOr("owner_name", "");
		this.keyVersion = input.getIntOr("key_version", 0);
		this.cardsKeyed = input.getIntOr("cards_keyed", 0);
		this.cameras.clear();
		for (int i = 0; i < MAX_CAMERAS; i++) {
			@Nullable BlockPos camera = input.read("camera" + i, BlockPos.CODEC).orElse(null);
			if (camera != null) {
				this.cameras.add(camera);
			}
		}
		// Per-camera switches (0.20). Older saves have none, so per-camera modules start off.
		this.cameraModules.clear();
		for (int i = 0; i < this.cameras.size(); i++) {
			java.util.EnumSet<ConsoleModule> on = java.util.EnumSet.noneOf(ConsoleModule.class);
			for (String id : input.getStringOr("camera_modules" + i, "").split(",")) {
				ConsoleModule module = ConsoleModule.byId(id);
				if (module != null && module.perCamera()) {
					on.add(module);
				}
			}
			if (!on.isEmpty()) {
				this.cameraModules.put(this.cameras.get(i), on);
			}
		}
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		for (int i = 0; i < this.slots.length; i++) {
			if (this.slots[i] != null) {
				output.putString("module" + i, this.slots[i].id());
			}
		}
		if (this.alertOwner != null) {
			output.store("alert_owner", net.minecraft.core.UUIDUtil.CODEC, this.alertOwner);
		}
		if (this.owner != null) {
			output.store("owner", net.minecraft.core.UUIDUtil.CODEC, this.owner);
		}
		output.putString("owner_name", this.ownerName);
		output.putInt("key_version", this.keyVersion);
		output.putInt("cards_keyed", this.cardsKeyed);
		int m = 0;
		for (BlockPos camera : this.muted) {
			if (m < MAX_CAMERAS) {
				// Only until they've been handed over to the cameras.
				output.store("muted" + m++, BlockPos.CODEC, camera);
			}
		}
		for (int i = 0; i < this.cameras.size(); i++) {
			output.store("camera" + i, BlockPos.CODEC, this.cameras.get(i));
			java.util.EnumSet<ConsoleModule> on = this.cameraModules.get(this.cameras.get(i));
			if (on != null && !on.isEmpty()) {
				output.putString("camera_modules" + i, on.stream().map(ConsoleModule::id).collect(java.util.stream.Collectors.joining(",")));
			}
		}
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
