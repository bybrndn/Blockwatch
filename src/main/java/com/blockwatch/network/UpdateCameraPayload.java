package com.blockwatch.network;

import com.blockwatch.Blockwatch;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Sent by the camera settings screen when the player presses Done. */
public record UpdateCameraPayload(BlockPos pos, String name, float yaw, float pitch, float fov, int motion) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<UpdateCameraPayload> TYPE = new CustomPacketPayload.Type<>(Blockwatch.id("update_camera"));
	public static final StreamCodec<ByteBuf, UpdateCameraPayload> STREAM_CODEC = StreamCodec.composite(
		BlockPos.STREAM_CODEC, UpdateCameraPayload::pos,
		ByteBufCodecs.stringUtf8(64), UpdateCameraPayload::name,
		ByteBufCodecs.FLOAT, UpdateCameraPayload::yaw,
		ByteBufCodecs.FLOAT, UpdateCameraPayload::pitch,
		ByteBufCodecs.FLOAT, UpdateCameraPayload::fov,
		ByteBufCodecs.VAR_INT, UpdateCameraPayload::motion,
		UpdateCameraPayload::new
	);

	@Override
	public CustomPacketPayload.Type<UpdateCameraPayload> type() {
		return TYPE;
	}
}
