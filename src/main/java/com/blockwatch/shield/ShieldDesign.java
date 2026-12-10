package com.blockwatch.shield;

/**
 * A look for blast shields. Each design is its own block (so they're crafted, placed and picked separately) but
 * shares all the behaviour; only shields of the same design join into one wide shutter. To add a design: add an
 * entry here, register a block for it in ModBlocks, and add its textures under textures/entity/blast_shield/.
 */
public enum ShieldDesign {
	/** Heavy riveted steel slats with a hazard-striped bottom bar; the whole shutter falls as one. */
	STEEL("steel", 30, 50, 4, 4, false, 0),
	/** Sentinel: a staggered shutter of half-block armoured panels, each sliding out from under the last. */
	SENTINEL("sentinel", 6, 8, 3, 12, true, 4);

	public final String id;
	/** How long a full close and a full open take, in ticks. */
	public final int closeTicks;
	public final int openTicks;
	/** Shutter thickness and the height of each slat, in pixels. */
	public final int thickness;
	public final int slatHeight;

	/** Panels drop one after another (one per block) instead of the whole shutter at once. */
	public final boolean segmented;
	/** Extra ticks per block of drop (segmented designs take longer for taller openings). For segmented designs,
	 * slatHeight is roughly each panel's height in pixels; panels are sized to fill the drop exactly. */
	public final int perPanelTicks;

	/** How much cutting or blast a closed column takes before it's breached. */
	public int health() {
		return this == SENTINEL ? 260 : 160;
	}

	ShieldDesign(String id, int closeTicks, int openTicks, int thickness, int slatHeight, boolean segmented, int perPanelTicks) {
		this.id = id;
		this.closeTicks = closeTicks;
		this.openTicks = openTicks;
		this.thickness = thickness;
		this.slatHeight = slatHeight;
		this.segmented = segmented;
		this.perPanelTicks = perPanelTicks;
	}

	// ---- Segmented timing (shared by the server's events and the renderer) ----
	// Panels are numbered from the top (0). Panel 0 slides down out of the block above into the top block of the
	// opening; then panel 1 slides out from under it into the next block, and so on, like a staggered shutter.

	/** How long one panel's slide is, and how far apart panels set off, in the same units (a little overlap). */
	private static final float SLIDE = 1.0F;
	private static final float GAP = 0.8F;
	/** Where in its slide a panel counts as locked in (it settles after). */
	public static final float PANEL_LOCK = 0.9F;

	/** {start, end} of panel k's slide (0 = top panel) within the shutter's 0..1 progress, for n panels. */
	public static float[] panelWindow(int k, int n) {
		if (n <= 1) {
			return new float[] {0.0F, 1.0F};
		}
		float total = GAP * (n - 1) + SLIDE;
		return new float[] {k * GAP / total, (k * GAP + SLIDE) / total};
	}

	/** A panel's own progress (0 = tucked away above, 1 = home) at the shutter's progress p. */
	public static float panelProgress(int k, int n, float p) {
		float[] w = panelWindow(k, n);
		return Math.max(0.0F, Math.min(1.0F, (p - w[0]) / (w[1] - w[0])));
	}

	/** How far a panel has slid (0..1): quick at first, easing firmly into place with no overshoot. */
	public static float panelSlide(float local) {
		if (local <= 0.0F || local >= 1.0F) {
			return Math.max(0.0F, Math.min(1.0F, local));
		}
		float x = 1.0F - local;
		return 1.0F - x * x * x;
	}

	/** How many panels a segmented shutter has for a drop of this many blocks (about slatHeight pixels each). */
	public int panels(int drop) {
		return Math.max(1, Math.round(Math.max(1, drop) * 16.0F / this.slatHeight));
	}

	/** Each panel's exact height in pixels, so they fill the drop with no gap. */
	public float panelHeight(int drop) {
		return Math.max(1, drop) * 16.0F / this.panels(drop);
	}

	/** The shutter's progress at which panel k locks in. */
	public static float panelLocksAt(int k, int n) {
		float[] w = panelWindow(k, n);
		return w[0] + (w[1] - w[0]) * PANEL_LOCK;
	}
}
