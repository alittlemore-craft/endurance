package io.github.alittlemorecraft.endurance.mixin.movement;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import io.github.alittlemorecraft.endurance.movement.SharedStamina;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class StaminaServerSprintMixin {
  @WrapWithCondition(
      method = "handlePlayerCommand",
      at =
          @At(
              value = "INVOKE",
              target = "Lnet/minecraft/server/level/ServerPlayer;setSprinting(Z)V",
              ordinal = 0),
      require = 1)
  private boolean endurance$staminaRequiredToSprint(ServerPlayer player, boolean sprint) {
    return !sprint || !SharedStamina.blocksFastMovement(player);
  }
}
