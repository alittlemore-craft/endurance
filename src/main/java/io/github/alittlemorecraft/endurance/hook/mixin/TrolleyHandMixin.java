package io.github.alittlemorecraft.endurance.hook.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.rope.RopeClient;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
abstract class TrolleyHandMixin {
  @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
  private void endurance$attachedTrolley(
      LivingEntity owner,
      ItemStack item,
      ItemDisplayContext context,
      HumanoidArm arm,
      PoseStack matrices,
      MultiBufferSource buffers,
      int light,
      CallbackInfo callback) {
    if (!(owner instanceof Player player)) return;
    var handSlot =
        arm == player.getMainArm()
            ? net.minecraft.world.InteractionHand.MAIN_HAND
            : net.minecraft.world.InteractionHand.OFF_HAND;
    if (RopeClient.attachedTrolley(player, item) || RopeClient.occupied(player, handSlot)) {
      callback.cancel();
      return;
    }
    float partial =
        net.minecraft.client.Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    Float facing = RopeClient.pickFacing(player, item, arm == HumanoidArm.RIGHT, partial);
    if (facing == null) return;
    var pose = RopeClient.animation(player, partial);
    if (pose == null) return;
    boolean right = arm == HumanoidArm.RIGHT;
    var layer = (ItemInHandLayer<?, ?>) (Object) this;
    if (!(layer.getParentModel() instanceof PlayerModel<?> model)) return;
    // A short arm can reach its stretch limit before the simulated contact point.
    var hand = new PoseStack();
    (right ? model.rightArm : model.leftArm).translateAndRotate(hand);
    var palm = hand.last().pose().transformPosition(0, 8.5F / 16, 0, new Vector3f());
    var scale = matrices.last().pose().getScale(new Vector3f());
    if (scale.x <= 0 || scale.y <= 0 || scale.z <= 0) return;
    matrices.pushPose();
    try {
      matrices.translate(palm.x, palm.y, palm.z);
      matrices.scale(1 / scale.x, 1 / scale.y, 1 / scale.z);
      matrices.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180 + facing - pose.yaw()));
      matrices.mulPose(
          com.mojang.math.Axis.XP.rotationDegrees(
              180 + RopeClient.pickSwing(player, right, partial)));
      io.github.alittlemorecraft.endurance.hook.RopeHand.drawPick(
          player, item, context, right, matrices, buffers, light);
      callback.cancel();
    } finally {
      matrices.popPose();
    }
  }
}
