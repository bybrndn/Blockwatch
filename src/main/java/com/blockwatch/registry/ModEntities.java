package com.blockwatch.registry;

import com.blockwatch.Blockwatch;
import com.blockwatch.shield.BlastShieldEntity;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class ModEntities {
	private static final ResourceKey<EntityType<?>> BLAST_SHIELD_KEY = ResourceKey.create(Registries.ENTITY_TYPE, Blockwatch.id("blast_shield"));
	/** Hangs on a door or window like an item frame; never moves, so no position updates. */
	public static final EntityType<BlastShieldEntity> BLAST_SHIELD = Registry.register(BuiltInRegistries.ENTITY_TYPE, BLAST_SHIELD_KEY,
		EntityType.Builder.<BlastShieldEntity>of(BlastShieldEntity::new, MobCategory.MISC)
			.sized(1.0F, 0.25F).clientTrackingRange(10).updateInterval(Integer.MAX_VALUE).noSummon().fireImmune()
			.build(BLAST_SHIELD_KEY));

	private static final ResourceKey<EntityType<?>> ELYTRA_DRONE_KEY = ResourceKey.create(Registries.ENTITY_TYPE, Blockwatch.id("elytra_drone"));
	/** The elytra flying out to a falling player. Moves every tick, so it syncs every tick, and is seen from far off. */
	public static final EntityType<com.blockwatch.redeploy.ElytraDroneEntity> ELYTRA_DRONE = Registry.register(BuiltInRegistries.ENTITY_TYPE, ELYTRA_DRONE_KEY,
		EntityType.Builder.<com.blockwatch.redeploy.ElytraDroneEntity>of(com.blockwatch.redeploy.ElytraDroneEntity::new, MobCategory.MISC)
			.sized(2.0F, 0.6F).passengerAttachments(-0.6F).clientTrackingRange(24).updateInterval(1).noSummon().fireImmune()
			.build(ELYTRA_DRONE_KEY));

	private ModEntities() {
	}

	public static void init() {
	}
}
