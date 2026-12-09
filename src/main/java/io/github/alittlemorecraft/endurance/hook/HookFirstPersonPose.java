package io.github.alittlemorecraft.endurance.hook;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.compat.EmfHookPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class HookFirstPersonPose {
  private HookFirstPersonPose() {}

  public static boolean usesNativeHand(AbstractClientPlayer player, InteractionHand hand) {
    ItemStack stack = player.getItemInHand(hand);
    if (!(stack.getItem() instanceof HookItem)) return false;
    if (HookClient.deployed(player, stack)) return true;
    var hanging = HookHangingPose.sample(player, 0);
    return hanging != null && hanging.arm() == arm(player, hand);
  }

  private static HumanoidArm arm(AbstractClientPlayer player, InteractionHand hand) {
    return hand == InteractionHand.MAIN_HAND
        ? player.getMainArm()
        : player.getMainArm().getOpposite();
  }

  public static void raise(
      AbstractClientPlayer player,
      ItemStack stack,
      InteractionHand hand,
      float partialTick,
      PoseStack matrices,
      MultiBufferSource buffers,
      int light) {
    if (!(stack.getItem() instanceof HookItem) || player.getItemInHand(hand) != stack) return;
    var hanging = HookHangingPose.sample(player, partialTick);
    HumanoidArm arm = arm(player, hand);
    if (hanging == null || hanging.arm() != arm) return;

    Minecraft game = Minecraft.getInstance();
    boolean right = arm == HumanoidArm.RIGHT;
    int side = right ? 1 : -1;
    float weight = hanging.weight();
    var cameraRotation = new Quaternionf(game.gameRenderer.getMainCamera().rotation()).conjugate();
    Vector3f reach = hanging.reach().toVector3f().rotate(cameraRotation);
    matrices.translate(
        (-side * 0.21F + reach.x * 0.12F) * weight,
        (0.55F + reach.y * 0.14F) * weight,
        -0.07F * weight);
    float scale = 1 - 0.14F * weight;
    matrices.scale(scale, scale, scale);
    if (player.isInvisible()) return;

    ItemDisplayContext context =
        right
            ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
            : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
    var item =
        game.getItemRenderer()
            .getModel(stack, player.level(), player, player.getId() + context.ordinal());
    var itemPose = new PoseStack();
    item.applyTransform(context, itemPose, !right);
    // Center of the wooden handle, 4 model pixels above the base plane.
    Vector3f grip = itemPose.last().pose().transformPosition(0, -0.25F, 0, new Vector3f());
    var renderer = (PlayerRenderer) game.getEntityRenderDispatcher().getRenderer(player);
    var model = renderer.getModel();
    var skin = player.getSkin();
    float palmCenter = (skin.model() == PlayerSkin.Model.SLIM ? -0.5F : -1) * side;
    var forearm = new Vector3f(-side * 0.36F + reach.x * 0.21F, 0.86F, -0.42F);

    matrices.pushPose();
    matrices.translate(grip.x, grip.y, grip.z);
    matrices.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), forearm.normalize()));
    matrices.translate(-palmCenter / 16, -9.4F / 16, -1.35F / 16);
    try {
      draw(
          armPart(model, right ? "right_arm" : "left_arm", right ? model.rightArm : model.leftArm),
          matrices,
          buffers,
          RenderType.entitySolid(skin.texture()),
          light);
      var sleeve = right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE;
      if (player.isModelPartShown(sleeve)) {
        draw(
            armPart(
                model,
                right ? "right_sleeve" : "left_sleeve",
                right ? model.rightSleeve : model.leftSleeve),
            matrices,
            buffers,
            RenderType.entityTranslucent(skin.texture()),
            light);
      }
    } finally {
      matrices.popPose();
    }
    // Turn the shaft across the palm while keeping its contact point fixed.
    var tilt = new Quaternionf().rotationX((float) Math.toRadians(-43 * weight));
    matrices.rotateAround(tilt, grip.x, grip.y, grip.z);
  }

  private static ModelPart armPart(PlayerModel<?> model, String name, ModelPart fallback) {
    if (ModList.get().isLoaded("entity_model_features")
        && ModList.get().isLoaded("entity_texture_features")) {
      return EmfHookPose.firstPersonPart(model, name, fallback);
    }
    return fallback;
  }

  private static void draw(
      ModelPart part,
      PoseStack matrices,
      MultiBufferSource buffers,
      RenderType renderType,
      int light) {
    PartPose saved = part.storePose();
    float xScale = part.xScale;
    float yScale = part.yScale;
    float zScale = part.zScale;
    boolean shown = part.visible;
    part.loadPose(PartPose.ZERO);
    part.visible = true;
    try {
      part.render(matrices, buffers.getBuffer(renderType), light, OverlayTexture.NO_OVERLAY);
    } finally {
      part.loadPose(saved);
      part.xScale = xScale;
      part.yScale = yScale;
      part.zScale = zScale;
      part.visible = shown;
    }
  }
}
