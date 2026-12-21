package io.github.alittlemorecraft.endurance.compat.mixin.punchy;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.alittlemorecraft.endurance.hook.HookItem;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "punchy.client.render.PunchyArmRenderer", remap = false)
abstract class PunchyHookGripMixin {
  @WrapOperation(
      method = "renderItemInHand",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
  private static void endurance$grip(
      ItemInHandRenderer render,
      LivingEntity player,
      ItemStack stack,
      ItemDisplayContext context,
      boolean left,
      PoseStack pose,
      MultiBufferSource buffers,
      int light,
      Operation<Void> original) {
    if (!(stack.getItem() instanceof HookItem)) {
      original.call(render, player, stack, context, left, pose, buffers, light);
      return;
    }
    pose.pushPose();
    try {
      int side = left ? -1 : 1;
      pose.scale(.90f, .90f, .90f);
      pose.translate(side * .042f, .008f, .046f);
      pose.mulPose(Axis.YP.rotationDegrees(-62 * side));
      original.call(render, player, stack, context, left, pose, buffers, light);
    } finally {
      pose.popPose();
    }
  }
}
