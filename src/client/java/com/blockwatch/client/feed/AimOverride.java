package com.blockwatch.client.feed;

import com.blockwatch.block.entity.CameraBlockEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Util;

/**
 * While a console drives a camera, its feed follows the console's smooth local aim instead of the last value
 * the server sent back, which lags behind and would make the picture jitter. Ends a moment after control
 * stops, once the server has caught up.
 */
public final class AimOverride {
	/** yieldsToScan: keep showing this aim only until the server says the camera is scanning. */
	private record Aim(float yaw, float pitch, float fov, long until, boolean yieldsToScan) {
	}

	private static final Map<BlockPos, Aim> AIMS = new HashMap<>();

	private AimOverride() {
	}

	public static void set(BlockPos camera, float yaw, float pitch, float fov, long holdMillis) {
		AIMS.put(camera.immutable(), new Aim(yaw, pitch, fov, Util.getMillis() + holdMillis, false));
	}

	private static Aim get(CameraBlockEntity camera) {
		Aim aim = AIMS.get(camera.getBlockPos());
		if (aim != null && Util.getMillis() > aim.until()) {
			AIMS.remove(camera.getBlockPos());
			return null;
		}
		return aim;
	}

	/** The console's own aim, unless it's waiting to hand over to a sweep or a lock that has started. */
	private static Aim manual(CameraBlockEntity camera) {
		Aim aim = get(camera);
		if (aim != null && aim.yieldsToScan() && (camera.isScanning() || camera.isFollowing())) {
			return null;
		}
		return aim;
	}

	private static float[] follow(CameraBlockEntity camera) {
		if (camera.isFollowing()) {
			return ClientFollow.aim(camera);
		}
		// Just unlocked: glide back to where the lock started instead of jumping.
		return ClientFollow.settle(camera);
	}

	public static float yaw(CameraBlockEntity camera) {
		Aim aim = manual(camera);
		if (aim != null) {
			return aim.yaw();
		}
		float[] follow = follow(camera);
		if (follow != null) {
			return follow[0];
		}
		// A scanning camera's yaw comes from world time; the partial tick makes the sweep smooth.
		return camera.getYaw(net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
	}

	public static float pitch(CameraBlockEntity camera) {
		Aim aim = manual(camera);
		if (aim != null) {
			return aim.pitch();
		}
		float[] follow = follow(camera);
		return follow != null ? follow[1] : camera.getPitch();
	}

	public static float fov(CameraBlockEntity camera) {
		Aim aim = manual(camera);
		if (aim != null) {
			return aim.fov();
		}
		float[] follow = follow(camera);
		return follow != null ? follow[2] : camera.getFov();
	}

	/**
	 * Keeps the current aim on screen until the server confirms the camera is scanning, then hands over to the
	 * sweep, which starts from that same aim. Avoids a jump while the confirmation is on its way.
	 */
	public static void yieldToScan(BlockPos camera) {
		Aim aim = AIMS.get(camera);
		if (aim != null) {
			AIMS.put(camera.immutable(), new Aim(aim.yaw(), aim.pitch(), aim.fov(), Util.getMillis() + 5000L, true));
		}
	}

	public static void clear() {
		AIMS.clear();
	}
}
