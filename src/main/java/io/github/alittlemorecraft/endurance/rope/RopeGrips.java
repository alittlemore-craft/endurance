package io.github.alittlemorecraft.endurance.rope;

import java.util.function.DoubleFunction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Material grip locations shared by the player model and the first-person hand pass. */
record RopeGrips(Vec3 left, Vec3 right, float turn) {
  RopeGrips(Vec3 left, Vec3 right) {
    this(left, right, 0);
  }

  private static final double REACH = .74;

  static RopeGrips traverse(
      DoubleFunction<Vec3> line, double index, double end, float yaw, double width, double effort) {
    return traverse(line, index, end, yaw, width, effort, false);
  }

  static RopeGrips traverse(
      DoubleFunction<Vec3> line,
      double index,
      double end,
      float yaw,
      double width,
      double effort,
      boolean upright) {
    if (end <= 0) return new RopeGrips(line.apply(0), line.apply(0));
    // A steep climb uses the full vertical reach. A sideways traverse needs shorter steps.
    int count = Math.max(2, (int) Math.round(end / (upright ? 1.16 : .72)));
    double phase = Math.clamp(index / (end / count) - .5, 0, count - 1);
    int step = Math.min(Mth.floor(phase), count - 2);
    boolean moveLeft = (step & 1) == 0;
    double t = phase - step;

    // The landing point of one stroke is the load-bearing contact for the next.
    // Sample the tangent at each mark so that even on a bend both strokes agree.
    var from = mark(line, end, yaw, count, step);
    var hold = mark(line, end, yaw, count, step + 1);
    var to = mark(line, end, yaw, count, step + 2);
    Vec3 grip = line.apply(hold.index);

    // Sideways, only the lift depends on effort. For an overhand pass keep a
    // finite crossing time even when the player stops halfway through it.
    double side = Math.abs(hold.side);
    double window = Mth.lerp(Math.max(side, effort), .4, 1);
    double pass = Math.clamp(.5 + (t - .5) / window, 0, 1);
    double at = Mth.lerp(pass * pass * (3 - 2 * pass), from.index, to.index);
    Vec3 transfer = line.apply(Math.clamp(at, 0, end));
    Vec3 arc =
        new Vec3((moveLeft ? .42 : -.42) * (1 - side), -.19, .22).yRot(-yaw * Mth.DEG_TO_RAD);
    double lift = 4 * t * (1 - t);
    transfer = transfer.add(arc.scale(width * lift * lift * effort));
    Vec3 left = moveLeft ? transfer : grip;
    Vec3 right = moveLeft ? grip : transfer;
    if (effort < 1) {
      double lateral = Mth.lerp(t, from.side, hold.side);
      double rest = (1 - Math.abs(lateral)) * (1 - effort);
      double half = Math.min(end / 2, .36);
      double center = Math.clamp(index, half, end - half);
      // On a vertical line the arms already approach from opposite shoulders.
      // Spreading both targets on slowdown lifts the loaded hand off the rope.
      Vec3 spread =
          upright
              ? Vec3.ZERO
              : new Vec3(width * .21 * 4 * rest * effort, 0, 0).yRot(-yaw * Mth.DEG_TO_RAD);
      double order = Math.clamp(1 + lateral * 5, -1, 1);
      left = left.lerp(line.apply(center + half * order), rest).add(spread);
      right = right.lerp(line.apply(center - half * order), rest).subtract(spread);
    }
    // Turn the shoulders along an oblique span without following the moving wrist.
    Vec3 axis =
        line.apply(Math.min(end, index + .72))
            .subtract(line.apply(Math.max(0, index - .72)))
            .normalize()
            .yRot(yaw * Mth.DEG_TO_RAD);
    double turn = Mth.lerp(smooth(Math.abs(axis.x) / .46), -62, 62);
    return new RopeGrips(left, right, (float) (axis.x * axis.z * turn));
  }

  private static double smooth(double value) {
    double t = Math.clamp(value, 0, 1);
    return t * t * (3 - 2 * t);
  }

  private record Mark(double index, double side) {}

  private static Mark mark(DoubleFunction<Vec3> line, double end, float yaw, int count, int k) {
    double stride = end / count;
    Vec3 tangent =
        line.apply(Math.min(end, (k + 1) * stride))
            .subtract(line.apply(Math.max(0, (k - 1) * stride)))
            .normalize()
            .yRot(yaw * Mth.DEG_TO_RAD);
    // Reaching a full step down a diagonal span puts the far hand beyond arm's length.
    double across = Math.abs(tangent.x);
    double side = .52 * smooth(across / .46) + .48 * smooth((across - .58) / .34);
    side = Math.copySign(side, tangent.x);
    // Turn the outermost reach inward to leave a full stride between the
    // palms when a sideways stroke starts or finishes at the end of the rope.
    double reach = k == 0 || k == count ? 2 - REACH : REACH;
    double at = (k + ((k & 1) == 0 ? side : -side) * reach) * stride;
    return new Mark(Math.clamp(at, 0, end), side);
  }
}
