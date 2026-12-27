package io.github.alittlemorecraft.endurance.hook.mixin;

import io.github.alittlemorecraft.endurance.ledge.LedgeClient;
import io.github.alittlemorecraft.endurance.ledge.LedgeNetwork;
import io.github.alittlemorecraft.endurance.rope.RopeClient;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Camera.class)
abstract class LedgeCameraMixin {
  @Shadow private Entity entity;
  @Shadow private boolean detached;
  @Shadow private float partialTickTime;
  @Shadow private float eyeHeightOld;
  @Shadow private float eyeHeight;

  // Correct the pivot before the third-person zoom and collision tests.
  @ModifyArg(
      method = "setPosition(DDD)V",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/Camera;setPosition(Lnet/minecraft/world/phys/Vec3;)V"))
  private Vec3 endurance$ledgeEye(Vec3 original) {
    if (!(entity instanceof Player player)) return original;
    var pose = LedgeClient.pose(player, partialTickTime);
    if (pose == null) {
      var feet =
          detached
              ? RopeClient.visualFeet(player, partialTickTime)
              : RopeClient.cameraFeet(player, partialTickTime);
      if (feet != null) {
        // Preserve camera mods' offsets and third-person collision sweeps.
        var eye = original.add(feet.subtract(player.getPosition(partialTickTime)));
        return detached ? eye : eye.add(RopeClient.gripEye(player, partialTickTime));
      }
      if (detached || player != net.minecraft.client.Minecraft.getInstance().player)
        return original;
      return original.add(LedgeClient.helperEye(partialTickTime));
    }
    var eye = pose.feet().add(0, Mth.lerp(partialTickTime, eyeHeightOld, eyeHeight), 0);
    if (detached || pose.motion() == LedgeNetwork.Motion.HANG) return eye;
    double phase = pose.animationTick() / (pose.motion() == LedgeNetwork.Motion.VAULT ? 10 : 13);
    double lean = Math.pow(Math.sin(Math.PI * phase), 2);
    return eye.subtract(pose.out().scale(player.getBbWidth() * .18 * lean))
        .add(0, -player.getEyeHeight() * .10 * lean, 0);
  }
}
