package io.github.alittlemorecraft.endurance.compat.mixin;

import dev.simulated_team.simulated.network.packets.RopeRidingPacket;
import foundry.veil.api.network.handler.ServerPacketContext;
import io.github.alittlemorecraft.endurance.compat.SimulatedTravel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RopeRidingPacket.class, remap = false)
public abstract class StaminaRopeRideMixin {
  @Inject(method = "handle", at = @At("HEAD"), cancellable = true, require = 1)
  private void endurance$trackZipline(ServerPacketContext context, CallbackInfo callback) {
    var packet = (RopeRidingPacket) (Object) this;
    if (!SimulatedTravel.reportZipline(context.player(), packet.uuid(), packet.stop())) {
      callback.cancel();
    }
  }
}
