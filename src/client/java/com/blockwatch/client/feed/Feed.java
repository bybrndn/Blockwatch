package com.blockwatch.client.feed;

import com.blockwatch.Blockwatch;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.renderpearl.api.GpuFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

/** One camera's live picture: an off-screen render target plus the per-view buffers it renders with. */
final class Feed implements AutoCloseable {
	final BlockPos camera;
	final Identifier textureId;
	final TextureTarget target;
	/** Each feed keeps its own fog state, so fog colour fades never leak between views. */
	final FogRenderer fog;
	final ProjectionMatrixBuffer projection;
	/** The game's sky renderer always draws into the screen it was created for, so each feed needs its own. */
	final SkyRenderer sky;
	final int width;
	final int height;
	long lastRenderNanos;
	long lastRequestNanos;
	boolean hasPicture;

	/** The full-screen camera view's feed, named "view". */
	boolean isView() {
		return this.textureId.getPath().equals("feed/view");
	}

	Feed(BlockPos camera, int width, int height) {
		this(camera, width, height, camera.getX() + "_" + camera.getY() + "_" + camera.getZ());
	}

	Feed(BlockPos camera, int width, int height, String name) {
		this.camera = camera.immutable();
		this.width = width;
		this.height = height;
		this.textureId = Blockwatch.id("feed/" + name);
		this.target = new TextureTarget("Blockwatch feed " + camera.toShortString(), width, height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
		this.fog = new FogRenderer();
		this.projection = new ProjectionMatrixBuffer("Blockwatch feed");
		Minecraft minecraft = Minecraft.getInstance();
		this.sky = new SkyRenderer(minecraft.getTextureManager(), minecraft.getAtlasManager(), this.target);
		Minecraft.getInstance().getTextureManager().register(this.textureId, new FeedTexture(this.target));
	}

	@Override
	public void close() {
		Minecraft.getInstance().getTextureManager().release(this.textureId);
		this.target.destroyBuffers();
		this.fog.close();
		this.projection.close();
		this.sky.close();
	}
}
