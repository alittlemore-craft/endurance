package io.github.alittlemorecraft.endurance.hook.mixin;

import io.github.alittlemorecraft.endurance.hook.Hooks;
import io.github.alittlemorecraft.endurance.ledge.Ledges;
import io.github.alittlemorecraft.endurance.rope.Ropes;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class HookServerConnectionMixin {
  @Shadow public ServerPlayer player;

  // Keep vanilla validation and view changes while the server drives the climb.
  @ModifyVariable(
      method = "handleMovePlayer",
      argsOnly = true,
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;updateAwaitingTeleport()Z"))
  private ServerboundMovePlayerPacket endurance$ledgeView(ServerboundMovePlayerPacket packet) {
    if (!Ledges.hanging(player) && !Ropes.suspended(player)) return packet;
    return new ServerboundMovePlayerPacket.Rot(
        packet.getYRot(player.getYRot()), packet.getXRot(player.getXRot()), false);
  }

  // Several accepted moves can cross the entire reach window between server ticks.
  @Inject(
      method = "handleMovePlayer",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/server/level/ServerPlayer;setKnownMovement(Lnet/minecraft/world/phys/Vec3;)V",
              shift = At.Shift.AFTER))
  private void endurance$catchBetweenTicks(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
    if (packet.hasPosition()) Ledges.tryCatch(player);
  }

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
    Ledges.tick(player);
    Ropes.travel(player);
  }
}
