package com.blockwatch.network;

import com.blockwatch.Blockwatch;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Sent while a player drives a camera from a Camera Console, a few times a second at most. */
public record ConsoleAimPayload(BlockPos console, BlockPos camera, float yaw, float pitch, float fov) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<ConsoleAimPayload> TYPE = new CustomPacketPayload.Type<>(Blockwatch.id("console_aim"));
	public static final StreamCodec<ByteBuf, ConsoleAimPayload> STREAM_CODEC = StreamCodec.composite(
		BlockPos.STREAM_CODEC, ConsoleAimPayload::console,
		BlockPos.STREAM_CODEC, ConsoleAimPayload::camera,
		ByteBufCodecs.FLOAT, ConsoleAimPayload::yaw,
		ByteBufCodecs.FLOAT, ConsoleAimPayload::pitch,
		ByteBufCodecs.FLOAT, ConsoleAimPayload::fov,
		ConsoleAimPayload::new
	);

	@Override
	public CustomPacketPayload.Type<ConsoleAimPayload> type() {
		return TYPE;
	}
}
