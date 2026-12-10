package com.blockwatch.block.entity;

import com.blockwatch.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Stores where a dome camera is aimed. Yaw and pitch use Minecraft's entity convention:
 * yaw 0 looks south, 90 west, 180 north, -90 east; positive pitch looks down.
 */
public class CameraBlockEntity extends BlockEntity {
	public static final float MIN_FOV = 30.0F;
	public static final float MAX_FOV = 110.0F;
	public static final int MAX_NAME_LENGTH = 32;
	/** How far the lens sits from the mounting surface, in blocks. Just outside the dome. */
	private static final double LENS_OFFSET = 4.5 / 16.0;

	private String name = "";
	private float yaw;
	private float pitch;
	private float fov = 70.0F;
	/**
	 * Scan mode: the camera sweeps between scanMin and scanMin + scanWidth (yaw degrees, not wrapped), worked out
	 * from world time. scanPhase (seconds into the sweep) makes it start exactly where the camera was pointing.
	 */
	private boolean scanning;
	private float scanMin;
	private float scanWidth = 2.0F * DEFAULT_SCAN_RANGE;
	private float scanPhase;
	private long scanStart;
	/** Motion detection: what the camera reacts to, and when it last saw something. */
	private MotionMode motionMode = MotionMode.OFF;
	/**
	 * For each console module (tracking, night vision, playback): the consoles with that module this camera is linked
	 * to. While any are left, the camera has that module's effect. A console removes itself when it's broken, cleared
	 * or the module is taken out.
	 */
	private final java.util.Map<ConsoleModule, java.util.Set<BlockPos>> moduleSources = new java.util.EnumMap<>(ConsoleModule.class);
	/** Synced copy for clients: the modules with at least one source. */
	private final java.util.EnumSet<ConsoleModule> modules = java.util.EnumSet.noneOf(ConsoleModule.class);
	/** Locked on: the camera turns to follow the nearest thing it can see. Needs tracking. */
	private boolean following;
	private long lastMotion = Long.MIN_VALUE / 2;
	/** Jammed by a Signal Jammer until this game time: no picture, no motion, no tracking. */
	private long jammedUntil;
	private int lastPower;

	public CameraBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.CAMERA, pos, state);
	}

	public String getName() {
		return this.name;
	}

	/** Name shown on screens: the custom name, or the coordinates when unnamed. */
	public boolean hasCustomName() {
		return !this.name.isBlank();
	}

	public String getDisplayName() {
		if (!this.name.isBlank()) {
			return this.name;
		}
		BlockPos p = this.getBlockPos();
		return "Camera " + p.getX() + " " + p.getY() + " " + p.getZ();
	}

	/** Where the camera points now. While scanning, this follows the sweep. */
	public float getYaw() {
		return this.getYaw(0.0F);
	}

	/** Like getYaw, with the fraction of a tick for smooth movement on the client. */
	public float getYaw(float partialTick) {
		if (!this.scanning || this.level == null) {
			return this.yaw;
		}
		double seconds = Math.max(0.0, this.level.getGameTime() - this.scanStart + partialTick) / 20.0;
		return Mth.wrapDegrees(this.scanMin + this.scanWidth * sweep(seconds + this.scanPhase, this.scanWidth));
	}

	public boolean isScanning() {
		return this.scanning;
	}

	private static double travelSeconds(float width) {
		return Math.max(0.5, width / SCAN_DEGREES_PER_SECOND);
	}

	/** 0..1 along the sweep: pause at the start, ease across, pause at the end, ease back. */
	static float sweep(double seconds, float width) {
		double travel = travelSeconds(width);
		double period = 2.0 * travel + 2.0 * SCAN_PAUSE_SECONDS;
		double u = seconds % period;
		if (u < SCAN_PAUSE_SECONDS) {
			return 0.0F;
		}
		u -= SCAN_PAUSE_SECONDS;
		if (u < travel) {
			return smooth(u / travel);
		}
		u -= travel;
		if (u < SCAN_PAUSE_SECONDS) {
			return 1.0F;
		}
		u -= SCAN_PAUSE_SECONDS;
		return 1.0F - smooth(u / travel);
	}

	private static float smooth(double x) {
		return (float) (x * x * (3.0 - 2.0 * x));
	}

	/** The x in 0..1 where smooth(x) = y. */
	private static double unsmooth(double y) {
		double lo = 0.0;
		double hi = 1.0;
		for (int i = 0; i < 30; i++) {
			double mid = (lo + hi) / 2.0;
			if (smooth(mid) < y) {
				lo = mid;
			} else {
				hi = mid;
			}
		}
		return (lo + hi) / 2.0;
	}

	/**
	 * Server side: starts or stops scanning, saves and syncs. Scanning sweeps around the current aim, kept inside
	 * what the mount allows. Stopping leaves the camera pointing wherever the sweep was.
	 */
	public void setScanning(boolean on) {
		if (on == this.scanning || this.level == null) {
			return;
		}
		if (on) {
			// Sweep DEFAULT_SCAN_RANGE either side of where the camera points now. A wall camera near its turn limit
			// gets a narrower sweep on that side instead of jumping inwards.
			float yaw = this.yaw;
			float lo = yaw - DEFAULT_SCAN_RANGE;
			float hi = yaw + DEFAULT_SCAN_RANGE;
			BlockState state = this.getBlockState();
			if (state.hasProperty(FaceAttachedHorizontalDirectionalBlock.FACE) && state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE) == AttachFace.WALL) {
				float out = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING).toYRot();
				float off = Mth.clamp(Mth.wrapDegrees(yaw - out), -WALL_TURN_LIMIT, WALL_TURN_LIMIT);
				yaw = out + off;
				lo = out + Math.max(off - DEFAULT_SCAN_RANGE, -WALL_TURN_LIMIT);
				hi = out + Math.min(off + DEFAULT_SCAN_RANGE, WALL_TURN_LIMIT);
			}
			this.scanMin = lo;
			this.scanWidth = Math.max(1.0F, hi - lo);
			// Start at the current angle, heading right (towards scanMin + scanWidth).
			double fraction = Mth.clamp((yaw - lo) / this.scanWidth, 0.0F, 1.0F);
			this.scanPhase = (float) (SCAN_PAUSE_SECONDS + (fraction >= 1.0 ? travelSeconds(this.scanWidth) : unsmooth(fraction) * travelSeconds(this.scanWidth)));
			this.scanStart = this.level.getGameTime();
			this.scanning = true;
			this.following = false;
		} else {
			this.yaw = this.getYaw();
			this.scanning = false;
		}
		this.setChanged();
		this.level.sendBlockUpdated(this.getBlockPos(), this.getBlockState(), this.getBlockState(), 3);
	}

	public float getPitch() {
		return this.pitch;
	}

	public float getFov() {
		return this.fov;
	}

	/** What sets off this camera's motion alarm. */
	public enum MotionMode {
		OFF, PLAYERS, HOSTILE, ALL;

		public static MotionMode byIndex(int index) {
			MotionMode[] all = values();
			return all[Math.floorMod(index, all.length)];
		}
	}

	/** True while a Signal Jammer is blocking this camera. Works on the client too (synced). */
	public boolean isJammed() {
		return this.level != null && this.level.getGameTime() < this.jammedUntil;
	}

	public long jammedUntil() {
		return this.jammedUntil;
	}

	/** Server: jam the camera for this many ticks (an Encryption Module stops it; checked by the jammer). */
	public void jam(int ticks) {
		if (this.level == null) {
			return;
		}
		this.jammedUntil = Math.max(this.jammedUntil, this.level.getGameTime() + ticks);
		this.syncToClients();
	}

	public boolean isTracking() {
		return this.modules.contains(ConsoleModule.TRACKING);
	}

	public boolean hasModule(ConsoleModule module) {
		return this.modules.contains(module);
	}

	public boolean isFollowing() {
		return this.following && this.isTracking();
	}

	/** Server side: a console with this module now covers (or no longer covers) this camera. */
	public void setModuleFrom(BlockPos console, ConsoleModule module, boolean on) {
		java.util.Set<BlockPos> sources = this.moduleSources.computeIfAbsent(module, m -> new java.util.HashSet<>());
		boolean changed = on ? sources.add(console.immutable()) : sources.remove(console);
		if (changed) {
			this.syncModules();
		}
	}

	private void syncModules() {
		this.modules.clear();
		for (java.util.Map.Entry<ConsoleModule, java.util.Set<BlockPos>> entry : this.moduleSources.entrySet()) {
			if (!entry.getValue().isEmpty()) {
				this.modules.add(entry.getKey());
			}
		}
		if (!this.modules.contains(ConsoleModule.TRACKING) && this.following) {
			this.following = false;
			this.goHome();
		}
		this.syncToClients();
	}

	private void syncToClients() {
		this.setChanged();
		if (this.level != null) {
			this.level.sendBlockUpdated(this.getBlockPos(), this.getBlockState(), this.getBlockState(), 3);
		}
	}

	/** Drops consoles that no longer have the module, or no longer link this camera (for example broken while far away). */
	private void checkModuleSources(net.minecraft.world.level.Level level) {
		boolean changed = false;
		for (java.util.Map.Entry<ConsoleModule, java.util.Set<BlockPos>> entry : this.moduleSources.entrySet()) {
			ConsoleModule module = entry.getKey();
			changed |= entry.getValue().removeIf(pos -> level.isLoaded(pos)
				&& !(level.getBlockEntity(pos) instanceof ConsoleBlockEntity console && console.hasModule(module) && console.hasCamera(this.getBlockPos())));
		}
		if (changed) {
			this.syncModules();
		}
	}

	/** Where the camera was aimed (and zoomed) when it locked on; it goes back there when the lock ends. */
	private float homeYaw;
	private float homePitch;
	private float homeFov = 70.0F;

	public float getHomeYaw() {
		return this.homeYaw;
	}

	public float getHomePitch() {
		return this.homePitch;
	}

	public float getHomeFov() {
		return this.homeFov;
	}

	/** Server side: turns following on or off. Following and scanning exclude each other. */
	public void setFollowing(boolean on) {
		on = on && this.isTracking();
		if (on == this.following) {
			return;
		}
		if (on && this.scanning) {
			this.yaw = this.getYaw();
			this.scanning = false;
		}
		if (on) {
			this.homeYaw = this.yaw;
			this.homePitch = this.pitch;
			this.homeFov = this.fov;
		} else {
			this.goHome();
		}
		this.following = on;
		this.syncToClients();
	}

	/** Back to where the lock started. Screens ease the picture back rather than jump. */
	private void goHome() {
		this.yaw = this.homeYaw;
		this.pitch = this.homePitch;
		this.fov = Mth.clamp(this.homeFov, MIN_FOV, MAX_FOV);
	}

	/** Server side, every few ticks while following: turn towards the nearest thing in view, at most a set amount. */
	private void stepFollow(net.minecraft.world.level.Level level) {
		net.minecraft.world.entity.LivingEntity target = this.followTarget(level);
		if (target == null) {
			return;
		}
		float[] aim = aimAt(this.getLensPosition(), target.getBoundingBox().getCenter());
		float[] limited = limitAim(this.getBlockState(), aim[0], aim[1]);
		float step = FOLLOW_DEGREES_PER_SECOND / 4.0F;
		float yaw = this.yaw + Mth.clamp(Mth.wrapDegrees(limited[0] - this.yaw), -step, step);
		float pitch = this.pitch + Mth.clamp(limited[1] - this.pitch, -step, step);
		float zoomStep = FOLLOW_ZOOM_PER_SECOND / 4.0F;
		float fov = this.fov + Mth.clamp(followFov(target.getBoundingBox().getCenter().distanceTo(this.getLensPosition())) - this.fov, -zoomStep, zoomStep);
		if (Math.abs(Mth.wrapDegrees(yaw - this.yaw)) > 0.01F || Math.abs(pitch - this.pitch) > 0.01F || Math.abs(fov - this.fov) > 0.01F) {
			this.yaw = Mth.wrapDegrees(yaw);
			this.pitch = pitch;
			this.fov = fov;
			this.setChanged();
			// Clients steer smoothly by themselves; an update once a second keeps everyone in step.
			if (level.getGameTime() % 20L < 5L) {
				this.syncToClients();
			}
		}
	}

	/**
	 * What a following camera turns towards: the nearest living thing it can see. If its motion alarm is on, only
	 * things that set it off.
	 */
	public net.minecraft.world.entity.@org.jspecify.annotations.Nullable LivingEntity followTarget(net.minecraft.world.level.Level level) {
		Vec3 lens = this.getLensPosition();
		net.minecraft.world.phys.AABB area = new net.minecraft.world.phys.AABB(lens, lens).inflate(MOTION_RANGE);
		net.minecraft.world.entity.LivingEntity best = null;
		double bestDistance = Double.MAX_VALUE;
		for (net.minecraft.world.entity.LivingEntity entity : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, area, this::worthFollowing)) {
			double distance = entity.getBoundingBox().getCenter().distanceToSqr(lens);
			if (distance < bestDistance && this.canSee(level, entity)) {
				best = entity;
				bestDistance = distance;
			}
		}
		return best;
	}

	private boolean worthFollowing(net.minecraft.world.entity.LivingEntity entity) {
		if (!entity.isAlive() || entity.isSpectator() || entity instanceof net.minecraft.world.entity.decoration.ArmorStand) {
			return false;
		}
		return this.motionMode == MotionMode.OFF || this.reactsTo(entity);
	}

	/** Yaw and pitch that point from one place at another. */
	public static float[] aimAt(Vec3 from, Vec3 to) {
		Vec3 d = to.subtract(from);
		float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90.0F;
		float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
		return new float[] {Mth.wrapDegrees(yaw), pitch};
	}

	/** How fast a following camera can turn, and zoom. */
	public static final float FOLLOW_DEGREES_PER_SECOND = 90.0F;
	public static final float FOLLOW_ZOOM_PER_SECOND = 40.0F;

	/**
	 * Following cameras zoom so the target stays about the same size: roughly 5 blocks of view top to bottom at the
	 * target's distance. Wide when close, zoomed in as it walks away.
	 */
	public static float followFov(double distance) {
		float fov = (float) Math.toDegrees(2.0 * Math.atan(2.5 / Math.max(0.5, distance)));
		return Mth.clamp(fov, MIN_FOV, 70.0F);
	}

	/** Can this camera see the entity: within range, inside its picture, nothing in the way? Used by the alarm and the tracking boxes. */
	public boolean canSee(net.minecraft.world.level.Level level, net.minecraft.world.entity.LivingEntity entity) {
		Vec3 lens = this.getLensPosition();
		float yaw = this.getYaw();
		float halfV = this.fov / 2.0F;
		// Feeds are twice as wide as tall, so the picture reaches further sideways than up and down.
		float halfH = (float) Math.toDegrees(Math.atan(Math.tan(Math.toRadians(halfV)) * 2.0));
		for (Vec3 point : new Vec3[] {entity.getEyePosition(), entity.getBoundingBox().getCenter()}) {
			Vec3 to = point.subtract(lens);
			double distance = to.length();
			if (distance > MOTION_RANGE || distance < 0.01) {
				continue;
			}
			float toYaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90.0F;
			float toPitch = (float) -(Mth.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)) * Mth.RAD_TO_DEG);
			if (Math.abs(Mth.wrapDegrees(toYaw - yaw)) > halfH || Math.abs(toPitch - this.pitch) > halfV) {
				continue;
			}
			net.minecraft.world.level.ClipContext clip = new net.minecraft.world.level.ClipContext(
				lens, point, net.minecraft.world.level.ClipContext.Block.VISUAL, net.minecraft.world.level.ClipContext.Fluid.NONE,
				net.minecraft.world.phys.shapes.CollisionContext.empty()
			);
			if (level.clip(clip).getType() == net.minecraft.world.phys.HitResult.Type.MISS) {
				return true;
			}
		}
		return false;
	}

	/** Does this entity set off this camera's alarm (by its Motion alarm setting)? */
	public boolean alarmsOn(net.minecraft.world.entity.LivingEntity entity) {
		return this.reactsTo(entity);
	}

	public MotionMode getMotionMode() {
		return this.motionMode;
	}

	/** Server side: sets the motion mode, saves and syncs. */
	public void setMotionMode(MotionMode mode) {
		if (mode == this.motionMode) {
			return;
		}
		this.motionMode = mode;
		this.setChanged();
		if (this.level != null) {
			this.level.sendBlockUpdated(this.getBlockPos(), this.getBlockState(), this.getBlockState(), 3);
		}
	}

	/** Alerts muted: screens don't flash or show red boxes for this camera. It still detects and gives a redstone signal. */
	private boolean alertsMuted;

	public boolean alertsMuted() {
		return this.alertsMuted;
	}

	/** Server side: mutes or unmutes this camera's warnings everywhere it's shown. */
	public void setAlertsMuted(boolean mute) {
		if (mute != this.alertsMuted) {
			this.alertsMuted = mute;
			this.syncToClients();
		}
	}

	/** True when screens should show a motion warning for this camera: it sees motion and isn't muted. */
	public boolean showsAlert() {
		return this.seesMotion() && !this.alertsMuted;
	}

	/** True while the camera sees motion (its redstone signal is on). Works on the client too. */
	public boolean seesMotion() {
		BlockState state = this.getBlockState();
		return state.hasProperty(com.blockwatch.block.DomeCameraBlock.POWER) && state.getValue(com.blockwatch.block.DomeCameraBlock.POWER) > 0;
	}

	/** How far the motion sensor reaches, in blocks. */
	public static final double MOTION_RANGE = 16.0;
	/** The signal stays on this long after the last thing seen, so a doorway doesn't flicker. */
	private static final long MOTION_HOLD_TICKS = 40L;

	public static void serverTick(net.minecraft.world.level.Level level, BlockPos pos, BlockState state, CameraBlockEntity camera) {
		if (!camera.moduleSources.isEmpty() && level.getGameTime() % 100L == Math.floorMod(pos.hashCode(), 100)) {
			camera.checkModuleSources(level);
		}
		boolean jammed = camera.isJammed();
		if (jammed && level.getGameTime() % 15L == Math.floorMod(pos.hashCode(), 15) && level instanceof net.minecraft.server.level.ServerLevel server) {
			// Fizzing: sparks off the lens while jammed, so you can tell from outside.
			Vec3 lens = camera.getLensPosition();
			server.sendParticles(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK, lens.x, lens.y, lens.z, 2, 0.08, 0.08, 0.08, 0.04);
		}
		if (camera.isFollowing() && !jammed && level.getGameTime() % 5L == Math.floorMod(pos.hashCode(), 5)) {
			camera.stepFollow(level);
		}
		if (level.getGameTime() % 4L != Math.floorMod(pos.hashCode(), 4)) {
			return;
		}
		int power = 0;
		if (camera.motionMode != MotionMode.OFF && !jammed) {
			double nearest = camera.nearestDetected(level);
			if (nearest >= 0.0) {
				camera.lastMotion = level.getGameTime();
				// 15 right in front of the camera, down to 1 at the edge of its range.
				camera.lastPower = Mth.clamp(15 - (int) Math.floor(nearest * 14.0 / MOTION_RANGE), 1, 15);
			}
			if (level.getGameTime() - camera.lastMotion <= MOTION_HOLD_TICKS) {
				power = camera.lastPower;
			}
		}
		if (power > 0 && state.getValue(com.blockwatch.block.DomeCameraBlock.POWER) == 0) {
			camera.sendAlerts(level);
		}
		if (state.getValue(com.blockwatch.block.DomeCameraBlock.POWER) != power) {
			BlockState updated = state.setValue(com.blockwatch.block.DomeCameraBlock.POWER, power);
			level.setBlock(pos, updated, 3);
			com.blockwatch.block.DomeCameraBlock.updateNeighbours(updated, level, pos);
		}
	}

	/** What set the alarm off last, for Alert Module pings. */
	private net.minecraft.network.chat.@org.jspecify.annotations.Nullable Component lastDetected;
	/** When this camera last pinged, so a busy doorway doesn't spam. */
	private long lastAlert = Long.MIN_VALUE / 2;
	private static final long ALERT_COOLDOWN_TICKS = 200L;

	/**
	 * Alert Module: when motion starts, whoever installed the module in a console linked to this camera gets a ping on
	 * their action bar (with a soft chime only they hear), wherever they are in the same world.
	 */
	/** Server: a jammer tried this camera and its encryption held. The Alert Module's owner hears about it. */
	public void intrusionBlocked() {
		java.util.Set<BlockPos> consoles = this.moduleSources.get(ConsoleModule.ALERT);
		if (consoles == null || !(this.level instanceof net.minecraft.server.level.ServerLevel server)) {
			return;
		}
		net.minecraft.network.chat.Component name = this.hasCustomName()
			? net.minecraft.network.chat.Component.literal(this.getDisplayName())
			: net.minecraft.network.chat.Component.translatable("screen.blockwatch.unnamed_camera");
		java.util.Set<java.util.UUID> told = new java.util.HashSet<>();
		for (BlockPos pos : consoles) {
			if (!server.isLoaded(pos) || !(server.getBlockEntity(pos) instanceof ConsoleBlockEntity console) || console.alertOwner() == null
				|| !told.add(console.alertOwner())) {
				continue;
			}
			net.minecraft.server.level.ServerPlayer player = server.getServer().getPlayerList().getPlayer(console.alertOwner());
			if (player != null) {
				player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("message.blockwatch.intrusion_blocked", name)
					.withStyle(net.minecraft.ChatFormatting.GOLD));
				player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BIT,
					net.minecraft.sounds.SoundSource.BLOCKS, player.getX(), player.getY(), player.getZ(), 0.6F, 0.8F, server.getRandom().nextLong()));
			}
		}
	}

	private void sendAlerts(net.minecraft.world.level.Level level) {
		java.util.Set<BlockPos> consoles = this.moduleSources.get(ConsoleModule.ALERT);
		if (consoles == null || consoles.isEmpty() || this.alertsMuted || level.getGameTime() - this.lastAlert < ALERT_COOLDOWN_TICKS
			|| !(level instanceof net.minecraft.server.level.ServerLevel server)) {
			return;
		}
		this.lastAlert = level.getGameTime();
		java.util.Set<java.util.UUID> told = new java.util.HashSet<>();
		net.minecraft.network.chat.Component name = this.hasCustomName()
			? net.minecraft.network.chat.Component.literal(this.getDisplayName())
			: net.minecraft.network.chat.Component.translatable("screen.blockwatch.unnamed_camera");
		net.minecraft.network.chat.Component what = this.lastDetected != null ? this.lastDetected : net.minecraft.network.chat.Component.literal("?");
		for (BlockPos pos : consoles) {
			if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof ConsoleBlockEntity console) || console.alertOwner() == null
				|| !told.add(console.alertOwner())) {
				continue;
			}
			net.minecraft.server.level.ServerPlayer player = server.getServer().getPlayerList().getPlayer(console.alertOwner());
			if (player != null && player.level() == level) {
				player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("message.blockwatch.alert", name, what)
					.withStyle(net.minecraft.ChatFormatting.RED));
				player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_PLING,
					net.minecraft.sounds.SoundSource.BLOCKS, player.getX(), player.getY(), player.getZ(), 0.6F, 1.6F, level.getRandom().nextLong()));
			}
		}
	}

	/** Distance to the nearest thing that sets off the alarm and is in plain view, or -1 if there's none. */
	private double nearestDetected(net.minecraft.world.level.Level level) {
		Vec3 lens = this.getLensPosition();
		net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(lens, lens).inflate(MOTION_RANGE);
		double nearest = -1.0;
		for (net.minecraft.world.entity.LivingEntity entity : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box, this::reactsTo)) {
			if (this.canSee(level, entity)) {
				double distance = entity.getBoundingBox().getCenter().distanceTo(lens);
				if (nearest < 0.0 || distance < nearest) {
					nearest = distance;
					this.lastDetected = entity instanceof net.minecraft.world.entity.player.Player ? entity.getName() : entity.getType().getDescription();
				}
			}
		}
		return nearest;
	}

	private boolean reactsTo(net.minecraft.world.entity.LivingEntity entity) {
		if (!entity.isAlive() || entity.isSpectator() || entity instanceof net.minecraft.world.entity.decoration.ArmorStand) {
			return false;
		}
		return switch (this.motionMode) {
			case OFF -> false;
			case PLAYERS -> entity instanceof net.minecraft.world.entity.player.Player;
			case HOSTILE -> entity instanceof net.minecraft.world.entity.monster.Enemy;
			case ALL -> true;
		};
	}

	/** Applies values locally without saving or syncing; used for the live preview while aiming. */
	public void applyPreview(String name, float yaw, float pitch, float fov) {
		this.name = sanitizeName(name);
		this.yaw = Mth.wrapDegrees(yaw);
		this.pitch = Mth.clamp(pitch, -90.0F, 90.0F);
		this.fov = Mth.clamp(fov, MIN_FOV, MAX_FOV);
	}

	/** Server side: applies new settings, saves them and sends them to clients. */
	public void updateSettings(String name, float yaw, float pitch, float fov) {
		// Aiming by hand ends a sweep or a lock.
		this.scanning = false;
		this.following = false;
		this.applyPreview(name, yaw, pitch, fov);
		this.setChanged();
		if (this.level != null) {
			this.level.sendBlockUpdated(this.getBlockPos(), this.getBlockState(), this.getBlockState(), 3);
		}
	}

	/** Sets a sensible starting aim when the camera is placed. */
	public void initDefaults(BlockState state, @Nullable LivingEntity placer) {
		AttachFace face = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE);
		Direction facing = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING);
		switch (face) {
			case WALL -> {
				this.yaw = facing.toYRot();
				this.pitch = 15.0F;
			}
			case CEILING -> {
				this.yaw = placer != null ? Mth.wrapDegrees(placer.getYRot() + 180.0F) : facing.toYRot();
				this.pitch = 35.0F;
			}
			case FLOOR -> {
				this.yaw = placer != null ? Mth.wrapDegrees(placer.getYRot() + 180.0F) : facing.toYRot();
				this.pitch = 0.0F;
			}
		}
		this.setChanged();
	}

	/** World position of the lens, just outside the dome so the camera does not see itself. */
	public Vec3 getLensPosition() {
		BlockState state = this.getBlockState();
		Direction out = mountNormal(state);
		Vec3 center = Vec3.atCenterOf(this.getBlockPos());
		double fromCenter = -0.5 + LENS_OFFSET;
		return center.add(out.getStepX() * fromCenter, out.getStepY() * fromCenter, out.getStepZ() * fromCenter);
	}

	/** Direction pointing away from the surface the camera is mounted on. */
	public static Direction mountNormal(BlockState state) {
		if (!state.hasProperty(FaceAttachedHorizontalDirectionalBlock.FACE)) {
			return Direction.UP;
		}
		return switch (state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE)) {
			case FLOOR -> Direction.UP;
			case CEILING -> Direction.DOWN;
			case WALL -> state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING);
		};
	}

	/** How far either side of its centre a scanning camera sweeps, and how fast. */
	public static final float DEFAULT_SCAN_RANGE = 45.0F;
	private static final float SCAN_DEGREES_PER_SECOND = 18.0F;
	private static final double SCAN_PAUSE_SECONDS = 1.5;

	/** How far a wall camera can turn either side of straight out from the wall, in degrees. */
	public static final float WALL_TURN_LIMIT = 80.0F;

	/**
	 * Keeps a console-driven aim where the camera's mount allows: a wall camera can't look back into the wall,
	 * a ceiling camera can't look up into the ceiling, and a floor camera can't look down into the floor.
	 * Returns {yaw, pitch}.
	 */
	public static float[] limitAim(BlockState state, float yaw, float pitch) {
		yaw = Mth.wrapDegrees(yaw);
		pitch = Mth.clamp(pitch, -90.0F, 90.0F);
		if (!state.hasProperty(FaceAttachedHorizontalDirectionalBlock.FACE)) {
			return new float[] {yaw, pitch};
		}
		switch (state.getValue(FaceAttachedHorizontalDirectionalBlock.FACE)) {
			case WALL -> {
				float out = state.getValue(FaceAttachedHorizontalDirectionalBlock.FACING).toYRot();
				float offset = Mth.clamp(Mth.wrapDegrees(yaw - out), -WALL_TURN_LIMIT, WALL_TURN_LIMIT);
				yaw = Mth.wrapDegrees(out + offset);
				pitch = Mth.clamp(pitch, -80.0F, 85.0F);
			}
			case CEILING -> pitch = Mth.clamp(pitch, -5.0F, 90.0F);
			case FLOOR -> pitch = Mth.clamp(pitch, -90.0F, 5.0F);
		}
		return new float[] {yaw, pitch};
	}

	/** Eight-point compass heading for a yaw, e.g. "NE". */
	public static String compass(float yaw) {
		String[] points = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
		int index = Math.floorMod(Math.round(Mth.wrapDegrees(yaw) / 45.0F), 8);
		return points[index];
	}

	public static String sanitizeName(String name) {
		String cleaned = name == null ? "" : name.replaceAll("[\\p{Cntrl}]", "").strip();
		return cleaned.length() > MAX_NAME_LENGTH ? cleaned.substring(0, MAX_NAME_LENGTH) : cleaned;
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		this.name = sanitizeName(input.getStringOr("name", ""));
		this.yaw = Mth.wrapDegrees(input.getFloatOr("yaw", 0.0F));
		this.pitch = Mth.clamp(input.getFloatOr("pitch", 0.0F), -90.0F, 90.0F);
		this.fov = Mth.clamp(input.getFloatOr("fov", 70.0F), MIN_FOV, MAX_FOV);
		this.scanning = input.getBooleanOr("scanning", false);
		this.scanMin = input.getFloatOr("scan_min", this.yaw - DEFAULT_SCAN_RANGE);
		this.scanWidth = Mth.clamp(input.getFloatOr("scan_width", 2.0F * DEFAULT_SCAN_RANGE), 1.0F, 360.0F);
		this.scanPhase = input.getFloatOr("scan_phase", 0.0F);
		this.scanStart = input.getLongOr("scan_start", 0L);
		this.motionMode = MotionMode.byIndex(input.getIntOr("motion", 0));
		this.moduleSources.clear();
		for (ConsoleModule module : ConsoleModule.values()) {
			java.util.Set<BlockPos> sources = new java.util.HashSet<>();
			for (int i = 0; i < 16; i++) {
				input.read(module.id() + "_by" + i, BlockPos.CODEC).ifPresent(sources::add);
			}
			if (module == ConsoleModule.TRACKING) {
				// 0.9.0 saved tracking sources as tracked_by.
				for (int i = 0; i < 16; i++) {
					input.read("tracked_by" + i, BlockPos.CODEC).ifPresent(sources::add);
				}
			}
			if (!sources.isEmpty()) {
				this.moduleSources.put(module, sources);
			}
		}
		this.modules.clear();
		for (ConsoleModule module : ConsoleModule.values()) {
			java.util.Set<BlockPos> sources = this.moduleSources.get(module);
			// Clients only get the synced flags (update packets carry them).
			if ((sources != null && !sources.isEmpty()) || input.getBooleanOr("has_" + module.id(), false)) {
				this.modules.add(module);
			}
		}
		this.following = input.getBooleanOr("following", false);
		this.alertsMuted = input.getBooleanOr("alerts_muted", false);
		this.homeYaw = input.getFloatOr("home_yaw", this.yaw);
		this.homePitch = input.getFloatOr("home_pitch", this.pitch);
		this.homeFov = input.getFloatOr("home_fov", this.fov);
		this.jammedUntil = input.getLongOr("jammed_until", 0L);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putString("name", this.name);
		output.putFloat("yaw", this.yaw);
		output.putFloat("pitch", this.pitch);
		output.putFloat("fov", this.fov);
		output.putBoolean("scanning", this.scanning);
		output.putFloat("scan_min", this.scanMin);
		output.putFloat("scan_width", this.scanWidth);
		output.putFloat("scan_phase", this.scanPhase);
		output.putLong("scan_start", this.scanStart);
		output.putInt("motion", this.motionMode.ordinal());
		for (java.util.Map.Entry<ConsoleModule, java.util.Set<BlockPos>> entry : this.moduleSources.entrySet()) {
			int i = 0;
			for (BlockPos console : entry.getValue()) {
				if (i < 16) {
					output.store(entry.getKey().id() + "_by" + i++, BlockPos.CODEC, console);
				}
			}
		}
		for (ConsoleModule module : this.modules) {
			output.putBoolean("has_" + module.id(), true);
		}
		output.putBoolean("following", this.following);
		output.putBoolean("alerts_muted", this.alertsMuted);
		output.putFloat("home_yaw", this.homeYaw);
		output.putFloat("home_pitch", this.homePitch);
		output.putFloat("home_fov", this.homeFov);
		output.putLong("jammed_until", this.jammedUntil);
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
