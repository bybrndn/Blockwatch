package com.blockwatch.client.render;

import com.blockwatch.block.CameraConsoleBlock;
import com.blockwatch.block.entity.ConsoleBlockEntity;
import com.blockwatch.client.screen.ConsoleScreen;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** A console with a Desk Monitor fitted shows the camera the console is on, exactly as a desk monitor would. */
public class ConsoleRenderer implements BlockEntityRenderer<ConsoleBlockEntity, ScreenRenderer.State> {
	private final ScreenRenderer screens = new ScreenRenderer();

	@Override
	public ScreenRenderer.State createRenderState() {
		return new ScreenRenderer.State();
	}

	@Override
	public void extractRenderState(
		ConsoleBlockEntity console, ScreenRenderer.State state, float partialTicks, Vec3 cameraPosition, ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress
	) {
		BlockEntityRenderState.extractBase(console, state, breakProgress);
		BlockState blockState = console.getBlockState();
		if (!blockState.hasProperty(CameraConsoleBlock.MONITOR) || !blockState.getValue(CameraConsoleBlock.MONITOR)) {
			state.panelCount = 0;
			return;
		}
		float[] hinge = com.blockwatch.block.DeskMonitorBlock.hingeOffset(blockState.getValue(CameraConsoleBlock.ROTATION), blockState.getValue(CameraConsoleBlock.HINGE));
		net.minecraft.core.BlockPos camera = ConsoleScreen.selectedCamera(console.getBlockPos(), console.getCameras());
		ScreenRenderer.extractMonitor(state, console, CameraConsoleBlock.angle(blockState), hinge, camera, cameraPosition);
	}

	@Override
	public void submit(ScreenRenderer.State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
		this.screens.submit(state, poseStack, collector, camera);
	}

	@Override
	public int getViewDistance() {
		return 128;
	}
}
