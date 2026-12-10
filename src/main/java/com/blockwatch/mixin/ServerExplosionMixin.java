package com.blockwatch.mixin;

import com.blockwatch.shield.ShieldProtection;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Explosions leave blocks behind a closed blast shield alone. */
@Mixin(ServerExplosion.class)
abstract class ServerExplosionMixin {
	@Shadow
	@Final
	private ServerLevel level;

	@Inject(method = "calculateExplodedPositions", at = @At("RETURN"), cancellable = true)
	private void blockwatch$spareShielded(CallbackInfoReturnable<List<BlockPos>> cir) {
		if (!ShieldProtection.any(this.level)) {
			return;
		}
		List<BlockPos> positions = new ArrayList<>(cir.getReturnValue());
		if (positions.removeIf(pos -> ShieldProtection.isProtected(this.level, pos))) {
			cir.setReturnValue(positions);
		}
	}
}
