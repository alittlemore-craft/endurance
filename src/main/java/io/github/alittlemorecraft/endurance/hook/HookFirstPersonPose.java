package io.github.alittlemorecraft.endurance.hook;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.compat.EmfHookPose;
import io.github.alittlemorecraft.endurance.compat.EmfHookSupport;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

public final class HookFirstPersonPose {
  private HookFirstPersonPose() {}

  private static AbstractClientPlayer owner;
  private static float extension, last;
  private static boolean extending;
  private static InteractionHand active;
  private static CastPalm castPalm;

  private record CastPalm(HumanoidArm arm, HookItem hook, Matrix4f pose) {}

  static void reset() {
    owner = null;
    castPalm = null;
  }

  private static float reach(AbstractClientPlayer player, InteractionHand hand, float partial) {
    float now = player.tickCount + partial;
    if (owner != player || now < last || now - last > 8) {
      active = null;
      castPalm = null;
      extending = false;
      owner = player;
      extension = 0;
      last = now;
    }
    boolean firing = HookClient.deployed(player, player.getItemInHand(hand));
    if (firing && active != hand) {
      active = hand;
      castPalm = null;
      extension = 0;
      last = now;
    }
    if (hand != active) return 0;
    if (firing != extending) {
      extending = firing;
      last = now;
    }
    extension = Mth.clamp(extension + (firing ? 1 : -1) * Math.max(0, now - last) / 5, 0, 1);
    last = now;
    return extension * extension * (3 - 2 * extension);
  }

  public static boolean usesNativeHand(AbstractClientPlayer player, InteractionHand hand) {
    var held = player.getItemInHand(hand);
    return held.getItem() instanceof HookItem && HookClient.deployed(player, held);
  }

  // Once the head docks, move Punchy's live grip as a unit from the last extended palm.
  public static @Nullable Matrix4f recovery(
      AbstractClientPlayer player,
      HumanoidArm arm,
      ModelPart part,
      PoseStack matrices,
      boolean slim,
      float partial) {
    if (owner != player || castPalm == null || arm != castPalm.arm()) return null;
    float weight = reach(player, active, partial);
    if (weight == 0
        || active == null
        || arm != arm(player, active)
        || !player.getItemInHand(active).is(castPalm.hook())) {
      castPalm = null;
      return null;
    }
    if (extending) return null;
    var view = RenderSystem.getModelViewMatrix();
    var local = new PoseStack();
    part.translateAndRotate(local);
    var live = new Matrix4f(view).mul(matrices.last().pose()).mul(local.last().pose());
    float center = (slim ? -.5f : -1) * (arm == HumanoidArm.RIGHT ? 1 : -1);
    var palm = live.transformPosition(center / 16, 8.23f / 16, 0, new Vector3f());
    var from = live.transformDirection(new Vector3f(0, 1, 0)).normalize();
    var to = castPalm.pose().transformDirection(new Vector3f(0, 1, 0)).normalize();
    var position =
        palm.lerp(castPalm.pose().getTranslation(new Vector3f()), weight, new Vector3f());
    // Align the forearm without inheriting a different model's roll about that axis.
    var turn = new Quaternionf().slerp(new Quaternionf().rotationTo(from, to), weight);
    var transform =
        new Matrix4f(view)
            .invert()
            .translate(position)
            .rotate(turn)
            .scale(Mth.lerp(weight, 1, .76f))
            .translate(-palm.x, -palm.y, -palm.z)
            .mul(view);
    return transform.isFinite() ? transform : null;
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
    if (!(stack.getItem() instanceof HookItem hook)) return;
    var hanging = HookHangingPose.sample(player, partialTick);
    HumanoidArm arm = arm(player, hand);
    if (hanging != null && hanging.arm() != arm) hanging = null;

    Minecraft game = Minecraft.getInstance();
    boolean right = arm == HumanoidArm.RIGHT;
    int side = right ? 1 : -1;
    float weight = reach(player, hand, partialTick);
    lift(matrices, hanging, side, weight);
    Vector3f grip = itemTransform(player, stack, right).grip();
    if (player.isInvisible()) {
      tilt(matrices, grip, weight, side);
      return;
    }
    var renderer = (PlayerRenderer) game.getEntityRenderDispatcher().getRenderer(player);
    var model = renderer.getModel();
    var skin = player.getSkin();
    float palmCenter = (skin.model() == PlayerSkin.Model.SLIM ? -0.5F : -1) * side;
    var forearm =
        new Vector3f(
            -side * Mth.lerp(weight, .72f, .53f),
            Mth.lerp(weight, .54f, .56f),
            Mth.lerp(weight, -.65f, -.98f));

    matrices.pushPose();
    matrices.translate(grip.x, grip.y, grip.z);
    matrices.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), forearm.normalize()));
    if (extending && hand == active) {
      var view = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(matrices.last().pose());
      castPalm = new CastPalm(arm, hook, view);
    }
    float scale = .76f;
    matrices.scale(scale, Mth.lerp(weight, .87f, 1.04f), scale);
    matrices.translate(-palmCenter / 16, -8.23F / 16, 0);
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
    tilt(matrices, grip, weight, side);
  }

  public interface HandRenderer {
    float endurance$equip(InteractionHand hand, float partial);

    void endurance$applyHandPose(PoseStack pose, HumanoidArm arm, float equip, float swing);
  }

  record Motion(float equip, float swing, float lift) {}

  // Vanilla rotates by sin(pi * sqrt(swing)). Keep the cast below 8 degrees in both passes.
  public static float castSwing(float swing) {
    float pulse = Mth.sin(swing * Mth.PI);
    return 0.001F * pulse * pulse;
  }

  // itemUsed resets the hand height even though the same grip stays in the palm.
  public static float gripEquip(float equip) {
    return equip * 0.06F;
  }

  static Motion motion(LocalPlayer player, InteractionHand hand, float partial) {
    var renderer = (HandRenderer) Minecraft.getInstance().gameRenderer.itemInHandRenderer;
    var active = player.swingingArm == null ? InteractionHand.MAIN_HAND : player.swingingArm;
    return new Motion(
        gripEquip(renderer.endurance$equip(hand, partial)),
        active == hand ? castSwing(player.getAttackAnim(partial)) : 0,
        reach(player, hand, partial));
  }

  // The world pass draws the chain before the hand pass can capture this frame's motion.
  static Vector4f socket(
      LocalPlayer player,
      InteractionHand hand,
      float partialTick,
      @Nullable HookHangingPose.ArmPose hanging,
      Motion motion,
      Vector4f socket) {
    boolean right = arm(player, hand) == HumanoidArm.RIGHT;
    int side = right ? 1 : -1;
    var pose = new PoseStack();
    float pitch =
        player.getViewXRot(partialTick) - Mth.lerp(partialTick, player.xBobO, player.xBob);
    float yaw = player.getViewYRot(partialTick) - Mth.lerp(partialTick, player.yBobO, player.yBob);
    pose.mulPose(
        new Quaternionf()
            .rotationX(pitch * 0.1F * Mth.DEG_TO_RAD)
            .rotateY(yaw * 0.1F * Mth.DEG_TO_RAD));
    var renderer = (HandRenderer) Minecraft.getInstance().gameRenderer.itemInHandRenderer;
    renderer.endurance$applyHandPose(pose, arm(player, hand), motion.equip(), motion.swing());
    var model = itemTransform(player, player.getItemInHand(hand), right);
    lift(pose, hanging, side, motion.lift());
    tilt(pose, model.grip(), motion.lift(), side);
    Vector4f point =
        model.pose().last().pose().transform(new Vector4f(socket).sub(0.5F, 0.5F, 0.5F, 0));
    return pose.last().pose().transform(point);
  }

  private static void lift(
      PoseStack matrices, @Nullable HookHangingPose.ArmPose hanging, int side, float weight) {
    Vector3f reach = new Vector3f();
    if (hanging != null) {
      var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
      reach
          .set(hanging.reach().toVector3f())
          .rotate(new Quaternionf(camera.rotation()).conjugate());
    }
    float hangingWeight = hanging == null ? 0 : hanging.weight();
    matrices.translate(
        side * Mth.lerp(weight, -.063F, -.214F + reach.x * side * .095F * hangingWeight),
        Mth.lerp(weight, -.099F, .262F + reach.y * .145F * hangingWeight),
        Mth.lerp(weight, -.012F, -.133F));
  }

  private record HandModel(PoseStack pose, Vector3f grip) {}

  private static HandModel itemTransform(
      AbstractClientPlayer player, ItemStack stack, boolean right) {
    Minecraft game = Minecraft.getInstance();
    ItemDisplayContext context =
        right
            ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
            : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
    var item =
        game.getItemRenderer()
            .getModel(stack, player.level(), player, player.getId() + context.ordinal());
    var itemPose = new PoseStack();
    var rendered = item.applyTransform(context, itemPose, !right);
    // Without Punchy the native hand also carries the assembled sprite.
    boolean assembledSprite = !rendered.isGui3d() && !HookClient.deployed(player, stack);
    float x = assembledSprite ? 4.5F : 8;
    float y = assembledSprite ? 3.5F : 3.84F;
    Vector3f grip =
        itemPose.last().pose().transformPosition((x - 8) / 16, (y - 8) / 16, 0, new Vector3f());
    return new HandModel(itemPose, grip);
  }

  private static void tilt(PoseStack matrices, Vector3f grip, float weight, int side) {
    // Turn the shaft across the palm while keeping its contact point fixed.
    float roll = Mth.lerp(weight, -41f, 10f);
    float pitch = Mth.lerp(weight, -6f, 6f);
    float yaw = Mth.lerp(weight, 9f, 42f);
    var tilt =
        new Quaternionf()
            .rotationZ(side * roll * Mth.DEG_TO_RAD)
            .rotateX(pitch * Mth.DEG_TO_RAD)
            .rotateY(side * yaw * Mth.DEG_TO_RAD);
    matrices.rotateAround(tilt, grip.x, grip.y, grip.z);
  }

  static ModelPart armPart(PlayerModel<?> model, String name, ModelPart fallback) {
    if (EmfHookSupport.isSupported()) {
      return EmfHookPose.firstPersonPart(model, name, fallback);
    }
    return fallback;
  }

  static void draw(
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
