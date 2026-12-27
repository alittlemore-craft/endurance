package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** World-space grips. Only the unloaded pick moves during a pull. */
record PickStroke(Direction face, int beat, Vec3 left, Vec3 right) {
  static final float FACING_LIMIT = 45;

  // Catch, load, pull, push off and settle. Preserve the 0.105 block/tick average.
  private static final double[] TRAVEL = {.05, .06, .155, .17, .09};
  private static final double[] DRAW = {.07, .16, .19, .13, 0};
  private static final double[] SWEEP = {.09, .26, .46, .72, 1};

  static PickStroke mount(Direction face, Vec3 center, double width) {
    var across = inward(face).cross(new Vec3(0, 1, 0)).scale(width * .42);
    return new PickStroke(face, 0, center.subtract(across), center.add(across));
  }

  private static Vec3 inward(Direction face) {
    return Vec3.atLowerCornerOf(face.getOpposite().getNormal());
  }

  float facing() {
    var normal = inward(face);
    return (float) Math.toDegrees(Math.atan2(-normal.x, normal.z));
  }

  boolean facesWall(float yaw) {
    return Math.abs(Mth.wrapDegrees(yaw - facing())) <= FACING_LIMIT;
  }

  PickStroke land(Vec3 hand) {
    return beat == 0
        ? new PickStroke(face, beat, hand, right)
        : new PickStroke(face, beat, left, hand);
  }

  double pace() {
    return TRAVEL[beat % TRAVEL.length];
  }

  boolean strike() {
    return beat % TRAVEL.length == 0;
  }

  PickStroke advance(Vec3 center, double width, Vec3 travel) {
    var normal = inward(face);
    boolean loadLeft = beat < TRAVEL.length;
    var from = loadLeft ? right : left;
    var next = center.add(normal.cross(new Vec3(0, 1, 0)).scale((loadLeft ? .42 : -.42) * width));
    var along = travel.subtract(normal.scale(travel.dot(normal)));
    if (along.length() <= .001) {
      // Plant the raised pick on a pause, without consuming the rest of the stroke.
      next = from.add(normal.scale(center.subtract(from).dot(normal)));
      return new PickStroke(face, beat, loadLeft ? left : next, loadLeft ? next : right);
    }
    int i = beat % TRAVEL.length;
    double ahead = Math.min(.26, width * .44);
    for (int j = i + 1; j < TRAVEL.length; ++j) ahead += TRAVEL[j];
    next = from.lerp(next.add(along.normalize().scale(ahead)), SWEEP[i]);
    // On a traverse the trailing hand must stop before passing the planted wrist.
    var outward = normal.cross(new Vec3(0, 1, 0)).scale(loadLeft ? 1 : -1);
    var support = loadLeft ? left : right;
    double clearance = next.subtract(support).dot(outward);
    next = next.add(outward.scale(Math.max(0, width * .36 - clearance)));
    next = next.add(normal.scale(center.subtract(next).dot(normal) - width * DRAW[i]));
    return new PickStroke(
        face, (beat + 1) % (TRAVEL.length * 2), loadLeft ? left : next, loadLeft ? next : right);
  }
}
