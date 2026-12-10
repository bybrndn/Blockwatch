package com.blockwatch.network;

import com.blockwatch.Blockwatch;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** The Signal Jammer's packets: scan and jam requests from the terminal, and what the server found. */
public final class JammerPayloads {
	private JammerPayloads() {
	}

	/** Client: scan for cameras around this jammer. */
	public record Scan(BlockPos jammer) implements CustomPacketPayload {
		public static final Type<Scan> TYPE = new Type<>(Blockwatch.id("jammer_scan"));
		public static final StreamCodec<ByteBuf, Scan> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Scan::jammer, Scan::new);

		@Override
		public Type<Scan> type() {
			return TYPE;
		}
	}

	/** Client: jam these cameras (empty = every one that can be jammed). */
	public record Jam(BlockPos jammer, List<BlockPos> cameras) implements CustomPacketPayload {
		public static final Type<Jam> TYPE = new Type<>(Blockwatch.id("jammer_jam"));
		public static final StreamCodec<ByteBuf, Jam> STREAM_CODEC = StreamCodec.composite(
			BlockPos.STREAM_CODEC, Jam::jammer,
			BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(64)), Jam::cameras,
			Jam::new
		);

		@Override
		public Type<Jam> type() {
			return TYPE;
		}
	}

	/** One camera the scan found. Status: see SignalJammerBlockEntity. */
	public record Entry(BlockPos pos, String name, int distance, int status) {
		public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
			BlockPos.STREAM_CODEC, Entry::pos,
			ByteBufCodecs.STRING_UTF8, Entry::name,
			ByteBufCodecs.VAR_INT, Entry::distance,
			ByteBufCodecs.VAR_INT, Entry::status,
			Entry::new
		);
	}

	/** Server: the scan (or the scan after a jam), and the jammer's cooldown. jammed = how many were just jammed (-1 = not a jam). */
	public record Result(BlockPos jammer, List<Entry> entries, long cooldownUntil, int jammed) implements CustomPacketPayload {
		public static final Type<Result> TYPE = new Type<>(Blockwatch.id("jammer_result"));
		public static final StreamCodec<ByteBuf, Result> STREAM_CODEC = StreamCodec.composite(
			BlockPos.STREAM_CODEC, Result::jammer,
			Entry.STREAM_CODEC.apply(ByteBufCodecs.list(256)), Result::entries,
			ByteBufCodecs.VAR_LONG, Result::cooldownUntil,
			ByteBufCodecs.VAR_INT, Result::jammed,
			Result::new
		);

		@Override
		public Type<Result> type() {
			return TYPE;
		}
	}
}
