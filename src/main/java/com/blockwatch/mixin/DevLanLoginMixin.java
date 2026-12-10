package com.blockwatch.mixin;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Development only: test games aren't signed in to real accounts, so a LAN world would turn a second test player
 * away with "Invalid session". In the dev environment a world opened to LAN (not a dedicated server) lets them in
 * with an offline profile. Does nothing in a normal game or on a real server.
 */
@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class DevLanLoginMixin {
	@Redirect(method = "handleHello", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;usesAuthentication()Z"))
	private boolean blockwatch$offlineLanInDev(MinecraftServer server) {
		if (FabricLoader.getInstance().isDevelopmentEnvironment() && !server.isDedicatedServer()) {
			org.slf4j.LoggerFactory.getLogger("blockwatch").info("[Blockwatch dev] LAN login without account check");
			return false;
		}
		return server.usesAuthentication();
	}
}
