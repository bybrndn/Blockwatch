package com.blockwatch.client.mixin.compat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Applies each compatibility mixin only when the mod it patches is installed. */
public final class CompatMixinPlugin implements IMixinConfigPlugin {
	private static final Map<String, String> REQUIRED_MOD = Map.ofEntries(
		Map.entry("com.blockwatch.client.mixin.compat.RustlingLeavesFeedMixin", "rustling_leaves"),
		Map.entry("com.blockwatch.client.mixin.compat.RustlingLeavesCameraMixin", "rustling_leaves"),
		Map.entry("com.blockwatch.client.mixin.compat.ImmersiveVfxFeedMixin", "immersivevfx"),
		Map.entry("com.blockwatch.client.mixin.compat.ImmersiveVfxHeldLightMixin", "immersivevfx"),
		Map.entry("com.blockwatch.client.mixin.compat.SwingingLanternsFeedMixin", "swinginglanterns"),
		Map.entry("com.blockwatch.client.mixin.compat.DistantHorizonsFeedMixin", "distanthorizons"),
		Map.entry("com.blockwatch.client.mixin.compat.DistantHorizonsRenderWrapperMixin", "distanthorizons"),
		Map.entry("com.blockwatch.client.mixin.compat.DistantHorizonsZoomMixin", "distanthorizons"),
		Map.entry("com.blockwatch.client.mixin.compat.DistantHorizonsTaaMixin", "distanthorizons"),
		Map.entry("com.blockwatch.client.mixin.compat.DistantHorizonsBlazeJitterMixin", "distanthorizons"),
		Map.entry("com.blockwatch.client.mixin.compat.DistantHorizonsGlJitterMixin", "distanthorizons")
	);

	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		String mod = REQUIRED_MOD.get(mixinClassName);
		return mod != null && FabricLoader.getInstance().isModLoaded(mod);
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
