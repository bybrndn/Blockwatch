package com.blockwatch.network;

import com.blockwatch.Blockwatch;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Sent when the console's MODULES button is pressed: open that console's module menu. */
public record OpenModulesPayload(BlockPos console) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<OpenModulesPayload> TYPE = new CustomPacketPayload.Type<>(Blockwatch.id("open_modules"));
	public static final StreamCodec<ByteBuf, OpenModulesPayload> STREAM_CODEC = BlockPos.STREAM_CODEC.map(OpenModulesPayload::new, OpenModulesPayload::console);

	@Override
	public CustomPacketPayload.Type<OpenModulesPayload> type() {
		return TYPE;
	}
}
