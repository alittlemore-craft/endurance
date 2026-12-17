package io.github.alittlemorecraft.endurance.mixin.movement;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.movement.glider.GliderFlightRendering;
import io.github.alittlemorecraft.endurance.movement.glider.GliderPatterns;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemRenderer.class)
abstract class GliderPatternMixin {
  @Inject(
      method = "render",
      at =
          @At(
              value = "INVOKE",
              target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V",
              shift = At.Shift.AFTER))
  private void endurance$gripFoldedGlider(
      ItemStack stack,
      ItemDisplayContext context,
      boolean leftHand,
      PoseStack pose,
      MultiBufferSource buffers,
      int light,
      int overlay,
      BakedModel model,
      CallbackInfo callback) {
    if (context.firstPerson()) {
      GliderFlightRendering.folded(stack, context, leftHand, pose, buffers, light, model);
    }
  }

  // Use the model selected by separate_transforms and the exact pose used to draw it.
  @Inject(
      method = "render",
      at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V"))
  private void endurance$renderPattern(
      ItemStack stack,
      ItemDisplayContext context,
      boolean leftHand,
      PoseStack pose,
      MultiBufferSource buffers,
      int light,
      int overlay,
      BakedModel model,
      CallbackInfo callback) {
    GliderPatterns.render(stack, model, pose.last(), buffers, light, overlay);
  }
}
