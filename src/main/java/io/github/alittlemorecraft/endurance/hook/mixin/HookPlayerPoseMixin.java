package io.github.alittlemorecraft.endurance.hook.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.compat.EmfHookPose;
import io.github.alittlemorecraft.endurance.hook.HookHangingPose;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class HookPlayerPoseMixin<T extends LivingEntity> {
  @Shadow protected EntityModel<T> model;
  @Unique private Runnable endurance$restoreArm;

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
    var pose = HookHangingPose.sample(player, partialTick);
    if (pose != null) {
      endurance$restoreArm =
          ModList.get().isLoaded("entity_model_features")
                  && ModList.get().isLoaded("entity_texture_features")
              ? EmfHookPose.thirdPerson(player, playerModel, partialTick, pose)
              : HookHangingPose.thirdPerson(player, playerModel, partialTick, pose);
    }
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
    endurance$restoreArm = null;
    try {
      original.call(entity, yaw, partialTick, matrices, buffers, light);
    } finally {
      try {
        if (endurance$restoreArm != null) endurance$restoreArm.run();
      } finally {
        endurance$restoreArm = previous;
      }
    }
  }
}
