package com.blockwatch.client.render;

import com.blockwatch.Blockwatch;
import com.blockwatch.block.SignalJammerBlock;
import com.blockwatch.block.entity.SignalJammerBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The Signal Jammer's lid: swings open (easing out, settling back past upright) and shut (speeding up, with a small
 * bump as it lands), with the terminal glowing on its screen and a scan line rolling down it. The base is a normal
 * block model. Drawn in the laptop's frame: +z towards you (the way it faces), the hinge across the back at z = 4, at the top of the thin deck (y = 0.75).
 */
public class JammerRenderer implements BlockEntityRenderer<SignalJammerBlockEntity, JammerRenderer.State> {
	private static final Identifier BEZEL = Blockwatch.id("textures/block/jammer_bezel.png");
	private static final Identifier BACK = Blockwatch.id("textures/block/jammer_lid_back.png");
	private static final Identifier BODY = Blockwatch.id("textures/block/jammer_body.png");
	private static final Identifier SCREEN = Blockwatch.id("textures/block/jammer_screen.png");
	private static final Identifier GLOW = Blockwatch.id("textures/block/jammer_glow.png");
	private static final int FULL_BRIGHT = 0xF000F0;
	/** Lid angle about the hinge: shut lies flat over the keys, open leans back a little past upright. */
	private static final float SHUT = 90.0F;
	private static final float OPEN = -22.5F;
	private static final float MOVE_TICKS = 11.0F;

	/** What each laptop's lid was last doing, so a change animates instead of snapping. */
	private static final Map<Long, Motion> MOTIONS = new HashMap<>();

	private static final class Motion {
		boolean open;
		double changedAt = Double.NEGATIVE_INFINITY;
	}

	public static class State extends BlockEntityRenderState {
		Direction facing = Direction.NORTH;
		boolean open;
		/** Ticks since the lid last changed. */
		float since = 1000.0F;
		float time;
		boolean cooling;
	}

	private final Boxes boxes = new Boxes();

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(
		SignalJammerBlockEntity jammer, State state, float partialTicks, Vec3 cameraPosition, ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress
	) {
		BlockEntityRenderState.extractBase(jammer, state, breakProgress);
		state.facing = jammer.getBlockState().getValue(HorizontalDirectionalBlock.FACING);
		state.open = jammer.getBlockState().getValue(SignalJammerBlock.OPEN);
		if (jammer.getLevel() == null) {
			return;
		}
		double now = jammer.getLevel().getGameTime() + (double) partialTicks;
		state.time = (float) (now % 100000.0);
		state.cooling = jammer.getLevel().getGameTime() < jammer.cooldownUntil();
		BlockPos pos = jammer.getBlockPos();
		Motion motion = MOTIONS.get(pos.asLong());
		if (motion == null) {
			// First time seen (world load, chunk coming into view): show it settled.
			motion = new Motion();
			motion.open = state.open;
			MOTIONS.put(pos.asLong(), motion);
			if (MOTIONS.size() > 1024) {
				MOTIONS.clear();
				MOTIONS.put(pos.asLong(), motion);
			}
		} else if (motion.open != state.open) {
			motion.open = state.open;
			motion.changedAt = now;
		}
		state.since = (float) Math.min(1000.0, now - motion.changedAt);
	}

	/** 0 = shut, 1 = open, at this point in the move. */
	private static float openness(State state) {
		float p = Mth.clamp(state.since / MOVE_TICKS, 0.0F, 1.0F);
		if (!com.blockwatch.client.anim.Anim.enabled()) {
			p = 1.0F;
		}
		if (state.open) {
			// Ease out with a soft overshoot: it swings back a touch past where it settles.
			float c = 1.4F;
			float q = p - 1.0F;
			return 1.0F + (c + 1.0F) * q * q * q + c * q * q;
		}
		// Shutting: speeds up as it falls, then a little bump as it lands.
		if (p < 0.82F) {
			float q = p / 0.82F;
			return 1.0F - q * q;
		}
		return 0.06F * Mth.sin((p - 0.82F) / 0.18F * Mth.PI);
	}

	@Override
	public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
		poseStack.pushPose();
		poseStack.translate(0.5F, 0.0F, 0.5F);
		poseStack.rotateDegrees(Axis.YP, -state.facing.toYRot());
		poseStack.translate(-0.5F, 0.0F, -0.5F);
		poseStack.scale(1.0F / 16.0F, 1.0F / 16.0F, 1.0F / 16.0F);

		float open = openness(state);
		// Hinge along the back of the deck.
		poseStack.translate(0.0F, 0.75F, 4.0F);
		poseStack.rotateDegrees(Axis.XP, Mth.lerp(open, SHUT, OPEN));
		poseStack.translate(0.0F, -0.75F, -4.0F);

		int light = state.lightCoords;
		// The lid: thin, x 1.5..14.5, up from the hinge to y 9.75, its front (the screen side) at z = 4.
		float x0 = 1.5F, x1 = 14.5F, y0 = 0.75F, y1 = 9.75F, z0 = 3.5F, z1 = 4.0F;
		float u = 13.0F / 16.0F;
		float v = 9.0F / 16.0F;
		// Front: the bezel. Back: stickers.
		this.boxes.add(BEZEL, 0xFFFFFFFF, light, 0, 0, 1, x0, y0, z1, 0, v, x1, y0, z1, u, v, x1, y1, z1, u, 0, x0, y1, z1, 0, 0);
		this.boxes.add(BACK, 0xFFFFFFFF, light, 0, 0, -1, x1, y0, z0, 0, v, x0, y0, z0, u, v, x0, y1, z0, u, 0, x1, y1, z0, 0, 0);
		// Edges, in the body's metal.
		float t = 0.5F / 16.0F;
		this.boxes.add(BODY, 0xFFFFFFFF, light, 0, 1, 0, x0, y1, z1, 0, t, x1, y1, z1, u, t, x1, y1, z0, u, 0, x0, y1, z0, 0, 0);
		this.boxes.add(BODY, 0xFFFFFFFF, light, 0, -1, 0, x0, y0, z0, 0, t, x1, y0, z0, u, t, x1, y0, z1, u, 0, x0, y0, z1, 0, 0);
		this.boxes.add(BODY, 0xFFFFFFFF, light, -1, 0, 0, x0, y0, z0, 0, v, x0, y0, z1, t, v, x0, y1, z1, t, 0, x0, y1, z0, 0, 0);
		this.boxes.add(BODY, 0xFFFFFFFF, light, 1, 0, 0, x1, y0, z1, 0, v, x1, y0, z0, t, v, x1, y1, z0, t, 0, x1, y1, z1, 0, 0);

		// The screen: lit once the lid's up; flickers red while the jammer cools down.
		float lit = Mth.clamp((open - 0.35F) / 0.4F, 0.0F, 1.0F);
		int screenLight = lit > 0.5F ? FULL_BRIGHT : light;
		int tint = 0xFFFFFFFF;
		if (state.cooling) {
			float flicker = 0.5F + 0.5F * Mth.sin(state.time * 0.9F);
			tint = com.blockwatch.client.ui.Theme.mix(0xFFFFFFFF, 0xFFFF7070, 0.35F + 0.4F * flicker);
		}
		int screenColor = com.blockwatch.client.ui.Theme.mix(0xFF101010, tint, lit);
		// Nearly edge to edge: a slim bezel round it.
		float sx0 = 2.0F, sx1 = 14.0F, sy0 = 1.25F, sy1 = 9.25F, sz = 4.02F;
		float su = 12.0F / 16.0F, sv = 8.0F / 16.0F;
		this.boxes.add(SCREEN, screenColor, screenLight, 0, 0, 1, sx0, sy0, sz, 0, sv, sx1, sy0, sz, su, sv, sx1, sy1, sz, su, 0, sx0, sy1, sz, 0, 0);
		this.boxes.submit(collector, poseStack);

		if (lit > 0.5F) {
			// A soft scan line rolling down the screen.
			float band = (state.time % 40.0F) / 40.0F;
			float by1 = sy1 - band * (sy1 - sy0);
			float by0 = Math.max(sy0, by1 - 0.6F);
			int glow = state.cooling ? 0x30FF6060 : 0x2860FFA0;
			this.boxes.glass(GLOW, glow, FULL_BRIGHT, 0, 0, 1, sx0, by0, sz + 0.02F, 0, 1, sx1, by0, sz + 0.02F, 1, 1, sx1, by1, sz + 0.02F, 1, 0, sx0, by1, sz + 0.02F, 0, 0);
			this.boxes.submit(collector, poseStack);
		}
		poseStack.popPose();
	}
}
