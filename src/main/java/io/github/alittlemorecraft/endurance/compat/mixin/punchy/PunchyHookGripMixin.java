package io.github.alittlemorecraft.endurance.compat.mixin.punchy;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.alittlemorecraft.endurance.hook.HookFirstPersonPose;
import io.github.alittlemorecraft.endurance.hook.HookItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "punchy.client.render.PunchyArmRenderer", remap = false)
abstract class PunchyHookGripMixin {
  @Unique private static HumanoidArm endurance$returningArm;
  @Unique private static Matrix4f endurance$recovery;

  @Inject(method = "renderFirstPerson", at = @At("HEAD"))
  private static void endurance$beginFrame(CallbackInfo callback) {
    endurance$recovery = null;
  }

  @WrapOperation(
      method = {"renderArm", "renderArmArmor"},
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lpunchy/client/render/PunchyArmRenderer;applyFreezeShake(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/player/AbstractClientPlayer;F)V"))
  private static void endurance$recoverArm(
      PoseStack pose,
      AbstractClientPlayer player,
      float partial,
      Operation<Void> original,
      @Local(argsOnly = true) PlayerModel<?> model,
      @Local(argsOnly = true) HumanoidArm arm,
      @Local(argsOnly = true) boolean slim) {
    original.call(pose, player, partial);
    if (endurance$recovery == null) {
      var part = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
      endurance$recovery = HookFirstPersonPose.recovery(player, arm, part, pose, slim, partial);
      endurance$returningArm = arm;
    }
    endurance$applyRecovery(pose, arm);
  }

  @Unique
  private static void endurance$applyRecovery(PoseStack pose, HumanoidArm arm) {
    if (endurance$recovery == null || endurance$returningArm != arm) return;
    var moved = new Matrix4f(endurance$recovery).mul(pose.last().pose());
    pose.setIdentity();
    pose.mulPose(moved);
  }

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
      endurance$applyRecovery(pose, left ? HumanoidArm.LEFT : HumanoidArm.RIGHT);
      int side = left ? -1 : 1;
      // Separate transforms can choose a different mesh in the hand than in the inventory.
      var model =
          Minecraft.getInstance()
              .getItemRenderer()
              .getModel(stack, player.level(), player, player.getId());
      if (model.applyTransform(context, new PoseStack(), left).isGui3d()) {
        pose.scale(.90f, .90f, .90f);
        pose.translate(side * .042f, .008f, .046f);
        pose.mulPose(Axis.YP.rotationDegrees(-62 * side));
      } else {
        // Put the short diagonal handle through the fist, clear of the wrist.
        pose.translate(side * -.012f, -.14f, -.015f);
        pose.mulPose(Axis.YP.rotationDegrees(30 * side));
        pose.mulPose(Axis.XP.rotationDegrees(-30));
        pose.scale(.87f, .87f, .87f);
      }
      original.call(render, player, stack, context, left, pose, buffers, light);
    } finally {
      pose.popPose();
    }
  }
}
