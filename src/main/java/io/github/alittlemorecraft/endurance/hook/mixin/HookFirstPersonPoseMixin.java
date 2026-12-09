package io.github.alittlemorecraft.endurance.hook.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.hook.HookClient;
import io.github.alittlemorecraft.endurance.hook.HookFirstPersonPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public abstract class HookFirstPersonPoseMixin {
  @Shadow private ItemStack mainHandItem;
  @Shadow private ItemStack offHandItem;

  @Inject(method = "renderHandsWithItems", at = @At("HEAD"))
  private void endurance$syncDeployedGrip(
      float partialTick,
      PoseStack pose,
      MultiBufferSource.BufferSource buffers,
      LocalPlayer player,
      int light,
      CallbackInfo callback) {
    mainHandItem = HookClient.firstPersonStack(player, InteractionHand.MAIN_HAND, mainHandItem);
    offHandItem = HookClient.firstPersonStack(player, InteractionHand.OFF_HAND, offHandItem);
  }

  @Inject(
      method = "renderArmWithItem",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
              ordinal = 1))
  private void endurance$hangingArm(
      AbstractClientPlayer player,
      float partialTick,
      float pitch,
      InteractionHand hand,
      float swing,
      ItemStack stack,
      float equipProgress,
      PoseStack pose,
      MultiBufferSource buffers,
      int light,
      CallbackInfo callback) {
    HookFirstPersonPose.raise(player, stack, hand, partialTick, pose, buffers, light);
  }
}
