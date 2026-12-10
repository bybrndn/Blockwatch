package com.blockwatch.client.feed;

import com.blockwatch.block.entity.CameraBlockEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Smooth lock-on for cameras in follow mode, worked out on each player's own game every frame so the picture glides.
 * The server steers the same way, more coarsely, and saves where the camera ends up.
 */
public final class ClientFollow {
	private static final class Aim {
		float yaw;
		float pitch;
		float fov;
		long millis;
		int targetId = -1;
	}

	private static final Map<BlockPos, Aim> AIMS = new HashMap<>();

	private ClientFollow() {
	}

	/** The id of the entity a following camera is locked on to, or -1. */
	public static int target(CameraBlockEntity camera) {
		Aim aim = AIMS.get(camera.getBlockPos());
		return aim != null && camera.isFollowing() ? aim.targetId : -1;
	}

	/** {yaw, pitch, fov} for a following camera, stepped towards its target since the last call. */
	public static float[] aim(CameraBlockEntity camera) {
		// Re-locked while still settling back: start from where the picture is now.
		Aim aim = AIMS.computeIfAbsent(camera.getBlockPos().immutable(), pos -> {
			Aim start = new Aim();
			start.yaw = camera.getYaw();
			start.pitch = camera.getPitch();
			start.fov = camera.getFov();
			return start;
		});
		long now = Util.getMillis();
		float dt = aim.millis == 0L ? 0.0F : Math.min(0.1F, (now - aim.millis) / 1000.0F);
		if (dt <= 0.0F && aim.millis != 0L) {
			return new float[] {aim.yaw, aim.pitch, aim.fov};
		}
		aim.millis = now;
		Minecraft minecraft = Minecraft.getInstance();
		Entity target = pick(camera, aim);
		if (target != null && minecraft.level != null) {
			float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
			Vec3 at = target.getBoundingBox().move(target.getPosition(partial).subtract(target.position())).getCenter();
			Vec3 lens = camera.getLensPosition();
			float[] wanted = CameraBlockEntity.aimAt(lens, at);
			float[] limited = CameraBlockEntity.limitAim(camera.getBlockState(), wanted[0], wanted[1]);
			float wantedFov = CameraBlockEntity.followFov(at.distanceTo(lens));
			// Eased, and never faster than the server's turn and zoom limits.
			float ease = 1.0F - (float) Math.exp(-6.0F * dt);
			float turn = CameraBlockEntity.FOLLOW_DEGREES_PER_SECOND * dt;
			float zoom = CameraBlockEntity.FOLLOW_ZOOM_PER_SECOND * dt;
			aim.yaw = Mth.wrapDegrees(aim.yaw + Mth.clamp(Mth.wrapDegrees(limited[0] - aim.yaw) * ease, -turn, turn));
			aim.pitch += Mth.clamp((limited[1] - aim.pitch) * ease, -turn, turn);
			aim.fov += Mth.clamp((wantedFov - aim.fov) * ease, -zoom, zoom);
		}
		return new float[] {aim.yaw, aim.pitch, aim.fov};
	}

	/** Keeps the same target while it's still in view; otherwise the nearest one (only alarm-setting ones if the alarm is on). */
	private static Entity pick(CameraBlockEntity camera, Aim aim) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null) {
			return null;
		}
		Vec3 lens = camera.getLensPosition();
		boolean alarmOnly = camera.getMotionMode() != CameraBlockEntity.MotionMode.OFF;
		Entity best = null;
		double bestDistance = Double.MAX_VALUE;
		for (Tracking.Target target : Tracking.visible(camera)) {
			if (alarmOnly && !target.alarm()) {
				continue;
			}
			Entity entity = minecraft.level.getEntity(target.entityId());
			if (entity == null) {
				continue;
			}
			if (entity.getId() == aim.targetId) {
				return entity;
			}
			double distance = entity.distanceToSqr(lens);
			if (distance < bestDistance) {
				best = entity;
				bestDistance = distance;
			}
		}
		aim.targetId = best != null ? best.getId() : -1;
		return best;
	}

	/**
	 * For a camera that just stopped following: eases from the last lock-on aim to the camera's own aim (where the
	 * lock started), then lets go. Null once settled, or if it wasn't following.
	 */
	public static float[] settle(CameraBlockEntity camera) {
		Aim aim = AIMS.get(camera.getBlockPos());
		if (aim == null) {
			return null;
		}
		long now = Util.getMillis();
		float dt = Math.min(0.1F, Math.max(0L, now - aim.millis) / 1000.0F);
		aim.millis = now;
		aim.targetId = -1;
		float ease = 1.0F - (float) Math.exp(-5.0F * dt);
		float yawGap = Mth.wrapDegrees(camera.getYaw() - aim.yaw);
		float pitchGap = camera.getPitch() - aim.pitch;
		float fovGap = camera.getFov() - aim.fov;
		if (Math.abs(yawGap) < 0.2F && Math.abs(pitchGap) < 0.2F && Math.abs(fovGap) < 0.2F) {
			AIMS.remove(camera.getBlockPos());
			return null;
		}
		aim.yaw = Mth.wrapDegrees(aim.yaw + yawGap * ease);
		aim.pitch += pitchGap * ease;
		aim.fov += fovGap * ease;
		return new float[] {aim.yaw, aim.pitch, aim.fov};
	}

	/**
	 * A lock is starting: begin from where the picture is right now. Without this, a camera locked, unlocked (the
	 * console then steering it home) and locked again would carry on from where the old lock left off, and jump.
	 */
	public static void startFrom(BlockPos camera, float yaw, float pitch, float fov) {
		Aim aim = new Aim();
		aim.yaw = Mth.wrapDegrees(yaw);
		aim.pitch = pitch;
		aim.fov = fov;
		aim.millis = Util.getMillis();
		AIMS.put(camera.immutable(), aim);
	}

	/** Forgets cameras that stopped following, so they start from their real aim next time. */
	public static void forget(BlockPos camera) {
		AIMS.remove(camera);
	}

	public static void clear() {
		AIMS.clear();
	}
}
