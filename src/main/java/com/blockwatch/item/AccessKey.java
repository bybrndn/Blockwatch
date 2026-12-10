package com.blockwatch.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** What an Access Card opens: one console, at one key version (bumped when the owner revokes cards), and whose it is. */
public record AccessKey(GlobalPos console, int version, String owner) {
	public static final Codec<AccessKey> CODEC = RecordCodecBuilder.create(i -> i.group(
		GlobalPos.CODEC.fieldOf("console").forGetter(AccessKey::console),
		Codec.INT.fieldOf("version").forGetter(AccessKey::version),
		Codec.STRING.fieldOf("owner").forGetter(AccessKey::owner)
	).apply(i, AccessKey::new));
	public static final StreamCodec<ByteBuf, AccessKey> STREAM_CODEC = StreamCodec.composite(
		GlobalPos.STREAM_CODEC, AccessKey::console,
		ByteBufCodecs.VAR_INT, AccessKey::version,
		ByteBufCodecs.STRING_UTF8, AccessKey::owner,
		AccessKey::new
	);
}
