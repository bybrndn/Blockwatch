package com.blockwatch.client.feed;

import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.client.config.BlockwatchConfig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Tracking boxes: what a camera with a Tracking Module can see, and where each thing sits in its picture.
 * Who's visible is worked out a few times a second (same test as the motion alarm); where they are in the
 * picture every frame, from their smoothed position, so boxes glide with them.
 */
public final class Tracking {
	/** Something a camera sees. alarm: it sets off that camera's motion alarm. */
	public record Target(int entityId, boolean alarm) {
	}

	/** A target's box in the camera's picture: left, top, right, bottom from 0 to 1, top-down. */
	public record Box(Entity entity, boolean alarm, float left, float top, float right, float bottom, double distance, float lockOn) {
	}

	private record Cached(long tick, List<Target> targets) {
	}

	private static final Map<BlockPos, Cached> CACHE = new HashMap<>();
	/** When each camera first saw each entity, for the lock-on animation. */
	private static final Map<Long, Long> FIRST_SEEN = new HashMap<>();
	private static final long LOCK_ON_MILLIS = 220L;

	private Tracking() {
	}

	public static boolean active(CameraBlockEntity camera) {
		return camera.isTracking() && BlockwatchConfig.get().trackingBoxes;
	}

	/** Everything the camera can see right now (refreshed a few times a second). */
	public static List<Target> visible(CameraBlockEntity camera) {
		return targets(camera);
	}

	private static List<Target> targets(CameraBlockEntity camera) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null) {
			return List.of();
		}
		long tick = level.getGameTime();
		Cached cached = CACHE.get(camera.getBlockPos());
		if (cached != null && tick - cached.tick() < 4L && tick >= cached.tick()) {
			return cached.targets();
		}
		Vec3 lens = camera.getLensPosition();
		AABB area = new AABB(lens, lens).inflate(CameraBlockEntity.MOTION_RANGE);
		List<Target> targets = new ArrayList<>();
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, area,
			e -> e.isAlive() && !e.isSpectator() && !(e instanceof net.minecraft.world.entity.decoration.ArmorStand))) {
			if (camera.canSee(level, entity)) {
				targets.add(new Target(entity.getId(), camera.alarmsOn(entity) && !camera.alertsMuted()));
			}
		}
		if (CACHE.size() > 256) {
			CACHE.clear();
			FIRST_SEEN.clear();
		}
		CACHE.put(camera.getBlockPos().immutable(), new Cached(tick, targets));
		return targets;
	}

	/** Boxes for everything the camera sees, in its picture at this aspect ratio (width / height). */
	public static List<Box> boxes(CameraBlockEntity camera, float aspect) {
		if (!active(camera) || camera.isJammed()) {
			return List.of();
		}
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null) {
			return List.of();
		}
		float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Vec3 lens = camera.getLensPosition();
		float yaw = AimOverride.yaw(camera);
		float pitch = AimOverride.pitch(camera);
		float fov = AimOverride.fov(camera);
		Vec3 forward = Vec3.directionFromRotation(pitch, yaw);
		float yawRad = yaw * Mth.DEG_TO_RAD;
		// Yaw 0 looks south: the picture's right is west.
		Vec3 right = new Vec3(-Mth.cos(yawRad), 0.0, -Mth.sin(yawRad));
		Vec3 up = right.cross(forward);
		double tanV = Math.tan(Math.toRadians(fov / 2.0));
		long now = Util.getMillis();
		List<Box> boxes = new ArrayList<>();
		for (Target target : targets(camera)) {
			Entity entity = minecraft.level.getEntity(target.entityId());
			if (entity == null) {
				continue;
			}
			Vec3 smooth = entity.getPosition(partial);
			AABB bounds = entity.getBoundingBox().move(smooth.subtract(entity.position()));
			float[] box = project(bounds, lens, forward, right, up, tanV, aspect);
			if (box == null) {
				continue;
			}
			long key = camera.getBlockPos().asLong() * 31L + entity.getId();
			long first = FIRST_SEEN.computeIfAbsent(key, k -> now);
			float lockOn = Math.min(1.0F, (now - first) / (float) LOCK_ON_MILLIS);
			boxes.add(new Box(entity, target.alarm(), box[0], box[1], box[2], box[3], bounds.getCenter().distanceTo(lens), lockOn));
		}
		return boxes;
	}

	/** How far a Thermal Module sees warm bodies, through anything. */
	public static final double THERMAL_RANGE = 24.0;

	/**
	 * Heat shapes for a camera with a Thermal Module: every living thing within range in front of it, whether or not
	 * the camera can see it (leaves, walls and darkness don't hide body heat). Empty without the module.
	 */
	public static List<Box> heat(CameraBlockEntity camera, float aspect) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null || camera.isJammed() || !camera.hasModule(com.blockwatch.block.entity.ConsoleModule.THERMAL)) {
			return List.of();
		}
		float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Vec3 lens = camera.getLensPosition();
		float yaw = AimOverride.yaw(camera);
		float pitch = AimOverride.pitch(camera);
		float fov = AimOverride.fov(camera);
		Vec3 forward = Vec3.directionFromRotation(pitch, yaw);
		float yawRad = yaw * Mth.DEG_TO_RAD;
		Vec3 right = new Vec3(-Mth.cos(yawRad), 0.0, -Mth.sin(yawRad));
		Vec3 up = right.cross(forward);
		double tanV = Math.tan(Math.toRadians(fov / 2.0));
		AABB area = new AABB(lens, lens).inflate(THERMAL_RANGE);
		List<Box> boxes = new ArrayList<>();
		for (LivingEntity entity : minecraft.level.getEntitiesOfClass(LivingEntity.class, area,
			e -> e.isAlive() && !e.isSpectator() && !(e instanceof net.minecraft.world.entity.decoration.ArmorStand))) {
			Vec3 smooth = entity.getPosition(partial);
			AABB bounds = entity.getBoundingBox().move(smooth.subtract(entity.position()));
			float[] box = project(bounds, lens, forward, right, up, tanV, aspect);
			if (box != null) {
				boxes.add(new Box(entity, false, box[0], box[1], box[2], box[3], bounds.getCenter().distanceTo(lens), 1.0F));
			}
		}
		return boxes;
	}

	/** Projects a box's 8 corners into the picture. Null if it's behind the camera or off the picture. */
	private static float @Nullable [] project(AABB bounds, Vec3 lens, Vec3 forward, Vec3 right, Vec3 up, double tanV, float aspect) {
		float left = Float.MAX_VALUE;
		float top = Float.MAX_VALUE;
		float rightEdge = -Float.MAX_VALUE;
		float bottom = -Float.MAX_VALUE;
		boolean any = false;
		for (int i = 0; i < 8; i++) {
			double x = (i & 1) == 0 ? bounds.minX : bounds.maxX;
			double y = (i & 2) == 0 ? bounds.minY : bounds.maxY;
			double z = (i & 4) == 0 ? bounds.minZ : bounds.maxZ;
			Vec3 d = new Vec3(x - lens.x, y - lens.y, z - lens.z);
			double depth = d.dot(forward);
			if (depth < 0.05) {
				continue;
			}
			any = true;
			float u = (float) ((d.dot(right) / (depth * tanV * aspect) + 1.0) / 2.0);
			float v = (float) ((1.0 - d.dot(up) / (depth * tanV)) / 2.0);
			left = Math.min(left, u);
			rightEdge = Math.max(rightEdge, u);
			top = Math.min(top, v);
			bottom = Math.max(bottom, v);
		}
		if (!any || rightEdge < 0.0F || left > 1.0F || bottom < 0.0F || top > 1.0F) {
			return null;
		}
		return new float[] {Mth.clamp(left, 0.0F, 1.0F), Mth.clamp(top, 0.0F, 1.0F), Mth.clamp(rightEdge, 0.0F, 1.0F), Mth.clamp(bottom, 0.0F, 1.0F)};
	}

	/** Upper-case label: a player's name, or the mob's kind, plus how far away it is. */
	public static String label(Box box) {
		Entity entity = box.entity();
		String name = entity instanceof net.minecraft.world.entity.player.Player ? entity.getName().getString() : entity.getType().getDescription().getString();
		return name.toUpperCase(java.util.Locale.ROOT) + "  " + Math.round(box.distance()) + "m";
	}

	public static void clear() {
		CACHE.clear();
		FIRST_SEEN.clear();
	}
}
