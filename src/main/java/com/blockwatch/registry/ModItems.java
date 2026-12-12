package com.blockwatch.registry;

import com.blockwatch.Blockwatch;
import com.blockwatch.item.CameraLinkerItem;
import java.util.function.Function;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

public final class ModItems {
	public static final Item DOME_CAMERA = registerBlockItem("dome_camera", ModBlocks.DOME_CAMERA);
	public static final Item DESK_MONITOR = registerBlockItem("desk_monitor", ModBlocks.DESK_MONITOR);
	public static final Item WALL_TV = registerTv("wall_tv", ModBlocks.WALL_TV, ModBlocks.CORNER_WALL_TV);
	public static final Item LARGE_WALL_TV = registerTv("large_wall_tv", ModBlocks.LARGE_WALL_TV, ModBlocks.CORNER_LARGE_WALL_TV);
	public static final Item CAMERA_CONSOLE = registerBlockItem("camera_console", ModBlocks.CAMERA_CONSOLE);
	/** Install on a Camera Console: its cameras draw tracking boxes round living things they see. */
	public static final Item TRACKING_MODULE = register("tracking_module", Item::new, new Item.Properties().stacksTo(16));
	/** Install on a Camera Console: its cameras see as if with night vision. */
	public static final Item NIGHT_VISION_MODULE = register("night_vision_module", Item::new, new Item.Properties().stacksTo(16));
	/** Install on a Camera Console: the last minute of each camera can be played back. */
	public static final Item PLAYBACK_MODULE = register("playback_module", Item::new, new Item.Properties().stacksTo(16));
	public static final Item THERMAL_MODULE = register("thermal_module", Item::new, new Item.Properties().stacksTo(16));
	public static final Item ALERT_MODULE = register("alert_module", Item::new, new Item.Properties().stacksTo(16));
	public static final Item ENCRYPTION_MODULE = register("encryption_module", Item::new, new Item.Properties().stacksTo(16));
	/** The Industrial Steel blast shield. Further designs register the same way with their own ShieldDesign. */
	public static final Item BLAST_SHIELD = register("blast_shield", props -> new com.blockwatch.item.BlastShieldItem(com.blockwatch.shield.ShieldDesign.STEEL, props), new Item.Properties().stacksTo(16));
	public static final Item SENTINEL_BLAST_SHIELD = register("sentinel_blast_shield", props -> new com.blockwatch.item.BlastShieldItem(com.blockwatch.shield.ShieldDesign.SENTINEL, props), new Item.Properties().stacksTo(16));

	/** The item for a blast shield design. */
	public static Item blastShield(com.blockwatch.shield.ShieldDesign design) {
		return switch (design) {
			case STEEL -> BLAST_SHIELD;
			case SENTINEL -> SENTINEL_BLAST_SHIELD;
		};
	}

	public static final Item LOCKDOWN_PANEL = registerBlockItem("lockdown_panel", ModBlocks.LOCKDOWN_PANEL);
	public static final Item SIGNAL_JAMMER = registerBlockItem("signal_jammer", ModBlocks.SIGNAL_JAMMER);
	public static final Item BREACH_CUTTER = register("breach_cutter", com.blockwatch.item.BreachCutterItem::new, new Item.Properties().durability(400));
	public static final Item ACCESS_CARD = register("access_card", com.blockwatch.item.AccessCardItem::new, new Item.Properties().stacksTo(1));
	public static final Item ELYTRA_LAUNCHER = registerBlockItem("elytra_launcher", ModBlocks.ELYTRA_LAUNCHER);
	/** Carry it: if you fall near a launcher it's bound to, it burns out and calls that launcher's elytra. */
	public static final Item ELYTRA_TRACKER = register("elytra_tracker", com.blockwatch.item.ElytraTrackerItem::new, new Item.Properties().stacksTo(1));
	public static final Item CAMERA_LINKER = register("camera_linker", CameraLinkerItem::new, new Item.Properties().stacksTo(1));

	private ModItems() {
	}

	/** A TV item; sneak-placing it gives the corner version, which is also what pick-block gives back. */
	private static Item registerTv(String name, Block block, Block corner) {
		Item item = register(name, props -> new com.blockwatch.item.TvItem(block, corner, props), new Item.Properties().useBlockDescriptionPrefix());
		Item.BY_BLOCK.put(corner, item);
		return item;
	}

	private static Item registerBlockItem(String name, Block block) {
		return register(name, props -> new BlockItem(block, props), new Item.Properties().useBlockDescriptionPrefix());
	}

	private static Item register(String name, Function<Item.Properties, Item> factory, Item.Properties properties) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Blockwatch.id(name));
		Item item = factory.apply(properties.setId(key));
		if (item instanceof BlockItem blockItem) {
			blockItem.registerBlocks(Item.BY_BLOCK, item);
		}
		return Registry.register(BuiltInRegistries.ITEM, key, item);
	}

	public static void init() {
	}
}
