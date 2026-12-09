package io.github.alittlemorecraft.endurance.mixin.movement;

import io.github.alittlemorecraft.endurance.movement.SharedStamina;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class StaminaClimbMixin {
  @Inject(
      method = {"handleOnClimbable", "handleRelativeFrictionAndCalculateMovement"},
      at = @At("RETURN"),
      cancellable = true,
      require = 2)
  private void endurance$slideWhileExhausted(CallbackInfoReturnable<Vec3> callback) {
    if ((Object) this instanceof Player player && SharedStamina.slippingOnClimbable(player)) {
      var movement = callback.getReturnValue();
      callback.setReturnValue(new Vec3(movement.x, -0.08, movement.z));
    }
  }
}
