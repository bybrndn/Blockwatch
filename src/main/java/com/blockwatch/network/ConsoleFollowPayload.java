package com.blockwatch.network;

import com.blockwatch.Blockwatch;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Sent when a console turns a camera's lock-on (follow mode) on or off. */
public record ConsoleFollowPayload(BlockPos console, BlockPos camera, boolean follow) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<ConsoleFollowPayload> TYPE = new CustomPacketPayload.Type<>(Blockwatch.id("console_follow"));
	public static final StreamCodec<ByteBuf, ConsoleFollowPayload> STREAM_CODEC = StreamCodec.composite(
		BlockPos.STREAM_CODEC, ConsoleFollowPayload::console,
		BlockPos.STREAM_CODEC, ConsoleFollowPayload::camera,
		ByteBufCodecs.BOOL, ConsoleFollowPayload::follow,
		ConsoleFollowPayload::new
	);

	@Override
	public CustomPacketPayload.Type<ConsoleFollowPayload> type() {
		return TYPE;
	}
}
