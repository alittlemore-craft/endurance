package io.github.alittlemorecraft.endurance.movement.glider;

import io.github.alittlemorecraft.endurance.EnduranceMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.asm.enumextension.EnumProxy;
import net.neoforged.neoforge.client.IArmPoseTransformer;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

@EventBusSubscriber(modid = EnduranceMod.MOD_ID, value = Dist.CLIENT)
public final class GliderPresentation {
  public static final EnumProxy<HumanoidModel.ArmPose> ARMS =
      new EnumProxy<>(
          HumanoidModel.ArmPose.class, true, (IArmPoseTransformer) GliderPresentation::holdCanopy);

  private static boolean useHandled;

  private GliderPresentation() {}

  @SubscribeEvent
  public static void releaseUse(ClientTickEvent.Post event) {
    if (!Minecraft.getInstance().options.keyUse.isDown()) useHandled = false;
  }

  @SubscribeEvent
  public static void toggle(InputEvent.InteractionKeyMappingTriggered event) {
    var minecraft = Minecraft.getInstance();
    var player = minecraft.player;
    if (!event.isUseItem()
        || event.getHand() != InteractionHand.MAIN_HAND
        || player == null
        || !GliderTiers.isGlider(player.getMainHandItem())) return;
    if (!useHandled && !GliderFlight.acceptsInput(player)) return;

    event.setCanceled(true);
    event.setSwingHand(false);
    if (useHandled || minecraft.gameMode == null) return;
    useHandled = minecraft.options.keyUse.isDown();
    minecraft.gameMode.useItem(player, InteractionHand.MAIN_HAND);
  }

  @SubscribeEvent
  public static void colors(RegisterColorHandlersEvent.Item event) {
    event.register(
        (stack, layer) -> color(stack, layer, GliderTiers.Tier.BASIC), GliderTiers.BASIC.get());
    event.register(
        (stack, layer) -> color(stack, layer, GliderTiers.Tier.WOVEN), GliderTiers.WOVEN.get());
    event.register(
        (stack, layer) -> color(stack, layer, GliderTiers.Tier.REINFORCED),
        GliderTiers.REINFORCED.get());
  }

  private static int color(ItemStack stack, int layer, GliderTiers.Tier tier) {
    return layer == 0 ? DyedItemColor.getOrDefault(stack, tier.undyedColor) : -1;
  }

  @SubscribeEvent
  public static void extensions(RegisterClientExtensionsEvent event) {
    event.registerItem(
        new IClientItemExtensions() {
          @Override
          public HumanoidModel.ArmPose getArmPose(
              LivingEntity entity, InteractionHand hand, ItemStack stack) {
            return entity instanceof Player player
                    && hand == InteractionHand.MAIN_HAND
                    && GliderFlight.isOpen(player)
                ? ARMS.getValue()
                : null;
          }
        },
        GliderTiers.BASIC.get(),
        GliderTiers.WOVEN.get(),
        GliderTiers.REINFORCED.get());
  }

  private static void holdCanopy(HumanoidModel<?> model, LivingEntity player, HumanoidArm arm) {
    float angle = GliderFlightRendering.gripAngle(player.tickCount, player.getXRot());
    model.rightArm.xRot = angle;
    model.leftArm.xRot = angle;
    model.rightArm.yRot = 0;
    model.leftArm.yRot = 0;
    model.rightArm.zRot = 0;
    model.leftArm.zRot = 0;
  }
}
