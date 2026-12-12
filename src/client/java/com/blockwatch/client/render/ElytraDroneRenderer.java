package com.blockwatch.client.render;

import com.blockwatch.Blockwatch;
import com.blockwatch.redeploy.ElytraDroneEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;

/**
 * Draws the rescue elytra as a small machine: a spine with a glowing thruster, and two swept wings that start folded
 * back while it climbs out of the launcher and spread as it turns for the player. Once it has caught them it isn't
 * drawn at all: the elytra on their back is the one they're wearing. Drawn in pixels, nose towards +z.
 */
public class ElytraDroneRenderer extends EntityRenderer<ElytraDroneEntity, ElytraDroneRenderer.State> {
	public static class State extends EntityRenderState {
		float yaw;
		float pitch;
		int phase;
		float age;
		int light;
	}

	private static final Identifier WING = Blockwatch.id("textures/entity/elytra_drone/wing.png");
	private static final Identifier BODY = Blockwatch.id("textures/entity/elytra_drone/body.png");
	private static final Identifier GLOW = Blockwatch.id("textures/entity/elytra_drone/glow.png");
	private static final int FULL_BRIGHT = 0xF000F0;
	private final Boxes boxes = new Boxes();

	public ElytraDroneRenderer(EntityRendererProvider.Context context) {
		super(context);
		this.shadowRadius = 0.0F;
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(ElytraDroneEntity drone, State state, float partialTicks) {
		super.extractRenderState(drone, state, partialTicks);
		state.yaw = Mth.rotLerp(partialTicks, drone.yRotO, drone.getYRot());
		state.pitch = Mth.lerp(partialTicks, drone.xRotO, drone.getXRot());
		state.phase = drone.phase();
		state.age = drone.tickCount + partialTicks;
		state.light = LightCoordsUtil.getLightCoords(drone.level(), drone.blockPosition());
	}

	@Override
	public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
		if (state.phase == ElytraDroneEntity.PHASE_CARRY) {
			// The elytra is on their back now; nothing left to draw.
			return;
		}
		// Wings start folded and open as it leaves the launcher.
		float spread = state.phase == ElytraDroneEntity.PHASE_LAUNCH ? Mth.clamp(state.age / 16.0F, 0.0F, 0.5F) : 1.0F;
		float fold = (1.0F - spread) * 75.0F;
		// Slight flutter once they're open.
		float flap = spread >= 1.0F ? Mth.sin(state.age * 0.5F) * 3.0F : 0.0F;
		Boxes.Light lit = y -> state.light;
		Boxes.Light bright = y -> FULL_BRIGHT;

		poseStack.pushPose();
		// The entity's position is the bottom of its box; the drawing is centred on the middle of it.
		poseStack.translate(0.0F, 0.3F, 0.0F);
		poseStack.rotateDegrees(Axis.YP, -state.yaw);
		poseStack.rotateDegrees(Axis.XP, state.pitch);
		poseStack.scale(1.0F / 16.0F, 1.0F / 16.0F, 1.0F / 16.0F);

		// Spine and nose.
		this.boxes.box(BODY, -2.0F, -2.0F, -7.0F, 2.0F, 2.0F, 7.0F, -2.0F, 0xFFFFFFFF, lit);
		this.boxes.box(BODY, -1.0F, -1.0F, 7.0F, 1.0F, 1.0F, 9.0F, -1.0F, 0xFFFFFFFF, lit);
		this.boxes.box(GLOW, -1.4F, -1.4F, -10.0F, 1.4F, 1.4F, -7.0F, -1.4F, 0xFFFFFFFF, bright);
		this.boxes.submit(collector, poseStack);

		// Right wing (towards +x) and left wing (towards -x), each swept back from its root.
		for (int side = -1; side <= 1; side += 2) {
			poseStack.pushPose();
			poseStack.translate(side * 2.0F, 0.0F, 0.0F);
			poseStack.rotateDegrees(Axis.YP, side * fold);
			poseStack.rotateDegrees(Axis.ZP, -side * (8.0F + flap));
			float x0 = side > 0 ? 0.0F : -19.0F;
			float x1 = side > 0 ? 19.0F : 0.0F;
			// A broad inner panel and a narrower tip, so it reads as an elytra and not a plank.
			this.boxes.box(WING, x0 * 0.6F, -0.5F, -6.0F, x1 * 0.6F, 0.5F, 6.0F, -0.5F, 0xFFFFFFFF, lit);
			float tipFrom = side > 0 ? 11.4F : -19.0F;
			float tipTo = side > 0 ? 19.0F : -11.4F;
			this.boxes.box(WING, tipFrom, -0.5F, -3.0F, tipTo, 0.5F, 5.0F, -0.5F, 0xFFFFFFFF, lit);
			this.boxes.submit(collector, poseStack);
			poseStack.popPose();
		}
		poseStack.popPose();
	}
}
