package com.blockwatch.client.render;

import com.blockwatch.Blockwatch;
import com.blockwatch.shield.BlastShieldEntity;
import com.blockwatch.shield.ShieldDesign;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * Draws a blast shield's shutter as a real 3D panel (steel plate, raised slats, a thick hazard-striped bottom bar),
 * coming down out of the block above the opening. Up, it's hidden. Drawn in the top block's frame: x across
 * (0..16), y up from that block's bottom, z out from the wall side.
 */
public class BlastShieldRenderer extends EntityRenderer<BlastShieldEntity, BlastShieldRenderer.State> {
	public static class State extends EntityRenderState {
		Direction facing = Direction.NORTH;
		ShieldDesign design = ShieldDesign.STEEL;
		float progress;
		int drop;
		int railDrop;
		int inner;
		/** Show the shutter's bottom lip even when it's up, so you can find it (holding a linker or a shield). */
		boolean showLip;
		final int[] lights = new int[BlastShieldEntity.MAX_DROP + 1];
		/** Closing (or closed) rather than opening, and how long the current move takes: for the Sentinel's lights. */
		boolean closing;
		int duration;
		/** Ticks since the current move finished (negative while moving): the Sentinel's lights come on after. */
		float sinceDone;
		/** Where this shield sits in its joined row (0 = the end on the renderer's -x side) and how wide the row is. */
		int groupIndex;
		int groupWidth = 1;
		/** Where the shutter runs across, in pixels: 0..16 alone, trimmed or reaching over where it meets a corner. */
		float x0;
		float x1 = 16.0F;
		boolean cornerLeft;
		boolean cornerRight;
		/** This shield draws the corner pillar (the one whose corner is on its +x side), and where across it goes. */
		boolean pillar;
		float pillarX0;
		float pillarX1;
		/** 0..1 towards being breached: cracks show on the face. */
		float damage;
		/** Picks crack variants per shield, so a row isn't one pattern repeated. */
		int variantSeed;
	}

	/** A design's texture by part name: textures/entity/blast_shield/<design>_<part>.png. */
	private static final java.util.Map<String, Identifier> PARTS = new java.util.HashMap<>();

	private static Identifier part(ShieldDesign design, String name) {
		return PARTS.computeIfAbsent(design.id + "_" + name, key -> Blockwatch.id("textures/entity/blast_shield/" + key + ".png"));
	}

	private static final int FULL_BRIGHT = 0xF000F0;

	private record Textures(Identifier plate, Identifier rib, Identifier hazard) {
		static Textures of(ShieldDesign design) {
			String base = "textures/entity/blast_shield/" + design.id + "_";
			return new Textures(Blockwatch.id(base + "plate.png"), Blockwatch.id(base + "rib.png"), Blockwatch.id(base + "hazard.png"));
		}
	}

	private static final java.util.Map<ShieldDesign, Textures> TEXTURES = new java.util.EnumMap<>(ShieldDesign.class);
	/** Height of the bottom bar, in pixels. */
	private static final float BAR = 3.0F;
	private final Boxes boxes = new Boxes();
	/** Details are cut to the shutter's run across (it's shorter where it meets a corner). */
	private float clipX0;
	private float clipX1 = 16.0F;

	public BlastShieldRenderer(EntityRendererProvider.Context context) {
		super(context);
		this.shadowRadius = 0.0F;
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(BlastShieldEntity shield, State state, float partialTicks) {
		super.extractRenderState(shield, state, partialTicks);
		Level level = shield.level();
		state.facing = shield.facing();
		state.design = shield.design();
		state.progress = Mth.clamp(shield.progress(level.getGameTime() + (double) partialTicks), 0.0F, 1.0F);
		int[] measured = shield.measure();
		state.railDrop = measured[0];
		// While it's down (or moving) it keeps the size it set off with; up, it follows the opening as it is now.
		state.drop = state.progress > 0.0F ? shield.drop() : measured[0];
		state.inner = shield.inner();
		state.closing = shield.isClosing();
		state.duration = Math.max(1, shield.duration());
		state.sinceDone = (float) (level.getGameTime() + (double) partialTicks - shield.moveEnd());
		if (state.design.segmented) {
			// -x in the renderer's frame is the facing's clockwise side.
			int before = 0;
			BlockPos cursor = shield.top();
			while (before < BlastShieldEntity.GROUP_MAX
				&& BlastShieldEntity.at(level, cursor.relative(state.facing.getClockWise()), state.facing, state.design) != null) {
				cursor = cursor.relative(state.facing.getClockWise());
				before++;
			}
			int after = 0;
			cursor = shield.top();
			while (after < BlastShieldEntity.GROUP_MAX
				&& BlastShieldEntity.at(level, cursor.relative(state.facing.getCounterClockWise()), state.facing, state.design) != null) {
				cursor = cursor.relative(state.facing.getCounterClockWise());
				after++;
			}
			state.groupIndex = before;
			state.groupWidth = before + 1 + after;
		}
		// Corners: +x is the facing's counter-clockwise side, -x its clockwise side.
		BlastShieldEntity.Corner right = shield.corner(state.facing.getCounterClockWise());
		BlastShieldEntity.Corner left = shield.corner(state.facing.getClockWise());
		state.cornerRight = right != null;
		state.cornerLeft = left != null;
		state.x1 = right != null ? right.end() : 16.0F;
		state.x0 = left != null ? 16.0F - left.end() : 0.0F;
		state.pillar = right != null;
		if (right != null) {
			state.pillarX0 = right.end();
			state.pillarX1 = right.end() + right.partner().design().thickness;
		}
		state.damage = shield.damageFraction();
		state.variantSeed = shield.top().getX() * 7 + shield.top().getZ() * 13;
		BlockPos top = shield.top();
		net.minecraft.world.entity.player.Player player = net.minecraft.client.Minecraft.getInstance().player;
		state.showLip = player != null && (holdsTool(player.getMainHandItem()) || holdsTool(player.getOffhandItem()));
		int cells = Math.max(1, Math.max(state.drop, state.railDrop));
		for (int i = 0; i < cells && i < state.lights.length; i++) {
			state.lights[i] = LightCoordsUtil.getLightCoords(level, top.below(i));
		}
	}

	private static boolean holdsTool(net.minecraft.world.item.ItemStack stack) {
		return stack.getItem() instanceof com.blockwatch.item.CameraLinkerItem || stack.getItem() instanceof com.blockwatch.item.BlastShieldItem;
	}

	/**
	 * The Sentinel: a staggered shutter. Panel 0 slides down out of the block above into the top of the opening;
	 * then panel 1 slides out from under it, and so on to the sill (half-block panels). Panels are full width and
	 * flush, so they join with no gaps (across a row too). Once they're all in, a small red light at each outer end of
	 * every panel comes on, from the top down. Opening runs it backwards: the lights go out and the panels slide up.
	 * Rows of 1, 2, 3 and 4+ shields each get their own face pattern.
	 */
	private void submitSentinel(State state, Boxes.Light light, float z0) {
		ShieldDesign d = state.design;
		int n = d.panels(Math.max(1, state.drop));
		float h = d.panelHeight(Math.max(1, state.drop));
		Identifier plate = part(d, "plate");
		Identifier edge = part(d, "edge");
		Identifier vent = part(d, "vent");
		Identifier lamp = part(d, "light");
		Identifier warn = part(d, "warn");
		Boxes.Light bright = y -> FULL_BRIGHT;
		float face = z0 + d.thickness - 0.5F;
		// Where the panel above currently ends; a panel is hidden above that (it slides out from under it).
		float clipTop = 16.0F;
		float lowest = 16.0F;
		for (int k = 0; k < n; k++) {
			float local = ShieldDesign.panelProgress(k, n, state.progress);
			float rest = 16.0F - h * (k + 1);
			float bottom;
			if (local <= 0.0F) {
				if (!(state.showLip && k == 0)) {
					break;
				}
				// Up, but you're holding a linker or shield: show the top panel's lip so you can find it.
				bottom = 14.5F;
			} else {
				bottom = rest + h * (1.0F - ShieldDesign.panelSlide(local));
			}
			float top = Math.min(clipTop, bottom + h);
			// The next panel slides out from under this one: it's hidden above this panel's bottom edge.
			clipTop = bottom;
			if (top - bottom < 0.05F) {
				continue;
			}
			lowest = Math.min(lowest, bottom);
			// Side lights: off while moving; once everything is home they come on top-down, each with a flash.
			float glow = 0.0F;
			if (state.closing && state.sinceDone >= k) {
				float flash = Math.max(0.0F, 1.0F - (state.sinceDone - k) / 5.0F);
				glow = 0.75F + 0.25F * flash;
			}
			int red = com.blockwatch.client.ui.Theme.mix(0xFF240505, 0xFFFF2424, glow);
			Boxes.Light lampLight = glow > 0.3F ? bright : light;

			// The panel: one solid slab, full width, so neighbours meet flush.
			this.boxes.box(plate, state.x0, bottom, z0, state.x1, top, face, bottom, 0xFFFFFFFF, light);
			// A lip along its bottom edge that sticks out a little.
			this.detail(edge, state.x0, 0.0F, state.x1, 1.0F, bottom, bottom, top, face, face + 0.5F, 0xFFFFFFFF, light);
			// Small red lights at the row's outer ends, just above the lip.
			float ly = Math.min(h - 1.0F, 2.0F);
			if (state.groupIndex == 0 && !state.cornerLeft) {
				this.detail(lamp, 1.0F, ly, 2.5F, ly + 1.0F, bottom, bottom, top, face, face + 0.3F, red, lampLight);
			}
			if (state.groupIndex == state.groupWidth - 1 && !state.cornerRight) {
				this.detail(lamp, 13.5F, ly, 15.0F, ly + 1.0F, bottom, bottom, top, face, face + 0.3F, red, lampLight);
			}
			this.sentinelFace(state, h, bottom, bottom, top, face, edge, vent, warn, light);
			if (state.pillar) {
				// The corner post: a block of the same panel, wrapped round the corner, with its own small light.
				// Clear of every face of both shutters (lips stand 0.5 px proud), so nothing flickers.
				float px0 = state.pillarX0 - 0.3F;
				float px1 = state.pillarX1 + 0.8F;
				this.boxes.box(edge, px0, bottom + 0.02F, z0 - 0.3F, px1, top, face + 0.8F, bottom, 0xFFFFFFFF, light);
				float mid = (state.pillarX0 + state.pillarX1) / 2.0F;
				float lo = Math.max(bottom, bottom + ly);
				float hi = Math.min(top, bottom + ly + 1.0F);
				if (hi > lo) {
					this.boxes.box(lamp, mid - 0.75F, lo, face + 0.8F, mid + 0.75F, hi, face + 1.1F, bottom, red, lampLight);
				}
			}
		}
		this.cracks(state, lowest, 16.0F, face + 0.55F, light);
	}

	/** The raised face pattern of one panel, by row width (no lights). Cut to the visible part (y0..y1). */
	private void sentinelFace(State state, float h, float b, float y0, float y1, float face, Identifier edge, Identifier vent, Identifier warn,
		Boxes.Light light) {
		int w = state.groupWidth;
		int i = state.groupIndex;
		float raised = face + 0.4F;
		int white = 0xFFFFFFFF;
		float mid = h / 2.0F + 0.5F;
		if (w == 1) {
			// Single: one short vent in the middle of each panel.
			this.detail(vent, 5.0F, mid - 0.5F, 11.0F, mid + 0.5F, b, y0, y1, face, face + 0.1F, white, light);
		} else if (w == 2) {
			// Double: a vertical rib where the pair meets, vents set towards it.
			boolean left = i == 0;
			this.detail(edge, left ? 15.0F : 0.0F, 1.0F, left ? 16.0F : 1.0F, h, b, y0, y1, face, raised, white, light);
			this.detail(vent, left ? 9.0F : 3.0F, mid - 0.5F, left ? 13.0F : 7.0F, mid + 0.5F, b, y0, y1, face, face + 0.1F, white, light);
		} else if (w == 3) {
			if (i == 1) {
				// Triple: the middle panel carries a raised plate.
				this.detail(edge, 3.0F, 2.2F, 13.0F, h - 0.6F, b, y0, y1, face, raised, white, light);
			} else {
				this.detail(vent, 3.0F, mid - 0.5F, 13.0F, mid + 0.5F, b, y0, y1, face, face + 0.1F, white, light);
			}
		} else {
			// Wide (4+): a bulkhead. Ribs at every join, warning plates in the middle.
			if (i > 0) {
				this.detail(edge, 0.0F, 1.0F, 0.75F, h, b, y0, y1, face, raised, white, light);
			}
			if (i < w - 1) {
				this.detail(edge, 15.25F, 1.0F, 16.0F, h, b, y0, y1, face, raised, white, light);
			}
			boolean middle = w % 2 == 1 ? i == w / 2 : i == w / 2 - 1 || i == w / 2;
			if (middle) {
				this.detail(warn, 3.0F, 2.4F, 13.0F, h - 0.8F, b, y0, y1, face, face + 0.2F, white, light);
			} else {
				this.detail(vent, 4.0F, mid - 0.5F, 12.0F, mid + 0.5F, b, y0, y1, face, face + 0.1F, white, light);
			}
		}
	}

	/** Damage overlays: five stages, each adding to the last, in two variants so neighbouring blocks don't match. */
	private static final Identifier[][] CRACKS = new Identifier[5][2];

	/** Cracks over the shutter's face from y0 to y1, one tile per block, worse as it takes damage. */
	private void cracks(State state, float y0, float y1, float z, Boxes.Light light) {
		if (state.damage < 0.08F || y1 - y0 < 0.1F) {
			return;
		}
		int stages = Math.min(CRACKS.length, 1 + (int) (state.damage * CRACKS.length));
		for (int i = 0; i < stages; i++) {
			for (int v = 0; v < 2; v++) {
				if (CRACKS[i][v] == null) {
					CRACKS[i][v] = Blockwatch.id("textures/entity/blast_shield/crack_" + i + "_" + v + ".png");
				}
			}
		}
		float xs = (float) Math.floor(state.x0 / 16.0F) * 16.0F;
		for (float cx = xs; cx < state.x1; cx += 16.0F) {
			for (float cy = 16.0F; cy > y0; cy -= 16.0F) {
				float a0 = Math.max(state.x0, cx), a1 = Math.min(state.x1, cx + 16.0F);
				float b0 = Math.max(y0, cy - 16.0F), b1 = Math.min(y1, cy);
				if (a1 - a0 < 0.05F || b1 - b0 < 0.05F) {
					continue;
				}
				float u0 = (a0 - cx) / 16.0F, u1 = (a1 - cx) / 16.0F;
				float v0 = (cy - b1) / 16.0F, v1 = (cy - b0) / 16.0F;
				int l = light.at((b0 + b1) / 2.0F);
				int v = Math.floorMod((int) (cx / 16.0F) * 31 + (int) Math.floor(cy / 16.0F) * 17 + state.variantSeed, 2);
				for (int i = 0; i < stages; i++) {
					// Each stage a hair further out so they don't flicker against each other.
					float zz = z + 0.01F * i;
					this.boxes.glass(CRACKS[i][v], 0xFFFFFFFF, l, 0, 0, 1, a0, b0, zz, u0, v1, a1, b0, zz, u1, v1, a1, b1, zz, u1, v0, a0, b1, zz, u0, v0);
				}
			}
		}
	}

	/** A box at heights ya..yb above a panel's bottom b, cut to the visible y0..y1. */
	private void detail(Identifier texture, float x0, float ya, float x1, float yb, float b, float y0, float y1, float za, float zb, int color, Boxes.Light light) {
		float lo = Math.max(y0, b + ya);
		float hi = Math.min(y1, b + yb);
		x0 = Math.max(x0, this.clipX0);
		x1 = Math.min(x1, this.clipX1);
		if (hi - lo > 0.01F && x1 - x0 > 0.01F) {
			this.boxes.box(texture, x0, lo, za, x1, hi, zb, b, color, light);
		}
	}

	/** The shutter hangs well below the housing: cull by the whole column, not just the housing. */
	@Override
	protected AABB getBoundingBoxForCulling(BlastShieldEntity shield, float partialTicks) {
		// Wider by a block each way: at an inside corner it reaches over into the next cell.
		return shield.columnBox().inflate(1.0, 0.0, 1.0);
	}

	@Override
	public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
		Textures tex = TEXTURES.computeIfAbsent(state.design, Textures::of);
		poseStack.pushPose();
		// The entity sits at the top block's centre (bottom face).
		poseStack.rotateDegrees(Axis.YP, -state.facing.toYRot());
		poseStack.translate(-0.5F, 0.0F, -0.5F);
		poseStack.scale(1.0F / 16.0F, 1.0F / 16.0F, 1.0F / 16.0F);

		int[] lights = state.lights;
		Boxes.Light light = y -> lights[Mth.clamp((int) Math.floor((16.0F - y) / 16.0F), 0, lights.length - 1)];
		float z0 = state.inner;
		float z1 = z0 + state.design.thickness;
		this.clipX0 = state.x0;
		this.clipX1 = state.x1;
		if (state.design.segmented) {
			this.submitSentinel(state, light, z0);
			this.boxes.submit(collector, poseStack);
			poseStack.popPose();
			return;
		}
		// The shutter comes down out of the block above the opening and goes back up into it, so there's nothing to
		// see while it's up (just its bottom lip while you hold a linker or a shield, to find it).
		float hangFrom = 16.0F;
		float floor = 16.0F - Math.max(1, state.drop) * 16.0F;
		float full = hangFrom - floor;
		float length = state.drop <= 0 ? 0.0F : full * state.progress;
		if (state.showLip && state.drop > 0) {
			length = Math.max(length, BAR);
		}
		if (length > 0.05F) {
			float bottom = hangFrom - length;
			float slat = state.design.slatHeight;
			float x0 = state.x0;
			float x1 = state.x1;
			this.boxes.box(tex.plate(), x0, Math.min(hangFrom, bottom + BAR), z0, x1, hangFrom, z0 + 2.5F, bottom, 0xFFFFFFFF, light);
			for (float y = bottom + BAR + 0.75F; y < hangFrom; y += slat) {
				float y1 = Math.min(hangFrom, y + slat - 1.5F);
				if (y1 > y) {
					this.boxes.box(tex.rib(), x0, y, z0 + 2.5F, x1, y1, z0 + 3.5F, bottom, 0xFFFFFFFF, light);
				}
			}
			this.boxes.box(tex.hazard(), x0, bottom, z0, x1, Math.min(hangFrom, bottom + BAR), z1 + 0.5F, bottom, 0xFFFFFFFF, light);
			this.cracks(state, bottom, hangFrom, z1 + 0.55F, light);
			if (state.pillar) {
				// The corner post: a solid ribbed column wrapped round the corner, with the hazard band at its foot.
				// Sized so none of its faces lie in the same plane as either shutter's (that flickers): the outer sides
				// clear both shutters' hazard bars, which stand 0.5 px proud of the plate.
				float px0 = state.pillarX0 - 0.3F;
				float px1 = state.pillarX1 + 0.8F;
				float footTop = Math.min(hangFrom, bottom + BAR);
				if (hangFrom > footTop) {
					this.boxes.box(tex.rib(), px0, footTop, z0 - 0.3F, px1, hangFrom - 0.02F, z1 + 0.8F, bottom, 0xFFFFFFFF, light);
				}
				this.boxes.box(tex.hazard(), px0 - 0.2F, bottom + 0.02F, z0 - 0.5F, px1 + 0.2F, footTop + 0.1F, z1 + 1.0F, bottom, 0xFFFFFFFF, light);
			}
		}
		this.boxes.submit(collector, poseStack);
		poseStack.popPose();
	}
}
