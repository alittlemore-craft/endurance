package io.github.alittlemorecraft.endurance.hook.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.hook.HookClient;
import io.github.alittlemorecraft.endurance.hook.HookFirstPersonPose;
import io.github.alittlemorecraft.endurance.hook.HookItem;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public abstract class HookFirstPersonPoseMixin implements HookFirstPersonPose.HandRenderer {
  @Shadow private float mainHandHeight;
  @Shadow private float oMainHandHeight;
  @Shadow private float offHandHeight;
  @Shadow private float oOffHandHeight;

  @Shadow
  protected abstract void applyItemArmTransform(PoseStack matrices, HumanoidArm arm, float equip);

  @Shadow
  protected abstract void applyItemArmAttackTransform(
      PoseStack matrices, HumanoidArm arm, float swing);

  @Override
  public float endurance$equip(InteractionHand hand, float partial) {
    return 1
        - (hand == InteractionHand.MAIN_HAND
            ? Mth.lerp(partial, oMainHandHeight, mainHandHeight)
            : Mth.lerp(partial, oOffHandHeight, offHandHeight));
  }

  @Override
  public void endurance$applyHandPose(PoseStack pose, HumanoidArm arm, float equip, float swing) {
    // The ordinary item branch of renderArmWithItem translates before rotating the wrist.
    float arc = Mth.sqrt(swing) * Mth.PI;
    int side = arm == HumanoidArm.RIGHT ? 1 : -1;
    pose.translate(
        -side * 0.4F * Mth.sin(arc), 0.2F * Mth.sin(2 * arc), -0.2F * Mth.sin(swing * Mth.PI));
    applyItemArmTransform(pose, arm, equip);
    applyItemArmAttackTransform(pose, arm, swing);
  }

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

  @ModifyVariable(method = "renderArmWithItem", at = @At("HEAD"), argsOnly = true, ordinal = 2)
  private float endurance$hookSwing(float swing, @Local(argsOnly = true) ItemStack stack) {
    return stack.getItem() instanceof HookItem ? HookFirstPersonPose.castSwing(swing) : swing;
  }

  @ModifyVariable(method = "renderArmWithItem", at = @At("HEAD"), argsOnly = true, ordinal = 3)
  private float endurance$hookEquip(
      float equip,
      @Local(argsOnly = true) AbstractClientPlayer player,
      @Local(argsOnly = true) InteractionHand hand,
      @Local(argsOnly = true) ItemStack stack) {
    return stack.getItem() instanceof HookItem && player.getItemInHand(hand).is(stack.getItem())
        ? HookFirstPersonPose.gripEquip(equip)
        : equip;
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
