package io.github.alittlemorecraft.endurance.ledge;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

public final class LedgePlayerPose {
  private LedgePlayerPose() {}

  public static final float OFFER_SCALE = .86F;
  public static final float CLIMB_SCALE = .66F;

  public record Offer(Vector3f shoulder, Vector3f reach) {}

  public static Offer offer(Vec3 target, int side) {
    return armOnRay(target, side * .36F, -.42F, -.30F, .70F, OFFER_SCALE);
  }

  public static Offer climb(Vec3 target, int side, float push) {
    double height = target.y;
    if (height < -.1) height = -.1 + (height + .1) * (.75 - .55 * push);
    Vec3 palm = new Vec3(target.x, height, target.z - .085 - .11 * push);
    return armOnRay(palm, side * (.45F + .09F * push), -.44F, -.15F, .48F, CLIMB_SCALE);
  }

  private static Offer armOnRay(Vec3 target, float x, float y, float z, float depth, float scale) {
    // The hand pass has its own perspective. Follow the contact ray without scaling the sleeve.
    var palm = target.toVector3f().mul(depth / -(float) target.z);
    var reach = new Vector3f(palm).sub(x, y, z).normalize(scale * 11 / 16);
    var shoulder = new Vector3f(palm).sub(reach);
    // As the climber rises past the eye, keep the whole shoulder below the hand frustum.
    float rim = (float) Math.tan(35 * Mth.DEG_TO_RAD);
    float margin = scale * 2.25F / 16 * Mth.sqrt(2 * (1 + rim * rim));
    float excess = shoulder.y - shoulder.z * rim + margin;
    if (excess > 0) {
      // Slide along the viewing ray so the two hands still meet at the same screen coordinate.
      float shift = Math.min(.56F, excess / Math.max(.001F, palm.y - palm.z * rim));
      shoulder.fma(-shift, palm);
      shoulder.y = Math.min(shoulder.y, shoulder.z * rim - margin);
    }
    return new Offer(shoulder, reach);
  }

  private record Saved(ModelPart part, PartPose pose, float x, float y, float z) {
    Saved(ModelPart part) {
      this(part, part.storePose(), part.xScale, part.yScale, part.zScale);
    }

    void restore() {
      part.loadPose(pose);
      part.xScale = x;
      part.yScale = y;
      part.zScale = z;
    }
  }

  public static Runnable apply(PlayerModel<?> model, LedgeAnimation pose, Vec3 modelScale) {
    Saved[] saved = {
      new Saved(model.head), new Saved(model.hat), new Saved(model.body), new Saved(model.jacket),
      new Saved(model.leftArm), new Saved(model.leftSleeve), new Saved(model.rightArm),
          new Saved(model.rightSleeve),
      new Saved(model.leftLeg), new Saved(model.leftPants), new Saved(model.rightLeg),
          new Saved(model.rightPants)
    };
    // The renderer can scale height independently from width, even with a vanilla scale of 1.
    Vec3 scale = new Vec3(16 / modelScale.x, 16 / modelScale.y, 16 / modelScale.z);
    float hip = 12 + pose.crouch() * 16;
    float back = pose.helper() ? 2.5F : 1;
    var body = model.body;
    float height = 12 * Mth.cos(pose.lean());
    body.setPos(
        pose.hipShift() + height * Mth.sin(pose.roll()),
        hip - height * Mth.cos(pose.roll()),
        back - 12 * Mth.sin(pose.lean()));
    body.setRotation(pose.lean(), 0, pose.roll());
    model.jacket.copyFrom(body);
    model.head.setPos(body.x, body.y, body.z);
    model.head.setRotation(
        Mth.clamp(model.head.xRot, -1.2F, 1.2F),
        Mth.clamp(pose.head(), -80, 80) * Mth.DEG_TO_RAD,
        pose.roll() * .35F);
    model.hat.copyFrom(model.head);
    arm(model.leftArm, body, pose, pose.left(), scale, 1);
    arm(model.rightArm, body, pose, pose.right(), scale, -1);
    model.leftSleeve.copyFrom(model.leftArm);
    model.rightSleeve.copyFrom(model.rightArm);
    model.leftLeg.setPos(pose.hipShift() + 1.9F, hip, back);
    model.rightLeg.setPos(pose.hipShift() - 1.9F, hip, back);
    model.leftLeg.setRotation(pose.leftLeg(), -.12F, -.08F - pose.swing());
    model.rightLeg.setRotation(pose.rightLeg(), .12F, .06F + pose.swing() * .42F);
    model.leftPants.copyFrom(model.leftLeg);
    model.rightPants.copyFrom(model.rightLeg);
    return () -> {
      for (var part : saved) part.restore();
    };
  }

  private static void arm(
      ModelPart arm, ModelPart neck, LedgeAnimation pose, Vec3 hand, Vec3 scale, int side) {
    Vec3 local = hand.subtract(pose.feet()).yRot(pose.yaw() * Mth.DEG_TO_RAD).multiply(scale);
    arm.setPos(
        neck.x + side * 5 * Mth.cos(neck.zRot), neck.y + 2 + side * 5 * Mth.sin(neck.zRot), neck.z);
    Vec3 reach = new Vec3(local.x - arm.x, 24 - local.y - arm.y, -local.z - arm.z);
    double length = reach.length();
    // ModelPart applies X first. Resolve the lateral reach without spinning the sleeve around its
    // axis.
    arm.setRotation(
        (float) Math.asin(Mth.clamp(reach.z / Math.max(.001, length), -1, 1)),
        0,
        (float) Math.atan2(-reach.x, reach.y));
    arm.yScale = Mth.clamp((float) length / 10, .72F, 1.26F);
  }
}
