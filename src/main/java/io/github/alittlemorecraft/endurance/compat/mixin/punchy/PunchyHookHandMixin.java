package io.github.alittlemorecraft.endurance.compat.mixin.punchy;

import io.github.alittlemorecraft.endurance.EnduranceMod;
import io.github.alittlemorecraft.endurance.hook.HookFirstPersonPose;
import io.github.alittlemorecraft.endurance.hook.HookItem;
import io.github.alittlemorecraft.endurance.movement.glider.GliderItem;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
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
    // Punchy's third-person transform hides the grip and moves the socket on release.
    var item = local.getItemInHand(displayed).getItem();
    var id = BuiltInRegistries.ITEM.getKey(item);
    boolean builtIn =
        id.getNamespace().equals(EnduranceMod.MOD_ID)
            && (item instanceof GliderItem
                || item instanceof HookItem
                || id.getPath().endsWith("_hook_head")
                || id.getPath().endsWith("_hook_handle"));
    if (builtIn || HookFirstPersonPose.usesNativeHand(local, displayed)) {
      callback.setReturnValue(true);
    }
  }
}
