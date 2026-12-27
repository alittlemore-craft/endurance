package io.github.alittlemorecraft.endurance.hook.mixin;

import io.github.alittlemorecraft.endurance.rope.RopeClient;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets = "com.github.exopandora.shouldersurfing.client.ShoulderSurfingImpl", remap = false)
abstract class ShoulderRopeAimMixin {
  @ModifyArg(
      method = "lookAtCrosshairTargetInternal",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lcom/github/exopandora/shouldersurfing/api/util/EntityHelper;lookAtTarget(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/world/phys/Vec3;)V"),
      index = 1,
      require = 0)
  private Vec3 endurance$aimAtRope(Vec3 target) {
    return RopeClient.shoulderTarget(target);
  }
}
