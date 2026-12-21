package io.github.alittlemorecraft.endurance.hook.mixin;

import io.github.alittlemorecraft.endurance.hook.HookLocalTravel;
import io.github.alittlemorecraft.endurance.rope.RopeClient;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class HookPlayerTravelMixin {
  @Inject(method = "travel", at = @At("HEAD"))
  private void endurance$prepareSwing(Vec3 input, CallbackInfo ci) {
    HookLocalTravel.beforeTravel((Player) (Object) this);
  }

  @Inject(method = "travel", at = @At("RETURN"))
  private void endurance$constrainSwing(Vec3 input, CallbackInfo ci) {
    HookLocalTravel.afterTravel((Player) (Object) this);
    RopeClient.afterTravel((Player) (Object) this);
  }
}
