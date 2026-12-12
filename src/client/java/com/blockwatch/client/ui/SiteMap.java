package com.blockwatch.client.ui;

import com.blockwatch.client.anim.Anim;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import com.blockwatch.Blockwatch;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

/**
 * A tinted top-down map of the area around a console's cameras, with a small square for each camera. The map is read
 * from the chunks the player has loaded (the cameras are normally at home, so they are), covers every camera plus some
 * padding, and is redrawn from the world every couple of seconds.
 */
public final class SiteMap {
	/** The most cells along the longer side; wider sites sample every few blocks. */
	private static final int MAX_CELLS = 96;
	private static final long REFRESH_MILLIS = 6000L;
	/** Rows scanned per frame, so a rebuild never stalls one frame. */
	private static final int ROWS_PER_FRAME = 6;
	/** Brightness steps: few levels keep the draw calls few (neighbouring cells merge into runs). */
	private static final int LEVELS = 16;
	private static final int BACKDROP = 0xFF05090C;
	private static final int BASE = 0xFF0B141A;

	private final List<BlockPos> cameras = new ArrayList<>();
	private int minX;
	private int minZ;
	private int spanX = 1;
	private int spanZ = 1;
	private int step = 1;
	private int cols;
	private int rows;
	private int[] shade = new int[0];
	/** The rebuild in progress (scanned a few rows per frame), swapped in when finished. */
	private int[] pending = new int[0];
	private int[] pendingAbove = new int[0];
	private int pendingRow = -1;
	private int pendingCols;
	private int pendingRows;
	private int pendingMinX;
	private int pendingMinZ;
	private int pendingStep;
	/** The picture the map is drawn from: one texture instead of thousands of rectangles. */
	private DynamicTexture texture;
	private final Identifier textureId = Blockwatch.id("site_map");
	private int bakedAccent;
	private boolean bakedDirty;
	private String key = "";
	private long builtAt;
	/** Where each camera's square was drawn last, for clicks and hover. */
	private int[] markerX = new int[0];
	private int[] markerY = new int[0];

	/** Work out what area to show (span x span blocks), and rebuild the picture when it changed or is getting old. */
	public void update(Level level, List<BlockPos> list, int span) {
		this.cameras.clear();
		this.cameras.addAll(list);
		if (list.isEmpty()) {
			this.cols = 0;
			this.rows = 0;
			return;
		}
		long sumX = 0;
		long sumZ = 0;
		for (BlockPos pos : list) {
			sumX += pos.getX();
			sumZ += pos.getZ();
		}
		// A fixed square centred on the middle of the cameras; any camera outside it is cropped to the edge.
		int x = (int) Math.round(sumX / (double) list.size()) - span / 2;
		int z = (int) Math.round(sumZ / (double) list.size()) - span / 2;
		int w = span;
		int h = span;

		int newStep = Math.max(1, (Math.max(w, h) + MAX_CELLS - 1) / MAX_CELLS);
		String newKey = x + "," + z + "," + w + "," + h + "," + newStep;
		boolean changed = !newKey.equals(this.key);
		this.minX = x;
		this.minZ = z;
		this.spanX = w;
		this.spanZ = h;
		this.step = newStep;
		this.cols = (w + newStep - 1) / newStep;
		this.rows = (h + newStep - 1) / newStep;
		long now = Util.getMillis();
		if (changed) {
			this.key = newKey;
			this.pendingRow = -1;
			this.shade = new int[0];
			this.startRebuild();
		} else if (this.pendingRow < 0 && now - this.builtAt > REFRESH_MILLIS) {
			this.startRebuild();
		}
		if (this.pendingRow >= 0) {
			this.scanRows(level);
		}
	}

	private void startRebuild() {
		this.pendingCols = this.cols;
		this.pendingRows = this.rows;
		this.pendingMinX = this.minX;
		this.pendingMinZ = this.minZ;
		this.pendingStep = this.step;
		if (this.pending.length != this.cols * this.rows) {
			this.pending = new int[this.cols * this.rows];
		}
		if (this.pendingAbove.length != this.cols) {
			this.pendingAbove = new int[this.cols];
		}
		java.util.Arrays.fill(this.pendingAbove, Integer.MIN_VALUE);
		this.pendingRow = 0;
	}

	public int spanX() {
		return this.spanX;
	}

	public int spanZ() {
		return this.spanZ;
	}

	private void scanRows(Level level) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int[] above = this.pendingAbove;
		int end = Math.min(this.pendingRows, this.pendingRow + ROWS_PER_FRAME);
		for (int r = this.pendingRow; r < end; r++) {
			for (int c = 0; c < this.pendingCols; c++) {
				int x = this.pendingMinX + c * this.pendingStep + this.pendingStep / 2;
				int z = this.pendingMinZ + r * this.pendingStep + this.pendingStep / 2;
				int index = r * this.pendingCols + c;
				pos.set(x, 0, z);
				if (!level.hasChunkAt(pos)) {
					this.pending[index] = -1;
					above[c] = Integer.MIN_VALUE;
					continue;
				}
				int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
				MapColor color = MapColor.NONE;
				// Glass and the like have no map colour: look through to what's under them.
				for (int k = 1; k <= 12; k++) {
					pos.set(x, top - k, z);
					BlockState state = level.getBlockState(pos);
					color = state.getMapColor(level, pos);
					if (color != MapColor.NONE) {
						break;
					}
				}
				float v = color == MapColor.NONE ? 0.0F : luminance(color.col);
				// Lit from the north-west like a vanilla map: higher than the cell above is lighter, lower is darker.
				if (above[c] != Integer.MIN_VALUE) {
					v *= Mth.clamp(1.0F + (top - above[c]) * 0.12F, 0.7F, 1.3F);
				}
				above[c] = top;
				v = Mth.clamp(0.25F + 0.75F * v, 0.0F, 1.0F);
				this.pending[index] = Math.round(v * (LEVELS - 1));
			}
		}
		this.pendingRow = end;
		if (end >= this.pendingRows) {
			// Finished: this scan becomes the picture (it may have been started for a since-changed area, so only
			// take it if it still matches).
			this.pendingRow = -1;
			this.builtAt = Util.getMillis();
			if (this.pendingMinX == this.minX && this.pendingMinZ == this.minZ && this.pendingCols == this.cols && this.pendingRows == this.rows && this.pendingStep == this.step) {
				int[] done = this.pending;
				this.pending = this.shade.length == done.length ? this.shade : new int[0];
				this.shade = done;
				this.bakedDirty = true;
			}
		}
	}

	/** Paints the brightness grid into the texture (one pixel per cell) when it or the theme colour changed. */
	private void bake(int accent) {
		if (this.cols == 0 || this.shade.length != this.cols * this.rows) {
			return;
		}
		if (this.texture == null || this.texture.getPixels().getWidth() != this.cols || this.texture.getPixels().getHeight() != this.rows) {
			this.closeTexture();
			this.texture = new DynamicTexture(() -> "blockwatch site map", this.cols, this.rows, false);
			Minecraft.getInstance().getTextureManager().register(this.textureId, this.texture);
			this.bakedDirty = true;
		}
		if (!this.bakedDirty && accent == this.bakedAccent) {
			return;
		}
		int[] lut = new int[LEVELS];
		for (int i = 0; i < LEVELS; i++) {
			lut[i] = Theme.mix(BASE, accent, 0.12F + 0.62F * i / (LEVELS - 1));
		}
		NativeImage image = this.texture.getPixels();
		for (int r = 0; r < this.rows; r++) {
			for (int c = 0; c < this.cols; c++) {
				int v = this.shade[r * this.cols + c];
				image.setPixel(c, r, v < 0 ? BACKDROP : 0xFF000000 | lut[v]);
			}
		}
		this.texture.upload();
		this.bakedAccent = accent;
		this.bakedDirty = false;
	}

	private void closeTexture() {
		if (this.texture != null) {
			Minecraft.getInstance().getTextureManager().release(this.textureId);
			this.texture = null;
		}
	}

	/** Frees the texture; call when the console closes. */
	public void close() {
		this.closeTexture();
	}

	private static float luminance(int rgb) {
		float r = ((rgb >> 16) & 0xFF) / 255.0F;
		float g = ((rgb >> 8) & 0xFF) / 255.0F;
		float b = (rgb & 0xFF) / 255.0F;
		return 0.299F * r + 0.587F * g + 0.114F * b;
	}

	/**
	 * Draws the map and its camera squares into the rectangle, as large as fits without stretching. appear (0..1) runs
	 * the scan-in. states: 0 normal, 1 motion alarm, 2 no signal.
	 */
	public void draw(GuiGraphicsExtractor graphics, Font font, int x0, int y0, int x1, int y1, float appear, int selected, int[] states, boolean labels) {
		int n = this.cameras.size();
		if (this.markerX.length != n) {
			this.markerX = new int[n];
			this.markerY = new int[n];
		}
		java.util.Arrays.fill(this.markerX, Integer.MIN_VALUE);
		if (this.cols == 0 || !Anim.visible(appear)) {
			return;
		}
		int accent = Theme.accent();
		float scale = Math.min((x1 - x0) / (float) this.spanX, (y1 - y0) / (float) this.spanZ);
		float ox = x0 + ((x1 - x0) - this.spanX * scale) / 2.0F;
		float oy = y0 + ((y1 - y0) - this.spanZ * scale) / 2.0F;
		int mx0 = Math.round(ox);
		int my0 = Math.round(oy);
		int mx1 = Math.round(ox + this.spanX * scale);
		int my1 = Math.round(oy + this.spanZ * scale);
		graphics.fill(mx0, my0, mx1, my1, Anim.alpha(BACKDROP, appear));

		float cell = scale * this.step;
		int shownRows = Math.round(this.rows * Anim.easeOut(Anim.phase(appear, 0.0F, 0.8F)));
		int reveal = Math.min(my1, Math.round(oy + shownRows * cell));
		this.bake(accent);
		if (this.texture != null && shownRows > 0) {
			// One textured quad for the whole map (revealed top-down while it scans in), instead of a rectangle per run.
			float v1 = shownRows / (float) this.rows;
			graphics.blit(this.textureId, mx0, my0, mx1, reveal, 0.0F, 1.0F, 0.0F, v1);
			if (appear < 1.0F) {
				graphics.fill(mx0, my0, mx1, reveal, Anim.alpha(BACKDROP, 1.0F - appear));
			}
		}
		// Faint chunk lines, when they are far enough apart to read.
		if (scale * 16.0F >= 6.0F) {
			int line = Anim.alpha(accent, 0.12F * appear);
			for (int gx = Math.floorDiv(this.minX + 15, 16) * 16; gx < this.minX + this.spanX; gx += 16) {
				int lx = Math.round(ox + (gx - this.minX) * scale);
				graphics.fill(lx, my0, lx + 1, reveal, line);
			}
			for (int gz = Math.floorDiv(this.minZ + 15, 16) * 16; gz < this.minZ + this.spanZ; gz += 16) {
				int ly = Math.round(oy + (gz - this.minZ) * scale);
				if (ly < reveal) {
					graphics.fill(mx0, ly, mx1, ly + 1, line);
				}
			}
		}
		// A bright scan line at the edge of what has been drawn so far.
		if (appear < 1.0F && shownRows < this.rows) {
			graphics.fill(mx0, reveal, mx1, reveal + 1, Anim.alpha(Theme.soft(), 0.9F));
		}
		graphics.fill(mx0 - 1, my0 - 1, mx1 + 1, my0, Anim.alpha(Theme.PANEL_EDGE, appear));
		graphics.fill(mx0 - 1, my1, mx1 + 1, my1 + 1, Anim.alpha(Theme.PANEL_EDGE, appear));
		graphics.fill(mx0 - 1, my0, mx0, my1, Anim.alpha(Theme.PANEL_EDGE, appear));
		graphics.fill(mx1, my0, mx1 + 1, my1, Anim.alpha(Theme.PANEL_EDGE, appear));

		// Cameras: the selected one last, so it sits on top.
		for (int pass = 0; pass < 2; pass++) {
			for (int i = 0; i < n; i++) {
				if ((i == selected) != (pass == 1)) {
					continue;
				}
				BlockPos pos = this.cameras.get(i);
				int cx = Mth.clamp(Math.round(ox + (pos.getX() - this.minX + 0.5F) * scale), mx0, mx1);
				int cy = Mth.clamp(Math.round(oy + (pos.getZ() - this.minZ + 0.5F) * scale), my0, my1);
				this.markerX[i] = cx;
				this.markerY[i] = cy;
				float pop = Anim.phase(appear, 0.35F + i * 0.05F, 0.75F + i * 0.05F);
				if (!Anim.visible(pop)) {
					continue;
				}
				boolean outside = pos.getX() < this.minX || pos.getX() >= this.minX + this.spanX || pos.getZ() < this.minZ || pos.getZ() >= this.minZ + this.spanZ;
				this.drawMarker(graphics, font, i, cx, cy, pop, i == selected, i < states.length ? states[i] : 0, labels, mx1, outside);
			}
		}
	}

	private void drawMarker(GuiGraphicsExtractor graphics, Font font, int index, int cx, int cy, float pop, boolean selected, int state, boolean label, int right, boolean outside) {
		float pulse = 0.5F + 0.5F * Mth.sin(Util.getMillis() / 1000.0F * Mth.TWO_PI * 1.5F);
		int half = selected ? 3 : 2;
		int color = state == 1 ? Theme.mix(0xFF601010, Theme.ALARM, pulse)
			: state == 2 ? 0xFF52616C
			: selected ? 0xFFFFFFFF : Theme.soft();
		graphics.fill(cx - half - 1, cy - half - 1, cx + half + 2, cy + half + 2, Anim.alpha(0xFF000000, pop));
		graphics.fill(cx - half, cy - half, cx + half + 1, cy + half + 1, Anim.alpha(color, pop));
		if (outside) {
			// Off the map: a hollow square on the nearest edge.
			graphics.fill(cx - half + 1, cy - half + 1, cx + half, cy + half, Anim.alpha(0xFF000000, pop));
		}
		if (selected) {
			int ring = half + 4;
			int c = Anim.alpha(Theme.accent(), pop * (0.55F + 0.45F * pulse));
			graphics.fill(cx - ring, cy - ring, cx + ring + 1, cy - ring + 1, c);
			graphics.fill(cx - ring, cy + ring, cx + ring + 1, cy + ring + 1, c);
			graphics.fill(cx - ring, cy - ring, cx - ring + 1, cy + ring + 1, c);
			graphics.fill(cx + ring, cy - ring, cx + ring + 1, cy + ring + 1, c);
		}
		if (label) {
			String text = Integer.toString(index + 1);
			int w = font.width(text);
			int tx = cx + half + 4 + w > right ? cx - half - 3 - w : cx + half + 3;
			graphics.text(font, text, tx, cy - half - 9, Anim.alpha(selected ? 0xFFFFFFFF : Theme.soft(), pop), true);
		}
	}

	/** The camera whose square is under the point (as last drawn), or -1. */
	public int markerAt(double x, double y) {
		int best = -1;
		double bestDistance = 8.0 * 8.0;
		for (int i = 0; i < this.markerX.length; i++) {
			if (this.markerX[i] == Integer.MIN_VALUE) {
				continue;
			}
			double dx = x - this.markerX[i];
			double dy = y - this.markerY[i];
			double d = dx * dx + dy * dy;
			if (d <= bestDistance) {
				best = i;
				bestDistance = d;
			}
		}
		return best;
	}
}
