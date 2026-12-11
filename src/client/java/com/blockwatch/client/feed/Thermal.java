package com.blockwatch.client.feed;

import com.blockwatch.block.entity.CameraBlockEntity;
import com.blockwatch.block.entity.ConsoleModule;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Thermal Module feeds. While a thermal camera's feed is drawn, the nearest warm bodies are drawn as if they had the
 * Glowing effect: the game puts their exact, animated silhouettes into its entity-outline buffer, through walls.
 * The feed then runs Blockwatch's thermal post effect (assets/blockwatch/post_effect/thermal.json) in place of the
 * glow outline: the world turns cold and dark, and the silhouettes glow warm yellow and orange, hottest at the core.
 */
public final class Thermal {
	/** How far a Thermal Module sees warm bodies, through anything. */
	public static final double RANGE = 24.0;
	/** At most this many bodies glow per feed (the nearest), so a mob farm can't make a feed expensive. */
	public static final int MAX_BODIES = 16;
	public static final Identifier POST_EFFECT = Identifier.fromNamespaceAndPath("blockwatch", "thermal");

	private static final IntOpenHashSet WARM = new IntOpenHashSet();
	private static boolean active;

	private Thermal() {
	}

	/** True while a thermal feed is being drawn. */
	public static boolean active() {
		return active;
	}

	/** Is this entity one of the glowing bodies in the thermal feed being drawn? */
	public static boolean isWarm(Entity entity) {
		return active && WARM.contains(entity.getId());
	}

	/** Starts a feed: thermal if the camera has the module (and isn't jammed). Returns whether it's thermal. */
	public static boolean begin(CameraBlockEntity camera, Vec3 lens) {
		WARM.clear();
		active = false;
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.level == null || camera.isJammed() || !camera.hasModule(ConsoleModule.THERMAL)) {
			return false;
		}
		List<LivingEntity> bodies = new ArrayList<>(minecraft.level.getEntitiesOfClass(LivingEntity.class, new AABB(lens, lens).inflate(RANGE),
			entity -> entity.isAlive() && !entity.isSpectator() && entity.distanceToSqr(lens) <= RANGE * RANGE));
		bodies.sort(Comparator.comparingDouble(entity -> entity.distanceToSqr(lens)));
		for (int i = 0; i < bodies.size() && i < MAX_BODIES; i++) {
			WARM.add(bodies.get(i).getId());
		}
		active = true;
		return true;
	}

	public static void end() {
		active = false;
		WARM.clear();
	}
}
