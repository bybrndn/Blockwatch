package com.blockwatch.client.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Camera.class)
public interface CameraAccessor {
	@Accessor("detached")
	void blockwatch$setDetached(boolean detached);

	@Accessor("cullFrustum")
	void blockwatch$setCullFrustum(Frustum frustum);

	@Accessor("depthFar")
	void blockwatch$setDepthFar(float depthFar);

	@Accessor("fov")
	void blockwatch$setFov(float fov);

	@Accessor("hudFov")
	void blockwatch$setHudFov(float hudFov);

	@Accessor("initialized")
	void blockwatch$setInitialized(boolean initialized);

	@Accessor("projection")
	Projection blockwatch$getProjection();
}
