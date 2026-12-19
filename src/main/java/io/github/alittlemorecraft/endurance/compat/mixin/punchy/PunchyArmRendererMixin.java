package io.github.alittlemorecraft.endurance.compat.mixin.punchy;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.hook.HookClient;
import io.github.alittlemorecraft.endurance.ledge.LedgeClient;
import io.github.alittlemorecraft.endurance.movement.glider.GliderFlight;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "punchy.client.render.PunchyArmRenderer", remap = false)
public abstract class PunchyArmRendererMixin {
  @Inject(method = "renderFirstPerson", at = @At("HEAD"), cancellable = true)
  private static void endurance$leaveGliderHandsToEndurance(
      ItemInHandRenderer renderer,
      LocalPlayer player,
      float partialTick,
      PoseStack pose,
      MultiBufferSource buffers,
      int light,
      CallbackInfo callback) {
    // Punchy draws before RenderHandEvent, where Endurance draws the canopy and both hands.
    if (player != null
        && (GliderFlight.isOpen(player)
            || LedgeClient.pose(player, partialTick) != null
            || LedgeClient.helping(player, partialTick) != null)) callback.cancel();
  }

  @ModifyExpressionValue(
      method = "renderItemInHand",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lpunchy/client/animation/PunchyAnimationManager;resolveRenderStack(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/HumanoidArm;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
  private static ItemStack endurance$syncDepartingHook(
      ItemStack shown,
      @Local(argsOnly = true) LocalPlayer player,
      @Local(argsOnly = true) HumanoidArm arm) {
    InteractionHand hand =
        arm == player.getMainArm() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
    return HookClient.firstPersonStack(player, hand, shown);
  }
}
