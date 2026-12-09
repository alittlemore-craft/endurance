package io.github.alittlemorecraft.endurance.mixin.movement;

import io.github.alittlemorecraft.endurance.movement.SharedStamina;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LocalPlayer.class)
public abstract class StaminaSprintMixin {
  @Inject(method = "canStartSprinting", at = @At("HEAD"), cancellable = true, require = 1)
  private void endurance$staminaRequiredToSprint(CallbackInfoReturnable<Boolean> callback) {
    if (SharedStamina.blocksFastMovement((LocalPlayer) (Object) this)) {
      callback.setReturnValue(false);
    }
  }
}
