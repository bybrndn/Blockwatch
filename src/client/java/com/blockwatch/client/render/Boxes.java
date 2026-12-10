package com.blockwatch.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

/**
 * Collects textured boxes (in pixels) and draws them with one call per texture. Textures repeat every 16 pixels,
 * counted from an anchor, so a long box (a shutter) gets its texture tiled and it slides with the anchor.
 * Faces are shaded by direction so the shapes read in any light.
 */
final class Boxes {
	// Light extra shading per face; the entity shader also lights faces by their normals.
	private static final int TOP = 0xFFFFFFFF;
	private static final int FRONT = 0xFFF0F0F0;
	private static final int SIDE = 0xFFDCDCDC;
	private static final int BOTTOM = 0xFFC4C4C4;

	/** x, y, z, u, v for 4 corners, then the face normal at [20..22]; colour and light. */
	private record Quad(float[] v, int color, int light) {
	}

	private final Map<Identifier, List<Quad>> quads = new LinkedHashMap<>();
	/** See-through quads (glass), drawn blended, one side only, with a face normal for lighting. */
	private final Map<Identifier, List<Quad>> glass = new LinkedHashMap<>();

	interface Light {
		/** Packed light for a height in pixels (0 = the bottom of the block this renderer belongs to). */
		int at(float y);
	}

	/** A box tiled vertically from anchorY. Colour multiplies the face shading (use 0xFFFFFFFF for none). */
	void box(Identifier texture, float x0, float y0, float z0, float x1, float y1, float z1, float anchorY, int tint, Light light) {
		if (x1 <= x0 || y1 <= y0 || z1 <= z0) {
			return;
		}
		// Split into 16-pixel bands from the anchor so the texture repeats instead of stretching.
		float band = (float) Math.floor((y0 - anchorY) / 16.0F) * 16.0F + anchorY;
		boolean first = true;
		while (band < y1) {
			float a = Math.max(y0, band);
			float b = Math.min(y1, band + 16.0F);
			if (b > a) {
				int l = light.at((a + b) / 2.0F);
				float va = 1.0F - (a - band) / 16.0F;
				float vb = 1.0F - (b - band) / 16.0F;
				this.sides(texture, x0, a, z0, x1, b, z1, va, vb, tint, l);
				if (first) {
					this.horizontal(texture, x0, a, z0, x1, z1, tint, BOTTOM, l);
				}
				if (b >= y1) {
					this.horizontal(texture, x0, b, z0, x1, z1, tint, TOP, l);
				}
				first = false;
			}
			band += 16.0F;
		}
	}

	private void sides(Identifier t, float x0, float y0, float z0, float x1, float y1, float z1, float va, float vb, int tint, int l) {
		float u0 = frac(x0), u1 = u0 + (x1 - x0) / 16.0F;
		float w0 = frac(z0), w1 = w0 + (z1 - z0) / 16.0F;
		int front = mul(FRONT, tint);
		int side = mul(SIDE, tint);
		this.add(t, front, l, 0, 0, 1, x0, y0, z1, u0, va, x1, y0, z1, u1, va, x1, y1, z1, u1, vb, x0, y1, z1, u0, vb);
		this.add(t, front, l, 0, 0, -1, x1, y0, z0, u0, va, x0, y0, z0, u1, va, x0, y1, z0, u1, vb, x1, y1, z0, u0, vb);
		this.add(t, side, l, -1, 0, 0, x0, y0, z0, w0, va, x0, y0, z1, w1, va, x0, y1, z1, w1, vb, x0, y1, z0, w0, vb);
		this.add(t, side, l, 1, 0, 0, x1, y0, z1, w0, va, x1, y0, z0, w1, va, x1, y1, z0, w1, vb, x1, y1, z1, w0, vb);
	}

	private void horizontal(Identifier t, float x0, float y, float z0, float x1, float z1, int tint, int shade, int l) {
		float u0 = frac(x0), u1 = u0 + (x1 - x0) / 16.0F;
		float w0 = frac(z0), w1 = w0 + (z1 - z0) / 16.0F;
		this.add(t, mul(shade, tint), l, 0, shade == BOTTOM ? -1 : 1, 0, x0, y, z0, u0, w0, x1, y, z0, u1, w0, x1, y, z1, u1, w1, x0, y, z1, u0, w1);
	}

	/** One solid flat quad facing (nx, ny, nz), given as four corners (x, y, z, u, v each). */
	void add(Identifier texture, int color, int light, float nx, float ny, float nz, float... v) {
		float[] withNormal = java.util.Arrays.copyOf(v, 23);
		withNormal[20] = nx;
		withNormal[21] = ny;
		withNormal[22] = nz;
		this.quads.computeIfAbsent(texture, k -> new ArrayList<>()).add(new Quad(withNormal, color, light));
	}

	/** A see-through flat quad (four corners: x, y, z, u, v each), facing normal (nx, ny, nz). */
	void glass(Identifier texture, int color, int light, float nx, float ny, float nz, float... v) {
		float[] withNormal = java.util.Arrays.copyOf(v, 23);
		withNormal[20] = nx;
		withNormal[21] = ny;
		withNormal[22] = nz;
		this.glass.computeIfAbsent(texture, k -> new ArrayList<>()).add(new Quad(withNormal, color, light));
	}

	/** A see-through box: every face once (the glass render type draws both sides), UVs stretched over each face. */
	void glassBox(Identifier t, float x0, float y0, float z0, float x1, float y1, float z1, int color, int light) {
		this.glass(t, color, light, 0, 0, 1, x0, y0, z1, 0, 1, x1, y0, z1, 1, 1, x1, y1, z1, 1, 0, x0, y1, z1, 0, 0);
		this.glass(t, color, light, 0, 0, -1, x1, y0, z0, 0, 1, x0, y0, z0, 1, 1, x0, y1, z0, 1, 0, x1, y1, z0, 0, 0);
		this.glass(t, color, light, -1, 0, 0, x0, y0, z0, 0, 1, x0, y0, z1, 1, 1, x0, y1, z1, 1, 0, x0, y1, z0, 0, 0);
		this.glass(t, color, light, 1, 0, 0, x1, y0, z1, 0, 1, x1, y0, z0, 1, 1, x1, y1, z0, 1, 0, x1, y1, z1, 0, 0);
		this.glass(t, color, light, 0, 1, 0, x0, y1, z1, 0, 1, x1, y1, z1, 1, 1, x1, y1, z0, 1, 0, x0, y1, z0, 0, 0);
		this.glass(t, color, light, 0, -1, 0, x0, y0, z0, 0, 1, x1, y0, z0, 1, 1, x1, y0, z1, 1, 0, x0, y0, z1, 0, 0);
	}

	void submit(SubmitNodeCollector collector, PoseStack poseStack) {
		for (Map.Entry<Identifier, List<Quad>> entry : this.glass.entrySet()) {
			List<Quad> list = entry.getValue();
			collector.submitCustomGeometry(poseStack, RenderTypes.entityTranslucent(entry.getKey()), (pose, buffer) -> {
				for (Quad q : list) {
					float[] v = q.v();
					for (int i = 0; i < 4; i++) {
						buffer.addVertex(pose, v[i * 5], v[i * 5 + 1], v[i * 5 + 2]).setColor(q.color()).setUv(v[i * 5 + 3], v[i * 5 + 4])
							.setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(q.light()).setNormal(pose, v[20], v[21], v[22]);
					}
				}
			});
		}
		this.glass.clear();
		for (Map.Entry<Identifier, List<Quad>> entry : this.quads.entrySet()) {
			List<Quad> list = entry.getValue();
			// A real solid entity render type, so shader packs treat it as opaque (text is drawn see-through by some).
			collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(entry.getKey()), (pose, buffer) -> {
				for (Quad q : list) {
					// Both windings, so face culling never hides a face whichever way it was wound.
					for (int i = 0; i < 4; i++) {
						vertex(buffer, pose, q, i);
					}
					for (int i = 3; i >= 0; i--) {
						vertex(buffer, pose, q, i);
					}
				}
			});
		}
		this.quads.clear();
	}

	private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, Quad q, int i) {
		float[] v = q.v();
		buffer.addVertex(pose, v[i * 5], v[i * 5 + 1], v[i * 5 + 2]).setColor(q.color()).setUv(v[i * 5 + 3], v[i * 5 + 4])
			.setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(q.light()).setNormal(pose, v[20], v[21], v[22]);
	}

	private static float frac(float px) {
		float f = (px % 16.0F) / 16.0F;
		return f < 0.0F ? f + 1.0F : f;
	}

	static int mul(int a, int b) {
		int r = 0;
		for (int shift = 0; shift < 32; shift += 8) {
			int ca = (a >>> shift) & 0xFF;
			int cb = (b >>> shift) & 0xFF;
			r |= (ca * cb / 255) << shift;
		}
		return r;
	}
}
