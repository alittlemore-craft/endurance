package io.github.alittlemorecraft.endurance.hook.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.compat.EmfHookPose;
import io.github.alittlemorecraft.endurance.compat.EmfHookSupport;
import io.github.alittlemorecraft.endurance.hook.HookClient;
import io.github.alittlemorecraft.endurance.hook.HookHangingPose;
import io.github.alittlemorecraft.endurance.ledge.LedgeAnimation;
import io.github.alittlemorecraft.endurance.rope.RopeClient;
import io.github.alittlemorecraft.endurance.rope.Ropes;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class HookPlayerPoseMixin<T extends LivingEntity> {
  @Shadow protected EntityModel<T> model;
  @Unique private LedgeAnimation endurance$ledge;
  @Unique private Runnable endurance$restoreArm;
  @Unique private LedgeAnimation endurance$rope;

  @Inject(
      method =
          "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V",
              shift = At.Shift.AFTER))
  private void endurance$hangingArm(
      T entity,
      float yaw,
      float partialTick,
      PoseStack matrices,
      MultiBufferSource buffers,
      int light,
      CallbackInfo callback) {
    if (!(entity instanceof AbstractClientPlayer player)
        || !(model instanceof PlayerModel<?> playerModel)) return;
    var pose =
        endurance$ledge == null
            ? HookHangingPose.sample(player, partialTick)
            : new HookHangingPose.ArmPose(
                HumanoidArm.RIGHT,
                Vec3.ZERO,
                1,
                endurance$ledge,
                new Vec3(matrices.last().pose().getScale(new org.joml.Vector3f())));
    var rope = endurance$rope;
    if (rope != null) {
      pose =
          new HookHangingPose.ArmPose(
              player.getMainArm().getOpposite(),
              Vec3.ZERO,
              1,
              rope,
              new Vec3(matrices.last().pose().getScale(new org.joml.Vector3f())));
    } else if (RopeClient.holdsRope(player)) {
      var arm = player.getMainArm().getOpposite();
      var reach =
          new Vec3(arm == HumanoidArm.LEFT ? .17 : -.17, .31, .52)
              .normalize()
              .yRot((float) -Math.toRadians(player.yBodyRot));
      pose = new HookHangingPose.ArmPose(arm, reach, 1);
    }
    if (pose != null) {
      endurance$restoreArm =
          EmfHookSupport.isSupported()
              ? EmfHookPose.thirdPerson(player, playerModel, partialTick, pose)
              : HookHangingPose.thirdPerson(player, playerModel, partialTick, pose);
      if (RopeClient.holdsRope(player)) {
        HookClient.capturePalm(
            player.getId(),
            pose.arm() == HumanoidArm.LEFT ? playerModel.leftArm : playerModel.rightArm,
            matrices);
      }
    }
  }

  @Inject(
      method =
          "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
      at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V"))
  private void endurance$waist(
      T entity,
      float yaw,
      float partial,
      PoseStack matrices,
      MultiBufferSource buffers,
      int light,
      CallbackInfo callback) {
    if (entity instanceof AbstractClientPlayer player
        && model instanceof PlayerModel<?> playerModel)
      HookClient.captureTorso(player.getId(), playerModel, matrices);
  }

  @WrapMethod(
      method =
          "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V")
  private void endurance$restoreArm(
      T entity,
      float yaw,
      float partialTick,
      PoseStack matrices,
      MultiBufferSource buffers,
      int light,
      Operation<Void> original) {
    Runnable previous = endurance$restoreArm;
    var previousPose = endurance$ledge;
    var previousRope = endurance$rope;
    float body = entity.yBodyRot, oldBody = entity.yBodyRotO;
    endurance$ledge =
        entity instanceof AbstractClientPlayer player
            ? LedgeAnimation.sample(player, partialTick)
            : null;
    boolean gripping = entity instanceof AbstractClientPlayer player && Ropes.gripping(player);
    endurance$rope =
        entity instanceof AbstractClientPlayer player && gripping
            ? RopeClient.animation(player, partialTick)
            : null;
    if (gripping)
      entity.yBodyRot =
          entity.yBodyRotO =
              endurance$rope == null ? entity.getViewYRot(partialTick) : endurance$rope.yaw();
    else if (endurance$ledge != null) entity.yBodyRot = entity.yBodyRotO = endurance$ledge.yaw();
    endurance$restoreArm = null;
    try {
      original.call(entity, yaw, partialTick, matrices, buffers, light);
    } finally {
      try {
        if (endurance$restoreArm != null) endurance$restoreArm.run();
      } finally {
        if (endurance$ledge != null || gripping) {
          entity.yBodyRot = body;
          entity.yBodyRotO = oldBody;
        }
        endurance$ledge = previousPose;
        endurance$rope = previousRope;
        endurance$restoreArm = previous;
      }
    }
  }
}
