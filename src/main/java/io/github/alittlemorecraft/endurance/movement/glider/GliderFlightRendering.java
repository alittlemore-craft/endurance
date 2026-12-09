package io.github.alittlemorecraft.endurance.movement.glider;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.alittlemorecraft.endurance.EnduranceMod;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

@EventBusSubscriber(modid = EnduranceMod.MOD_ID, value = Dist.CLIENT)
public final class GliderFlightRendering
    extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
  private static final Map<GliderTiers.Tier, ModelResourceLocation> OPEN =
      Map.of(
          GliderTiers.Tier.BASIC, openModel("basic"),
          GliderTiers.Tier.WOVEN, openModel("woven"),
          GliderTiers.Tier.REINFORCED, openModel("reinforced"));
  private static final float HAND_DEPTH = -0.49F;
  private static final float HAND_SPREAD = 0.34F;

  private GliderFlightRendering(PlayerRenderer renderer) {
    super(renderer);
  }

  @SubscribeEvent
  public static void registerModels(ModelEvent.RegisterAdditional event) {
    OPEN.values().forEach(event::register);
  }

  @SubscribeEvent
  public static void registerLayers(EntityRenderersEvent.AddLayers event) {
    for (var skin : event.getSkins()) {
      if (event.getSkin(skin) instanceof PlayerRenderer renderer) {
        renderer.addLayer(new GliderFlightRendering(renderer));
      }
    }
  }

  @Override
  public void render(
      PoseStack pose,
      MultiBufferSource buffers,
      int light,
      AbstractClientPlayer player,
      float limbSwing,
      float limbSwingAmount,
      float partialTick,
      float ageInTicks,
      float netHeadYaw,
      float headPitch) {
    if (!GliderFlight.isOpen(player) || player.isInvisible()) return;
    var model = getParentModel();
    boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
    float palm = slim ? 0.5F : 1.0F;
    var right = palm(model.rightArm, -palm);
    var left = palm(model.leftArm, palm);
    var across = new Vector3f(left).sub(right).normalize();
    var grip = right.add(left).mul(0.5F);

    pose.pushPose();
    try {
      // Match both palms after the animation stack has moved the shoulders.
      pose.translate(grip.x, grip.y, grip.z);
      pose.mulPose(new Quaternionf().rotationTo(1, 0, 0, across.x, across.y, across.z));
      pose.mulPose(Axis.ZP.rotationDegrees(180));
      drawCanopy(pose, buffers, light, player.getMainHandItem());
    } finally {
      pose.popPose();
    }
  }

  private static Vector3f palm(ModelPart arm, float lateral) {
    var transform = new PoseStack();
    arm.translateAndRotate(transform);
    return transform.last().pose().transformPosition(new Vector3f(lateral / 16, 8.8F / 16, 0));
  }

  @SubscribeEvent
  public static void firstPerson(RenderHandEvent event) {
    var game = Minecraft.getInstance();
    var player = game.player;
    if (player == null || !GliderFlight.isOpen(player)) return;
    event.setCanceled(true);
    if (event.getHand() != InteractionHand.MAIN_HAND || player.isInvisible()) return;
    var pose = event.getPoseStack();
    var skin = player.getSkin();
    var arms = skin.model() == PlayerSkin.Model.SLIM ? Arms.SLIM : Arms.WIDE;
    float height = 0.42F + 0.022F * sway(player.tickCount + event.getPartialTick());

    pose.pushPose();
    try {
      // The hand pass is camera-relative. Restore pitch to reveal the overhead canopy when looking
      // up.
      pose.mulPose(Axis.XP.rotationDegrees(game.gameRenderer.getMainCamera().getXRot()));
      pose.pushPose();
      pose.translate(0, height, HAND_DEPTH);
      drawCanopy(
          pose, event.getMultiBufferSource(), event.getPackedLight(), player.getMainHandItem());
      pose.popPose();
      drawArm(
          event, player, arms.right(), arms.rightSleeve(), PlayerModelPart.RIGHT_SLEEVE, 1, height);
      drawArm(
          event, player, arms.left(), arms.leftSleeve(), PlayerModelPart.LEFT_SLEEVE, -1, height);
    } finally {
      pose.popPose();
    }
  }

  private static void drawArm(
      RenderHandEvent event,
      AbstractClientPlayer player,
      ModelPart arm,
      ModelPart sleeve,
      PlayerModelPart sleevePart,
      int side,
      float height) {
    // Start the sleeve beyond the edge of the forward view and keep the palm on the bar.
    var forearm = new Vector3f(side * 0.65F, height - 0.36F, HAND_DEPTH + 0.055F);
    var reach = new Vector3f(side * HAND_SPREAD, height, HAND_DEPTH).sub(forearm);
    float length = reach.length();
    reach.div(length);
    var pose = event.getPoseStack();
    var buffers = event.getMultiBufferSource();
    var texture = player.getSkin().texture();
    pose.pushPose();
    try {
      pose.translate(forearm.x, forearm.y, forearm.z);
      pose.mulPose(new Quaternionf().rotationTo(0, 1, 0, reach.x, reach.y, reach.z));
      pose.scale(0.82F, length / (11F / 16F), 0.82F);
      float palm = player.getSkin().model() == PlayerSkin.Model.SLIM ? 0.5F : 1.0F;
      pose.translate((side * palm - arm.x) / 16F, (2 - arm.y) / 16F, -arm.z / 16F);
      int light = event.getPackedLight();
      arm.render(
          pose,
          buffers.getBuffer(RenderType.entitySolid(texture)),
          light,
          OverlayTexture.NO_OVERLAY);
      if (player.isModelPartShown(sleevePart)) {
        sleeve.render(
            pose,
            buffers.getBuffer(RenderType.entityTranslucent(texture)),
            light,
            OverlayTexture.NO_OVERLAY);
      }
    } finally {
      pose.popPose();
    }
  }

  static float gripAngle(float age, float lookPitch) {
    // Reach forward when the pilot looks down so the bar stays in front of the head.
    return -2.34F + Mth.clamp(lookPitch, 0, 75) * 0.0105F - 0.055F * sway(age);
  }

  private static float sway(float age) {
    return Mth.sin(age * 0.16F);
  }

  private static void drawCanopy(
      PoseStack pose, MultiBufferSource buffers, int light, ItemStack stack) {
    var tier = GliderTiers.tier(stack);
    if (tier == null) return;
    var game = Minecraft.getInstance();
    // The model's control bar is centered at (8, 5, 8), below its item origin at (8, 8, 8).
    pose.translate(0, 3F / 16F, 0);
    game.getItemRenderer()
        .render(
            stack,
            ItemDisplayContext.NONE,
            false,
            pose,
            buffers,
            light,
            OverlayTexture.NO_OVERLAY,
            game.getModelManager().getModel(OPEN.get(tier)));
  }

  private static ModelResourceLocation openModel(String tier) {
    return ModelResourceLocation.standalone(GliderTiers.id("item/" + tier + "_glider_open"));
  }

  private record Arms(
      ModelPart right, ModelPart rightSleeve, ModelPart left, ModelPart leftSleeve) {
    private static final Arms SLIM = create(true);
    private static final Arms WIDE = create(false);

    private static Arms create(boolean slim) {
      var model =
          LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64);
      var root = model.bakeRoot();
      return new Arms(
          root.getChild("right_arm"), root.getChild("right_sleeve"),
          root.getChild("left_arm"), root.getChild("left_sleeve"));
    }
  }
}
