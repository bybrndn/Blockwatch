package com.blockwatch.network;

import com.blockwatch.Blockwatch;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Sent when a console switches one of its per-camera modules on or off for one camera. */
public record ConsoleModuleTogglePayload(BlockPos console, BlockPos camera, String module, boolean on) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<ConsoleModuleTogglePayload> TYPE = new CustomPacketPayload.Type<>(Blockwatch.id("console_module_toggle"));
	public static final StreamCodec<ByteBuf, ConsoleModuleTogglePayload> STREAM_CODEC = StreamCodec.composite(
		BlockPos.STREAM_CODEC, ConsoleModuleTogglePayload::console,
		BlockPos.STREAM_CODEC, ConsoleModuleTogglePayload::camera,
		ByteBufCodecs.stringUtf8(32), ConsoleModuleTogglePayload::module,
		ByteBufCodecs.BOOL, ConsoleModuleTogglePayload::on,
		ConsoleModuleTogglePayload::new
	);

	@Override
	public CustomPacketPayload.Type<ConsoleModuleTogglePayload> type() {
		return TYPE;
	}
}
