package io.github.alittlemorecraft.endurance.hook.mixin;

import io.github.alittlemorecraft.endurance.hook.Hooks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class HookServerTravelMixin {
  @Inject(method = "travel", at = @At("HEAD"))
  private void endurance$prepareServerSwing(Vec3 input, CallbackInfo ci) {
    if ((Object) this instanceof ServerPlayer player) Hooks.beforeServerTravel(player);
  }

  @Inject(method = "travel", at = @At("RETURN"))
  private void endurance$constrainServerSwing(Vec3 input, CallbackInfo ci) {
    if ((Object) this instanceof ServerPlayer player) Hooks.afterServerTravel(player);
  }
}
