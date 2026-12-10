package com.blockwatch.network;

import com.blockwatch.Blockwatch;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Sent when a console mutes or unmutes one camera's motion warnings on that console. */
public record ConsoleMutePayload(BlockPos console, BlockPos camera, boolean mute) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<ConsoleMutePayload> TYPE = new CustomPacketPayload.Type<>(Blockwatch.id("console_mute"));
	public static final StreamCodec<ByteBuf, ConsoleMutePayload> STREAM_CODEC = StreamCodec.composite(
		BlockPos.STREAM_CODEC, ConsoleMutePayload::console,
		BlockPos.STREAM_CODEC, ConsoleMutePayload::camera,
		ByteBufCodecs.BOOL, ConsoleMutePayload::mute,
		ConsoleMutePayload::new
	);

	@Override
	public CustomPacketPayload.Type<ConsoleMutePayload> type() {
		return TYPE;
	}
}
