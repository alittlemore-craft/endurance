package io.github.alittlemorecraft.endurance.hook;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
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
  private static Vector4f target;
  private static boolean following;
  private static long captured;

  public static void clearTarget() {
    target = null;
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

  private static Vector4f visible(RenderLevelStageEvent event, Vec3 point) {
    var offset = point.subtract(event.getCamera().getPosition());
    var clip = new Vector4f(offset.toVector3f(), 1);
    event.getModelViewMatrix().transform(clip);
    event.getProjectionMatrix().transform(clip);
    // Let a partially visible palm leave through the side of the screen with
    // the strand. Clipping at its centre hides the fist while the rope is in view.
    return clip.w > .05f && Math.abs(clip.y) <= .78f * clip.w && Math.abs(clip.x) <= 1.10f * clip.w
        ? clip
        : null;
  }

  private static Vector3f grip(boolean right) {
    return new Vector3f(right ? .31f : -.31f, -.19f, -.65f);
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
    var game = Minecraft.getInstance();
    var player = game.player;
    // If the hanging line is behind the camera, the fist must leave the
    // view with it. The default palm position is only for carrying.
    if (player == null || following && target == null) return;
    boolean right = player.getMainArm() == HumanoidArm.LEFT;
    int side = right ? 1 : -1;
    var matrices = event.getPoseStack();
    var buffers = event.getMultiBufferSource();
    int light = event.getPackedLight();
    var grip = grip(right);
    if (target != null) {
      var view = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(matrices.last().pose());
      var aligned =
          HookSocketProjection.worldOffset(
              RenderSystem.getProjectionMatrix(), view, target, -grip.z);
      if (aligned != null) grip = aligned;
    }
    matrices.pushPose();
    try {
      matrices.translate(grip.x, grip.y, grip.z);
      var point =
          new Matrix4f(RenderSystem.getModelViewMatrix())
              .mul(matrices.last().pose())
              .transform(new Vector4f(0, 0, 0, 1));
      palm = RenderSystem.getProjectionMatrix().transform(point);
      captured = following ? -1 : player.level().getGameTime();
      if (!player.isInvisible()) {
        var skin = player.getSkin();
        var renderer = (PlayerRenderer) game.getEntityRenderDispatcher().getRenderer(player);
        var model = renderer.getModel();
        var direction = new Vector3f(-side * .4f, .80f, -.75f).normalize();
        float palmCenter = (skin.model() == PlayerSkin.Model.SLIM ? -.5f : -1f) * side;
        matrices.pushPose();
        matrices.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), direction));
        matrices.translate(-palmCenter / 16, -9.65f / 16, .75f / 16);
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
      if (!event.getItemStack().isEmpty()) {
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
}
