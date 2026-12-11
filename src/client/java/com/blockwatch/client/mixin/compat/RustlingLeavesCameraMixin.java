package com.blockwatch.client.mixin.compat;

import com.blockwatch.client.feed.FeedCamera;
import com.blockwatch.client.feed.FeedRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Rustling Leaves records the camera from Fabric API's end-of-extraction event, and that event always reports the
 * player's camera (GameRenderer.mainCamera()), even while a feed is gathering the world. Feeds then drew the leaves
 * laid out around the player from the security camera's eye: shifted, floating in the air and seen through walls.
 * During a feed, Rustling Leaves is given the feed camera and its frustum instead.
 */
@Pseudo
@Mixin(targets = "com.pockyl.rustling_leaves.client.render.backend.LevelRenderHook", remap = false)
public abstract class RustlingLeavesCameraMixin {
	@ModifyVariable(method = "extract", at = @At("HEAD"), argsOnly = true, require = 0)
	private static Camera blockwatch$feedCamera(Camera camera) {
		FeedCamera feed = FeedRenderer.activeFeedCamera();
		return feed != null ? feed : camera;
	}

	@ModifyVariable(method = "extract", at = @At("HEAD"), argsOnly = true, require = 0)
	private static Frustum blockwatch$feedFrustum(Frustum frustum) {
		FeedCamera feed = FeedRenderer.activeFeedCamera();
		return feed != null ? feed.getCullFrustum() : frustum;
	}
}
