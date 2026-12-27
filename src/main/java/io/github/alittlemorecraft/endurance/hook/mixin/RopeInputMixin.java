package io.github.alittlemorecraft.endurance.hook.mixin;

import io.github.alittlemorecraft.endurance.rope.RopeClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Claim rope work before combat mods start a swing at the underlying block.
@Mixin(value = Minecraft.class, priority = 1200)
abstract class RopeInputMixin {
  @Inject(method = "pickBlock", at = @At("HEAD"), cancellable = true)
  private void endurance$pickRope(CallbackInfo ci) {
    if (RopeClient.pickItem()) ci.cancel();
  }

  @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
  private void endurance$ropeAttack(CallbackInfoReturnable<Boolean> ci) {
    if (RopeClient.press(false)) ci.setReturnValue(false);
  }

  @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
  private void endurance$ropeHeld(boolean down, CallbackInfo ci) {
    if (RopeClient.capturedAttack()) ci.cancel();
  }

  @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
  private void endurance$ropeUse(CallbackInfo ci) {
    if (RopeClient.press(true)) ci.cancel();
  }
}
