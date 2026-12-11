package com.blockwatch.network;

import com.blockwatch.Blockwatch;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Sent when a console sets what one of its cameras' motion alarm reacts to (a CameraBlockEntity.MotionMode index). */
public record ConsoleMotionPayload(BlockPos console, BlockPos camera, int mode) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<ConsoleMotionPayload> TYPE = new CustomPacketPayload.Type<>(Blockwatch.id("console_motion"));
	public static final StreamCodec<ByteBuf, ConsoleMotionPayload> STREAM_CODEC = StreamCodec.composite(
		BlockPos.STREAM_CODEC, ConsoleMotionPayload::console,
		BlockPos.STREAM_CODEC, ConsoleMotionPayload::camera,
		ByteBufCodecs.VAR_INT, ConsoleMotionPayload::mode,
		ConsoleMotionPayload::new
	);

	@Override
	public CustomPacketPayload.Type<ConsoleMotionPayload> type() {
		return TYPE;
	}
}
