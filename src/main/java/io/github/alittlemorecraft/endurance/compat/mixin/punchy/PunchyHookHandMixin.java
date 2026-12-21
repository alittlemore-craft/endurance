package io.github.alittlemorecraft.endurance.compat.mixin.punchy;

import io.github.alittlemorecraft.endurance.hook.HookFirstPersonPose;
import io.github.alittlemorecraft.endurance.movement.glider.GliderFlight;
import io.github.alittlemorecraft.endurance.rope.RopeClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "punchy.config.PunchyConfig", remap = false)
public abstract class PunchyHookHandMixin {
  @Inject(method = "isHandBlacklisted", at = @At("RETURN"), cancellable = true)
  private static void endurance$useFirstPersonModels(
      Player player, InteractionHand hand, CallbackInfoReturnable<Boolean> callback) {
    if (!(player instanceof LocalPlayer local)) return;
    InteractionHand displayed = hand == null ? InteractionHand.MAIN_HAND : hand;
    // Yield only when Endurance actually draws the hand.
    if (GliderFlight.isOpen(local)
        || RopeClient.usesHand(local, displayed)
        || HookFirstPersonPose.usesNativeHand(local, displayed)) {
      callback.setReturnValue(true);
    }
  }
}
