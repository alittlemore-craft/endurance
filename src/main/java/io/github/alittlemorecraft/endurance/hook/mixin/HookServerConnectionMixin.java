package io.github.alittlemorecraft.endurance.hook.mixin;

import io.github.alittlemorecraft.endurance.hook.Hooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class HookServerConnectionMixin {
  @Shadow public ServerPlayer player;

  // Vanilla restores the accepted position here, discarding the server travel simulation.
  @Inject(
      method = "tick",
      at =
          @At(
              value = "INVOKE",
              target = "Lnet/minecraft/server/level/ServerPlayer;absMoveTo(DDDFF)V",
              shift = At.Shift.AFTER))
  private void endurance$tickHook(CallbackInfo ci) {
    Hooks.tick(player);
  }
}
