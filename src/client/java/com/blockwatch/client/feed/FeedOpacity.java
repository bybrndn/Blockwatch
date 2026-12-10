package com.blockwatch.client.feed;

import com.blockwatch.Blockwatch;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Makes a finished camera picture fully opaque.
 *
 * The game leaves its picture's alpha channel half-filled: the background is cleared with alpha 0 and
 * stars, sun and moon write their own alpha. Your own view never shows alpha, but a screen or the camera
 * view does, so those spots came out see-through (black). This pass writes alpha 1 everywhere and leaves
 * the colours alone, using the game's own full-screen shaders on a plain white texture.
 */
final class FeedOpacity {
	private static final Identifier WHITE = Blockwatch.id("textures/screen/opaque.png");
	private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
		.withLocation(Blockwatch.id("pipeline/feed_opacity"))
		.withVertexShader("core/screenquad")
		.withFragmentShader("core/blit_screen")
		.withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
		.withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALPHA))
		.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
		.build();

	private FeedOpacity() {
	}

	static void apply(RenderTarget target) {
		GpuTextureView output = target.getColorTextureView();
		if (output == null) {
			return;
		}
		GpuTextureView white = Minecraft.getInstance().getTextureManager().getTexture(WHITE).getTextureView();
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Blockwatch feed opacity", output, Optional.empty())) {
			pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
			RenderSystem.bindDefaultUniforms(pass);
			pass.setUniform("InSampler", white, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
			pass.draw(3, 1, 0, 0);
		}
	}
}
