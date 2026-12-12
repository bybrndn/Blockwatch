package com.blockwatch.registry;

import com.blockwatch.Blockwatch;
import com.mojang.serialization.Codec;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;

public final class ModComponents {
	/** The camera a Camera Linker has copied. */
	public static final DataComponentType<GlobalPos> LINKED_CAMERA = Registry.register(
		BuiltInRegistries.DATA_COMPONENT_TYPE,
		Blockwatch.id("linked_camera"),
		DataComponentType.<GlobalPos>builder().persistent(GlobalPos.CODEC).networkSynchronized(GlobalPos.STREAM_CODEC).build()
	);
	/** Display name of the copied camera, shown in messages. */
	public static final DataComponentType<String> LINKED_CAMERA_NAME = Registry.register(
		BuiltInRegistries.DATA_COMPONENT_TYPE,
		Blockwatch.id("linked_camera_name"),
		DataComponentType.<String>builder().persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8).build()
	);

	/** The cameras a Security Linker has selected (up to 8), in the order they were picked. */
	public static final DataComponentType<java.util.List<GlobalPos>> LINKED_CAMERAS = Registry.register(
		BuiltInRegistries.DATA_COMPONENT_TYPE,
		Blockwatch.id("linked_cameras"),
		DataComponentType.<java.util.List<GlobalPos>>builder().persistent(GlobalPos.CODEC.listOf())
			.networkSynchronized(GlobalPos.STREAM_CODEC.apply(ByteBufCodecs.list())).build()
	);

	/** The lockdown panel a Security Linker has copied, to link blast shields to. */
	public static final DataComponentType<GlobalPos> LINKED_PANEL = Registry.register(
		BuiltInRegistries.DATA_COMPONENT_TYPE,
		Blockwatch.id("linked_panel"),
		DataComponentType.<GlobalPos>builder().persistent(GlobalPos.CODEC).networkSynchronized(GlobalPos.STREAM_CODEC).build()
	);

	/** What an Access Card opens (absent on a blank card). */
	public static final DataComponentType<com.blockwatch.item.AccessKey> ACCESS_KEY = Registry.register(
		BuiltInRegistries.DATA_COMPONENT_TYPE,
		Blockwatch.id("access_key"),
		DataComponentType.<com.blockwatch.item.AccessKey>builder().persistent(com.blockwatch.item.AccessKey.CODEC)
			.networkSynchronized(com.blockwatch.item.AccessKey.STREAM_CODEC).build()
	);

	/** The Elytra Launcher an Elytra Tracker is bound to. */
	public static final DataComponentType<GlobalPos> LINKED_LAUNCHER = Registry.register(
		BuiltInRegistries.DATA_COMPONENT_TYPE,
		Blockwatch.id("linked_launcher"),
		DataComponentType.<GlobalPos>builder().persistent(GlobalPos.CODEC).networkSynchronized(GlobalPos.STREAM_CODEC).build()
	);
	/** Game time until which an Elytra Tracker is burnt out after calling an elytra. */
	public static final DataComponentType<Long> TRACKER_COOLDOWN = Registry.register(
		BuiltInRegistries.DATA_COMPONENT_TYPE,
		Blockwatch.id("tracker_cooldown"),
		DataComponentType.<Long>builder().persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG).build()
	);

	private ModComponents() {
	}

	public static void init() {
	}
}
