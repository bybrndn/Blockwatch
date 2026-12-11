package com.blockwatch.client.feed;

import com.blockwatch.client.mixin.CameraAccessor;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

/** A camera placed at a security camera's lens instead of the player's eyes. */
public class FeedCamera extends Camera {
	public static final float NEAR_PLANE = 0.05F;
	private long lastProbeTick = Long.MIN_VALUE;
	/** The cull frustum's combined matrix (projection times view rotation), for mods that cull from a matrix. */
	private final Matrix4f cullMatrix = new Matrix4f();

	public void setup(ClientLevel level, Entity viewer, Vec3 position, float yaw, float pitch, float fov, int width, int height, float depthFar) {
		this.setLevel(level);
		// The player stays the camera entity so their body is drawn in the feed (the camera is "detached").
		this.setEntity(viewer);
		this.setPosition(position);
		this.setRotation(yaw, pitch);

		CameraAccessor access = (CameraAccessor) (Object) this;
		access.blockwatch$setDetached(true);
		access.blockwatch$setDepthFar(depthFar);
		access.blockwatch$setFov(fov);
		access.blockwatch$setHudFov(fov);
		access.blockwatch$setInitialized(true);

		Matrix4f view = this.getViewRotationMatrix(new Matrix4f());
		Matrix4f cullProjection = new Matrix4f()
			.perspective(fov * Mth.DEG_TO_RAD, (float) width / (float) height, NEAR_PLANE, depthFar, RenderSystem.getDevice().getDeviceInfo().isZZeroToOne());
		this.cullMatrix.set(cullProjection).mul(view);
		Frustum frustum = new Frustum(view, cullProjection);
		frustum.prepare(position.x, position.y, position.z);
		access.blockwatch$setCullFrustum(frustum);
		access.blockwatch$getProjection().setupPerspective(NEAR_PLANE, depthFar, fov, width, height);

		long gameTime = level.getGameTime();
		if (gameTime != this.lastProbeTick) {
			this.attributeProbe().tick(level, position);
			this.lastProbeTick = gameTime;
		}
	}

	public Matrix4f getCullMatrix() {
		return this.cullMatrix;
	}

	/**
	 * The level extractor only re-culls its section list from the player's occlusion graph when the frustum
	 * is not captured. Feeds supply their own section list, so report the frustum as captured.
	 */
	@Override
	public @Nullable Frustum getCapturedFrustum() {
		return this.getCullFrustum();
	}
}
