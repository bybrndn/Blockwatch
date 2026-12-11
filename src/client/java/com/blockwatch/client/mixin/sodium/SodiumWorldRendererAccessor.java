package com.blockwatch.client.mixin.sodium;

import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = SodiumWorldRenderer.class, remap = false)
public interface SodiumWorldRendererAccessor {
	@Accessor("renderSectionManager")
	RenderSectionManager blockwatch$getRenderSectionManager();

	@Accessor("uniformBufferManager")
	UniformBufferManager blockwatch$getUniformBufferManager();

	@Accessor("useEntityCulling")
	boolean blockwatch$getUseEntityCulling();

	@Accessor("useEntityCulling")
	void blockwatch$setUseEntityCulling(boolean useEntityCulling);

	@Accessor("lastFogParameters")
	FogParameters blockwatch$getLastFogParameters();

	@Accessor("lastFogParameters")
	void blockwatch$setLastFogParameters(FogParameters fogParameters);

	/** Where Sodium last saw the player's camera. A feed's terrain setup overwrites these; they're put back after. */
	@Accessor("lastCameraPos")
	Vector3d blockwatch$getLastCameraPos();

	@Accessor("lastCameraPos")
	void blockwatch$setLastCameraPos(Vector3d pos);

	@Accessor("lastCameraPitch")
	double blockwatch$getLastCameraPitch();

	@Accessor("lastCameraPitch")
	void blockwatch$setLastCameraPitch(double pitch);

	@Accessor("lastCameraYaw")
	double blockwatch$getLastCameraYaw();

	@Accessor("lastCameraYaw")
	void blockwatch$setLastCameraYaw(double yaw);

	@Accessor("cullMatrix")
	Matrix4f blockwatch$getCullMatrix();

	@Accessor("cullMatrix")
	void blockwatch$setCullMatrix(Matrix4f matrix);
}
