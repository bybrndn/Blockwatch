package com.blockwatch.client.feed;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.renderer.texture.AbstractTexture;

/** Exposes a feed's render target to the texture manager so screens can draw it like any texture. */
public class FeedTexture extends AbstractTexture {
	public FeedTexture(RenderTarget target) {
		this.texture = target.getColorTexture();
		this.textureView = target.getColorTextureView();
		this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
	}

	/** The render target owns the GPU texture; the feed closes the target itself. */
	@Override
	protected void releaseTextures() {
		this.texture = null;
		this.textureView = null;
	}
}
