package com.blockwatch.client.render;

import com.blockwatch.Blockwatch;
import com.blockwatch.block.LockdownPanelBlock;
import com.blockwatch.block.entity.LockdownPanelBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The lockdown panel's moving parts: the flip-up cover, the red button, and the status light. Pressing it: the cover
 * swings up, the button goes in and springs back, the cover drops shut. The light is green, or flashing red while
 * locked down. Drawn in the panel's frame: z out from the wall, the plate's front at z = 3.
 */
public class LockdownPanelRenderer implements BlockEntityRenderer<LockdownPanelBlockEntity, LockdownPanelRenderer.State> {
	private static final Identifier BUTTON = Blockwatch.id("textures/entity/lockdown/button.png");
	private static final Identifier COVER = Blockwatch.id("textures/entity/lockdown/cover.png");
	private static final Identifier LAMP = Blockwatch.id("textures/entity/lockdown/lamp.png");
	private static final int FULL_BRIGHT = 0xF000F0;

	public static class State extends BlockEntityRenderState {
		Direction facing = Direction.NORTH;
		boolean active;
		/** Ticks since the button was last pressed. */
		float sincePress = 1000.0F;
		float time;
	}

	private final Boxes boxes = new Boxes();

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(
		LockdownPanelBlockEntity panel, State state, float partialTicks, Vec3 cameraPosition, ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress
	) {
		BlockEntityRenderState.extractBase(panel, state, breakProgress);
		state.facing = panel.getBlockState().getValue(HorizontalDirectionalBlock.FACING);
		state.active = panel.getBlockState().getValue(LockdownPanelBlock.ACTIVE);
		if (panel.getLevel() != null) {
			state.time = panel.getLevel().getGameTime() + partialTicks;
			state.sincePress = (float) (state.time - panel.pressedAt());
		}
	}

	private static float phase(float t, float a, float b) {
		return Mth.clamp((t - a) / (b - a), 0.0F, 1.0F);
	}

	@Override
	public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
		poseStack.pushPose();
		poseStack.translate(0.5F, 0.0F, 0.5F);
		// Turn so +z points out of the wall, the way the panel faces.
		poseStack.rotateDegrees(Axis.YP, -state.facing.toYRot());
		poseStack.translate(-0.5F, 0.0F, -0.5F);
		poseStack.scale(1.0F / 16.0F, 1.0F / 16.0F, 1.0F / 16.0F);
		int light = state.lightCoords;
		Boxes.Light lit = y -> light;
		Boxes.Light bright = y -> FULL_BRIGHT;

		float t = state.sincePress;
		// Cover: swings up over 3 ticks (easing out), stays up while the button goes in, then drops shut over 3 ticks
		// (speeding up, like it's falling), with one small bounce. Shut otherwise.
		float cover;
		if (t < 0.0F || t >= 12.0F) {
			cover = 0.0F;
		} else if (t < 3.0F) {
			float p = phase(t, 0.0F, 3.0F);
			cover = 1.0F - (1.0F - p) * (1.0F - p);
		} else if (t < 7.0F) {
			cover = 1.0F;
		} else if (t < 10.0F) {
			float p = phase(t, 7.0F, 10.0F);
			cover = 1.0F - p * p;
		} else {
			cover = 0.1F * Mth.sin(phase(t, 10.0F, 12.0F) * Mth.PI);
		}
		// Button: pushed in between ticks 3 and 6.
		float press = t >= 3.0F && t <= 6.0F ? Mth.sin(phase(t, 3.0F, 6.0F) * Mth.PI) : 0.0F;

		// Button cap.
		this.boxes.box(BUTTON, 6.5F, 5.5F, 3.5F, 9.5F, 8.5F, 5.2F - press * 1.2F, 0.0F, 0xFFFFFFFF, lit);
		// Status lamp: steady green, or flashing red in a lockdown.
		int lamp = state.active
			? (Mth.sin(state.time * 0.6F) > 0.0F ? 0xFFFF2020 : 0xFF601010)
			: 0xFF30E060;
		this.boxes.box(LAMP, 6.0F, 11.5F, 3.4F, 10.0F, 12.5F, 3.9F, 0.0F, lamp, bright);
		this.boxes.submit(collector, poseStack);

		// Cover, hinged along its top edge.
		poseStack.pushPose();
		poseStack.translate(8.0F, 10.5F, 3.5F);
		poseStack.rotateDegrees(Axis.XP, -105.0F * cover);
		poseStack.translate(-8.0F, -10.5F, -3.5F);
		// A plain glass cover: the button shows through it.
		this.boxes.glassBox(COVER, 4.75F, 3.75F, 3.5F, 11.25F, 10.5F, 6.2F, 0xFFFFFFFF, light);
		this.boxes.submit(collector, poseStack);
		poseStack.popPose();

		poseStack.popPose();
	}
}
