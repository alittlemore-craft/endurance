package io.github.alittlemorecraft.endurance.mixin.movement;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.ledge.Ledges;
import io.github.alittlemorecraft.endurance.movement.glider.GliderFlight;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
abstract class GliderHeldItemLayerMixin {
  @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
  private void endurance$freeHandsForGlider(
      LivingEntity entity,
      ItemStack stack,
      ItemDisplayContext context,
      HumanoidArm arm,
      PoseStack pose,
      MultiBufferSource buffers,
      int light,
      CallbackInfo callback) {
    if (entity instanceof Player player && (GliderFlight.isOpen(player) || Ledges.hanging(player)))
      callback.cancel();
  }
}
