package com.blockwatch.network;

import com.blockwatch.Blockwatch;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Sent when a console turns a camera's scan mode on or off. */
public record ConsoleScanPayload(BlockPos console, BlockPos camera, boolean scan) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<ConsoleScanPayload> TYPE = new CustomPacketPayload.Type<>(Blockwatch.id("console_scan"));
	public static final StreamCodec<ByteBuf, ConsoleScanPayload> STREAM_CODEC = StreamCodec.composite(
		BlockPos.STREAM_CODEC, ConsoleScanPayload::console,
		BlockPos.STREAM_CODEC, ConsoleScanPayload::camera,
		ByteBufCodecs.BOOL, ConsoleScanPayload::scan,
		ConsoleScanPayload::new
	);

	@Override
	public CustomPacketPayload.Type<ConsoleScanPayload> type() {
		return TYPE;
	}
}
