package com.blockwatch.client.mixin;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Development only: test games (runClient, runClient2) aren't signed in to real accounts, so a LAN world turns them
 * away with "Invalid session". In the dev environment, opening a world to LAN skips that check. Does nothing in a
 * normal game.
 */
@Mixin(IntegratedServer.class)
public abstract class IntegratedServerMixin {
	@Inject(method = {
		"publishServer(Lnet/minecraft/server/MinecraftServer$MultiplayerScope;ZI)Z",
		"publishServer(Lnet/minecraft/server/MinecraftServer$MultiplayerScope;I)Z"
	}, at = @At("HEAD"))
	private void blockwatch$offlineLanInDev(CallbackInfoReturnable<Boolean> info) {
		if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
			((MinecraftServer) (Object) this).setUsesAuthentication(false);
		}
	}
}
