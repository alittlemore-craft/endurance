package io.github.alittlemorecraft.endurance.mixin.movement;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.alittlemorecraft.endurance.movement.glider.GliderFlight;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(LivingEntity.class)
abstract class GliderTravelMixin {
  @ModifyReturnValue(method = "getFrictionInfluencedSpeed", at = @At("RETURN"))
  private float endurance$steering(float original) {
    if ((Object) this instanceof Player player
        && !player.onGround()
        && GliderFlight.isOpen(player)) {
      return 0.026F * GliderFlight.steering(player);
    }
    return original;
  }

  @ModifyArg(
      method = "handleRelativeFrictionAndCalculateMovement",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/world/entity/LivingEntity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"),
      index = 1)
  private Vec3 endurance$descent(Vec3 velocity) {
    if (!((Object) this instanceof Player player)) return velocity;
    var controlled = GliderFlight.controlMovement(player, velocity);
    if (controlled != velocity) player.setDeltaMovement(controlled);
    return controlled;
  }
}
