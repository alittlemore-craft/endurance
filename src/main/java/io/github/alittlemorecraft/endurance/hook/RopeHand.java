package io.github.alittlemorecraft.endurance.hook;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

public final class RopeHand {
  private RopeHand() {}

  private static Vector4f palm;
  private static Vector4f target, leftGrip, rightGrip;
  private static boolean following;
  private static long captured;

  public static void clearTarget() {
    target = leftGrip = rightGrip = null;
    following = false;
  }

  public static void follow(RenderLevelStageEvent event, List<Vec3> points, double index) {
    following = true;
    captured = -1;
    // At steep pitch the exact grip can leave the frustum. Keep the fist
    // on the closest visible part of the same strand without moving it.
    int lower = (int) index;
    Vec3 grip = points.get(lower).lerp(points.get((int) Math.ceil(index)), index - lower);
    double best = 1;
    target = visible(event, grip);
    if (target != null) return;
    for (int step : new int[] {-1, 1}) {
      double walked = 0;
      Vec3 from = grip;
      int first = step > 0 ? lower + 1 : (int) Math.ceil(index) - 1;
      for (int i = first; i >= 0 && i < points.size() && walked < best; i += step) {
        Vec3 to = points.get(i);
        double length = from.distanceTo(to);
        int samples = (int) Math.ceil(length * 24);
        for (int n = 1; n <= samples; n++) {
          double t = (double) n / samples;
          if (walked + length * t >= best) break;
          var clip = visible(event, from.lerp(to, t));
          if (clip != null) {
            // A whole sample can span many pixels next to the camera.
            double start = (n - 1.) / samples;
            for (int k = 0; k < 7; k++) {
              double mid = (start + t) * .5;
              var projected = visible(event, from.lerp(to, mid));
              if (projected == null) start = mid;
              else {
                clip = projected;
                t = mid;
              }
            }
            target = clip;
            best = walked + length * t;
            break;
          }
        }
        walked += length;
        from = to;
      }
    }
  }

  public static void followGrips(
      RenderLevelStageEvent event, Vec3 left, Vec3 right, boolean upright) {
    leftGrip = left == null ? null : visible(event, left, 1.65f, 1.9f);
    rightGrip = right == null ? null : visible(event, right, 1.65f, 1.9f);
    if (leftGrip == null || rightGrip == null) return;
    // When the two grips line up in the view, put the opposite edges of the
    // bar under the inner palm faces. Leave staggered grips on their strand.
    var projection = event.getProjectionMatrix();
    float across = rightGrip.x / rightGrip.w - leftGrip.x / leftGrip.w;
    float rise = (rightGrip.y / rightGrip.w - leftGrip.y / leftGrip.w) / projection.m11();
    // During a vertical hand change the fingers must still cover the strand.
    float edge = (upright ? .069f : .118f) * projection.m00();
    float close = Math.clamp(1 - 12 * rise * rise, 0, 1);
    float spread = Math.clamp(edge - across * .5f, 0, edge) * close;
    leftGrip.x -= spread * leftGrip.w;
    rightGrip.x += spread * rightGrip.w;
  }

  private static Vector4f visible(RenderLevelStageEvent event, Vec3 point) {
    return visible(event, point, 1.10f, .78f);
  }

  private static Vector4f visible(
      RenderLevelStageEvent event, Vec3 point, float width, float height) {
    var offset = point.subtract(event.getCamera().getPosition());
    var clip = new Vector4f(offset.toVector3f(), 1);
    event.getModelViewMatrix().transform(clip);
    event.getProjectionMatrix().transform(clip);
    // Let a partially visible palm leave through the side of the screen with
    // the strand. Clipping at its centre hides the fist while the rope is in view.
    return clip.w > .05f
            && Math.abs(clip.y) <= height * clip.w
            && Math.abs(clip.x) <= width * clip.w
        ? clip
        : null;
  }

  private static Vector3f grip(boolean right) {
    return new Vector3f(right ? .31f : -.31f, -.19f, -.65f);
  }

  // A vertical line at full reach can put the entire fist outside a narrow viewport.
  // Bring the gripped link in with the hand, leaving a line behind the player alone.
  public static Vec3 climbingGrip(RenderLevelStageEvent event, Vec3 point) {
    var camera = event.getCamera().getPosition();
    var view = event.getModelViewMatrix();
    var projection = event.getProjectionMatrix();
    var clip = new Vector4f(point.subtract(camera).toVector3f(), 1);
    view.transform(clip);
    projection.transform(clip);
    if (clip.w < .1f || Math.abs(clip.x) <= .66f * clip.w) return point;
    clip.x = Math.copySign(.66f * clip.w, clip.x);
    var local = HookSocketProjection.worldOffset(projection, view, clip, clip.w);
    if (local == null) return point;
    var shift = camera.add(new Vec3(local)).subtract(point);
    double reach = Math.clamp((clip.w - .10) / .22, 0, 1);
    double limit = .23 * reach * reach * (3 - 2 * reach);
    return point.add(shift.scale(Math.min(1, limit / Math.max(.001, shift.length()))));
  }

  public static Vec3 socket(RenderLevelStageEvent event, Player player) {
    boolean right = player.getMainArm() == HumanoidArm.LEFT;
    var game = Minecraft.getInstance();
    var grip = grip(right);
    Vector4f projection =
        palm != null && player.level().getGameTime() - captured <= 1 && captured >= 0
            ? palm
            : game.gameRenderer.getProjectionMatrix(70).transform(new Vector4f(grip, 1));
    Vector3f offset =
        HookSocketProjection.worldOffset(
            event.getProjectionMatrix(), event.getModelViewMatrix(), projection, -grip.z);
    if (offset == null) offset = grip.rotate(event.getCamera().rotation());
    return event.getCamera().getPosition().add(offset.x, offset.y, offset.z);
  }

  public static void render(RenderHandEvent event) {
    renderHand(event, null, false, 0, 0, 0, null);
  }

  public static void renderGrip(RenderHandEvent event) {
    var player = Minecraft.getInstance().player;
    if (player == null) return;
    boolean right =
        (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND)
            == (player.getMainArm() == HumanoidArm.RIGHT);
    Vector4f clip = right ? rightGrip : leftGrip;
    if (clip != null) renderHand(event, null, right, 0, 0, 0, clip);
  }

  public static void renderPick(
      RenderHandEvent event, Vec3 pose, boolean right, float turn, float pitch, float swing) {
    renderHand(event, pose, right, turn, pitch, swing, null);
  }

  private static void renderHand(
      RenderHandEvent event,
      Vec3 pose,
      boolean pickRight,
      float turn,
      float pitch,
      float swing,
      Vector4f clip) {

    var game = Minecraft.getInstance();
    var player = game.player;
    // If the hanging line is behind the camera, the fist must leave the
    // view with it. The default palm position is only for carrying.
    if (player == null || pose == null && clip == null && following && target == null) return;
    boolean right =
        pose != null || clip != null ? pickRight : player.getMainArm() == HumanoidArm.LEFT;
    int side = right ? 1 : -1;
    var matrices = event.getPoseStack();
    var buffers = event.getMultiBufferSource();
    int light = event.getPackedLight();
    var grip = grip(right);
    boolean onStrand = clip != null || pose == null && target != null;
    if (pose != null) grip.set((float) -pose.x, (float) (pose.y - .10), (float) (-.54 - pose.z));
    else if (onStrand) {
      var view = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(matrices.last().pose());
      var aligned =
          HookSocketProjection.worldOffset(
              RenderSystem.getProjectionMatrix(),
              view,
              clip == null ? target : clip,
              HookSocketProjection.GRIP_DEPTH);
      if (aligned != null) grip = aligned;
    }
    matrices.pushPose();
    try {
      matrices.translate(grip.x, grip.y, grip.z);
      var point =
          new Matrix4f(RenderSystem.getModelViewMatrix())
              .mul(matrices.last().pose())
              .transform(new Vector4f(0, 0, 0, 1));
      if (pose == null && clip == null) {
        palm = RenderSystem.getProjectionMatrix().transform(point);
        captured = following ? -1 : player.level().getGameTime();
      }
      if (!player.isInvisible()) {
        var skin = player.getSkin();
        var renderer = (PlayerRenderer) game.getEntityRenderDispatcher().getRenderer(player);
        var model = renderer.getModel();
        var direction =
            !onStrand
                ? new Vector3f(-side * .4f, .80f, -.75f).normalize()
                : HookSocketProjection.sleeveDirection(grip, side);
        float palmCenter = (skin.model() == PlayerSkin.Model.SLIM ? -.5f : -1f) * side;
        matrices.pushPose();
        matrices.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), direction));
        if (onStrand) {
          var armToClip =
              new Matrix4f(RenderSystem.getProjectionMatrix())
                  .mul(RenderSystem.getModelViewMatrix())
                  .mul(matrices.last().pose());
          float scale = HookSocketProjection.sleeveScale(armToClip);
          matrices.scale(scale, scale, scale);
        }
        if (clip != null) {
          // The fingers close around the support on the inside of each hand.
          float inside = skin.model() == PlayerSkin.Model.SLIM ? 1.19f : 1.63f;
          matrices.translate((side * inside - palmCenter) / 16, -8.92f / 16, 0);
        } else
          matrices.translate(
              -palmCenter / 16,
              -HookSocketProjection.PALM_Y / 16,
              -HookSocketProjection.PALM_Z / 16);
        HookFirstPersonPose.draw(
            HookFirstPersonPose.armPart(
                model, right ? "right_arm" : "left_arm", right ? model.rightArm : model.leftArm),
            matrices,
            buffers,
            RenderType.entitySolid(skin.texture()),
            light);
        if (player.isModelPartShown(
            right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE))
          HookFirstPersonPose.draw(
              HookFirstPersonPose.armPart(
                  model,
                  right ? "right_sleeve" : "left_sleeve",
                  right ? model.rightSleeve : model.leftSleeve),
              matrices,
              buffers,
              RenderType.entityTranslucent(skin.texture()),
              light);
        matrices.popPose();
      }
      if (pose != null) {
        var item = player.getItemInHand(event.getHand());
        var display =
            right
                ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        matrices.mulPose(com.mojang.math.Axis.XP.rotationDegrees(pitch));
        matrices.mulPose(com.mojang.math.Axis.YP.rotationDegrees(turn));
        matrices.mulPose(com.mojang.math.Axis.XP.rotationDegrees(swing));
        drawPick(player, item, display, right, matrices, buffers, light);
      } else if (clip == null && !event.getItemStack().isEmpty()) {
        matrices.translate(.092 * side, -.06, 0);
        matrices.scale(.83f, .83f, .83f);
        var context =
            right
                ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                : ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        game.gameRenderer.itemInHandRenderer.renderItem(
            player, event.getItemStack(), context, !right, matrices, buffers, light);
      }
    } finally {
      matrices.popPose();
    }
  }

  public static void drawPick(
      Player player,
      net.minecraft.world.item.ItemStack item,
      ItemDisplayContext display,
      boolean right,
      PoseStack matrices,
      net.minecraft.client.renderer.MultiBufferSource buffers,
      int light) {
    var game = Minecraft.getInstance();
    // Resolve the active hand model, but use the climbing palm instead of its idle transform.
    var renderer = game.getItemRenderer();
    var model =
        renderer
            .getModel(item, game.level, player, player.getId())
            .applyTransform(display, new PoseStack(), !right);
    matrices.mulPose(com.mojang.math.Axis.YP.rotationDegrees(90));
    if (!model.isGui3d()) {
      // Both sprites put the grip at (3.5, 10.5) in the 16-pixel icon, below the diagonal shaft.
      matrices.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(45));
      matrices.scale(.65f, .65f, .65f);
      matrices.translate(4.5 / 16, 2.5 / 16, 0);
    }
    renderer.render(
        item,
        ItemDisplayContext.NONE,
        false,
        matrices,
        buffers,
        light,
        OverlayTexture.NO_OVERLAY,
        model);
  }
}
