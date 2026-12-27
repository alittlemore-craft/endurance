package io.github.alittlemorecraft.endurance.hook.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.ledge.LedgeClient;
import io.github.alittlemorecraft.endurance.rope.RopeClient;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
abstract class LedgeRendererMixin {
  @WrapOperation(
      method = "renderEntity",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
  private void endurance$ledgePosition(
      EntityRenderDispatcher dispatcher,
      Entity entity,
      double x,
      double y,
      double z,
      float yaw,
      float partialTick,
      PoseStack stack,
      MultiBufferSource buffers,
      int light,
      Operation<Void> original,
      @Local(argsOnly = true, ordinal = 0) double cameraX,
      @Local(argsOnly = true, ordinal = 1) double cameraY,
      @Local(argsOnly = true, ordinal = 2) double cameraZ) {
    if (entity instanceof Player player) {
      var pose = LedgeClient.pose(player, partialTick);
      var feet = pose == null ? RopeClient.visualFeet(player, partialTick) : pose.feet();
      if (feet != null) {
        x = feet.x - cameraX;
        y = feet.y - cameraY;
        z = feet.z - cameraZ;
        if (pose != null)
          light = LedgeClient.gripLight(player, light, feet.add(0, player.getEyeHeight(), 0));
      }
    }
    original.call(dispatcher, entity, x, y, z, yaw, partialTick, stack, buffers, light);
  }
}
