package io.github.alittlemorecraft.endurance.rope;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.alittlemorecraft.endurance.hook.RopeHand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredItem;

/** Ponder owns the clock. Seek and replay can draw any pose without ticking a player. */
final class LessonClimber {
  private static final float SCALE = .84f;
  private PlayerModel<Player> model;
  private boolean slim;

  private static final double PIXEL = SCALE / 16;
  private Limb leftArm, rightArm, leftLeg, rightLeg;

  record Body(Vec3 waist, boolean out, double lean, double turn, double gaze) {
    Vec3 point(double side, double height, double reach) {
      int sign = out ? -1 : 1;
      return waist.add(
          new Vec3(side, height, reach)
              .xRot((float) -lean)
              .yRot((float) turn)
              .multiply(sign, 1, sign));
    }

    Vec3 hip(int side) {
      int sign = out ? -1 : 1;
      return waist.add(new Vec3(sign * side * .105, 0, 0).yRot((float) turn));
    }

    Vec3 hangingFoot(int side, double swing, double tuck) {
      int sign = out ? -1 : 1;
      return waist.add(
          sign * side * .145,
          -.57 + .11 * tuck + .055 * Math.abs(swing),
          sign * (-.12 * tuck + side * .22 * swing));
    }
  }

  void draw(
      PoseStack pose,
      MultiBufferSource buffers,
      Body body,
      Vec3 left,
      Vec3 right,
      Vec3 leftFoot,
      Vec3 rightFoot) {
    var game = Minecraft.getInstance();
    if (game.player == null) return;
    var skin = game.player.getSkin();
    if (model == null || slim != (skin.model() == PlayerSkin.Model.SLIM)) {
      slim = skin.model() == PlayerSkin.Model.SLIM;
      var layer = slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER;
      model = new PlayerModel<>(game.getEntityModels().bakeLayer(layer), slim);
      leftArm = new Limb(32, 48, 48, 48, slim ? 3 : 4, true);
      rightArm = new Limb(40, 16, 40, 32, slim ? 3 : 4, true);
      leftLeg = new Limb(16, 48, 0, 48, 4, false);
      rightLeg = new Limb(0, 16, 0, 32, 4, false);
    }
    var vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(skin.texture()));
    int sign = body.out ? -1 : 1;
    pose.pushPose();
    try {
      pose.translate(body.waist.x, body.waist.y, body.waist.z);
      pose.scale(sign * SCALE, -SCALE, -sign * SCALE);
      pose.mulPose(Axis.YP.rotation((float) -body.turn));
      pose.mulPose(Axis.XP.rotation((float) body.lean));
      pose.translate(0, -.75, 0);
      model.head.setRotation(
          (float) (body.gaze - body.lean), (float) (.5 * Math.sin(body.turn)), 0);
      model.hat.copyFrom(model.head);
      model.body.render(pose, vertices, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
      model.jacket.render(pose, vertices, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
      model.head.render(pose, vertices, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
      model.hat.render(pose, vertices, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
    } finally {
      pose.popPose();
    }
    double shoulder = (slim ? 5.5 : 6) * PIXEL;
    leftArm.draw(pose, vertices, body.point(shoulder, .565, 0), left, sign, 1);
    rightArm.draw(pose, vertices, body.point(-shoulder, .565, 0), right, sign, -1);
    leftLeg.draw(pose, vertices, body.hip(1), leftFoot, sign, 1);
    rightLeg.draw(pose, vertices, body.hip(-1), rightFoot, sign, -1);
  }

  // Cut the two skin layers at the elbow/knee. The palm lies one pixel inside
  // the lower sleeve. The leg target is the sole of the boot.
  private record Limb(ModelPart upper, ModelPart lower, boolean arm) {
    Limb(int x, int y, int outerX, int outerY, int width, boolean arm) {
      this(
          part(x, y, outerX, outerY, width, arm ? -1 : 0),
          part(x, y + 6, outerX, outerY + 6, width, 0),
          arm);
    }

    private static ModelPart part(int x, int y, int outerX, int outerY, int width, int top) {
      var mesh = new MeshDefinition();
      mesh.getRoot()
          .addOrReplaceChild(
              "limb",
              CubeListBuilder.create()
                  .texOffs(x, y)
                  .addBox(-width * .5f, top, -2, width, 6, 4)
                  .texOffs(outerX, outerY)
                  .addBox(-width * .5f, top, -2, width, 6, 4, new CubeDeformation(.25f)),
              PartPose.ZERO);
      return LayerDefinition.create(mesh, 64, 64).bakeRoot().getChild("limb");
    }

    void draw(
        PoseStack pose, VertexConsumer vertices, Vec3 start, Vec3 target, int sign, int side) {
      double length = (arm ? 5 : 6) * PIXEL;
      Vec3 delta = target.subtract(start);
      Vec3 axis = delta.normalize();
      double half = Math.min(length, delta.length() * .5);
      Vec3 pole =
          arm
              ? new Vec3(side * sign * .86, -.92, -.75 * sign)
              : new Vec3(side * sign * .19, 0, sign);
      Vec3 bend = pole.subtract(axis.scale(axis.dot(pole))).normalize();
      Vec3 joint =
          start
              .add(axis.scale(half))
              .add(bend.scale(Math.sqrt(Math.max(0, length * length - half * half))));
      segment(pose, vertices, upper, start, joint, sign);
      segment(pose, vertices, lower, joint, start.add(axis.scale(2 * half)), sign);
    }

    private static void segment(
        PoseStack pose, VertexConsumer vertices, ModelPart part, Vec3 pivot, Vec3 end, int sign) {
      Vec3 d = end.subtract(pivot).multiply(sign, -1, -sign).normalize();
      pose.pushPose();
      try {
        pose.translate(pivot.x, pivot.y, pivot.z);
        pose.scale(sign * SCALE, -SCALE, -sign * SCALE);
        pose.mulPose(Axis.XP.rotation((float) Math.atan2(d.z, d.y)));
        pose.mulPose(Axis.ZP.rotation((float) -Math.asin(Math.clamp(d.x, -1, 1))));
        part.render(pose, vertices, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
      } finally {
        pose.popPose();
      }
    }
  }

  static double ease(double at, double start, double duration) {
    double t = Math.clamp((at - start) / duration, 0, 1);
    return t * t * (3 - 2 * t);
  }

  static void pick(
      PoseStack pose,
      MultiBufferSource buffers,
      Vec3 grip,
      DeferredItem<Item> pick,
      boolean right,
      double windup) {
    var player = Minecraft.getInstance().player;
    if (player == null) return;
    pose.pushPose();
    try {
      pose.translate(grip.x, grip.y, grip.z);
      pose.mulPose(Axis.XP.rotation((float) (-.8 * windup)));
      pose.mulPose(Axis.YP.rotationDegrees(180));
      pose.scale(SCALE, SCALE, SCALE);
      RopeHand.drawPick(
          player,
          pick.toStack(),
          right
              ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
              : ItemDisplayContext.THIRD_PERSON_LEFT_HAND,
          right,
          pose,
          buffers,
          LightTexture.FULL_BRIGHT);
    } finally {
      pose.popPose();
    }
  }
}
