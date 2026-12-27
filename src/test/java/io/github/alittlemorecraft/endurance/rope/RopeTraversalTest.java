package io.github.alittlemorecraft.endurance.rope;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

final class RopeTraversalTest {
  private RopeTraversalTest() {}

  static void verify() {
    handoff();
    for (int direction : new int[] {-1, 1}) {
      bridge(direction);
      slope(direction);
      fork(direction);
      for (double grip : new double[] {19, 19.034, 18.99, 19.08}) loadedFork(direction, grip);
    }
    var bend =
        shape(
            true,
            new Vec3(.29, .34, 0),
            new Vec3(.68, .02, 0),
            new Vec3(1.18, 0, 0),
            new Vec3(1.23, .5, 0),
            new Vec3(1.23, 1, 0),
            new Vec3(1.23, 1.5, 0));
    check(
        new RopeTraversal().move(bend, 2.04, RopeNetwork.IN | RopeNetwork.RIGHT, 0, false).index()
            < 2,
        "Wrong branch just above a moving low point");
    target();
  }

  private static void handoff() {
    var vertical = shape(false, new Vec3(0, .5, 0), Vec3.ZERO, new Vec3(0, -.5, 0));
    var bridge = shape(true, new Vec3(.5, 0, 0), Vec3.ZERO, new Vec3(-.5, 0, 0));
    for (int keys :
        new int[] {
          RopeNetwork.IN, RopeNetwork.OUT, RopeNetwork.RIGHT, RopeNetwork.IN | RopeNetwork.RIGHT
        }) {
      var line = (keys & RopeNetwork.RIGHT) == 0 ? vertical : bridge;
      var travel = new RopeTraversal();
      travel.waitForNeutral();
      for (int input : new int[] {0, keys, keys}) {
        if (input != 0) travel.receive(input);
        var step = travel.move(line, 1, input, 0, false);
        check(
            !travel.reeling(input)
                && step.index() == 1
                && !step.climbing()
                && step.swing().lengthSqr() == 0,
            "Held input moved a new hand grip before neutral MOVE: " + keys);
      }
      travel.receive(0);
      travel.receive(keys);
      var resumed = travel.move(line, 1, keys, 0, false);
      check(
          keys == RopeNetwork.RIGHT
              ? resumed.swing().lengthSqr() > .99
              : travel.reeling(keys) && resumed.index() != 1,
          "Neutral MOVE did not restore control: " + keys);
    }
  }

  private static RopeLine shape(boolean both, Vec3... points) {
    var line = new RopeLine(new UUID(0, 7));
    for (var p : points) line.add(p, p);
    for (int i : both ? new int[] {0, line.end()} : new int[] {0})
      line.pin(
          i,
          new RopeLine.Support(
              BlockPos.containing(points[i]), Direction.UP, RopeLine.Kind.KNOT, points[i]));
    return line;
  }

  private static void bridge(int direction) {
    var line =
        shape(true, new Vec3(0, .4, -.25 * direction), Vec3.ZERO, new Vec3(0, .4, .25 * direction));
    var travel = new RopeTraversal();
    for (int key :
        new int[] {RopeNetwork.FORWARD, RopeNetwork.BACK, RopeNetwork.LEFT, RopeNetwork.RIGHT}) {
      boolean front = key == RopeNetwork.FORWARD || key == RopeNetwork.BACK;
      int sign = key == RopeNetwork.BACK || key == RopeNetwork.RIGHT ? -direction : direction;
      var step = travel.move(line, 1, key | RopeNetwork.IN, front ? 0 : 90, false);
      check(
          step.swing().lengthSqr() == 0 && !step.climbing() && (step.index() - 1) * sign > .25,
          "Level crossing, inclined arms");
      check(
          travel.move(line, 1, key, 0, false).swing().lengthSqr() == 0,
          "Releasing Shift must not pump");
      travel.move(line, 1, 0, 0, false);
      var swing = travel.move(line, 1, key, 0, false);
      check(swing.index() == 1 && swing.swing().lengthSqr() > .99, "Swing must not travel");
      check(
          travel.move(line, 1, key | RopeNetwork.IN, front ? 90 : 0, false).index() == 1,
          "Perpendicular");
    }
    for (float yaw : new float[] {0, 22.5f, 45, 180}) {
      var input = RopeNetwork.FORWARD | RopeNetwork.LEFT;
      var cross = travel.move(line, 1, input | RopeNetwork.IN, yaw, false);
      check(
          cross.swing().lengthSqr() == 0 && Math.abs(cross.index() - 1) <= .260001,
          "Mixed diagonal");
    }
    check(travel.move(line, 1, RopeNetwork.IN, 0, false).index() == 1, "Shift alone");
    check(travel.move(line, 1, RopeNetwork.OUT, 0, false).index() == 1, "Ctrl alone");
    check(
        travel.move(line, 1, RopeNetwork.IN | RopeNetwork.OUT, 0, false).index() == 1,
        "Conflicting modifiers");
  }

  private static void slope(int direction) {
    var travel = new RopeTraversal();
    for (int angle : new int[] {44, 45, 46}) {
      Vec3 p = new Vec3(0, .3 * Math.tan(Math.toRadians(angle)), .3).scale(direction);
      var line = shape(true, p.reverse(), Vec3.ZERO, p);
      var step = travel.move(line, 1, RopeNetwork.IN, 0, false);
      check((step.index() - 1) * direction == (angle > 45 ? .26 : 0), "Inclination threshold");
      check(step.climbing() == (angle > 45), "Climb cost");
      step = travel.move(line, 1, RopeNetwork.IN | RopeNetwork.FORWARD, 0, false);
      check(step.climbing() && (step.index() - 1) * direction > .25, "Uphill traversal");
    }
  }

  private static void fork(int direction) {
    var line =
        shape(
            false,
            new Vec3(0, .8, -.6 * direction),
            new Vec3(0, .4, -.3 * direction),
            Vec3.ZERO,
            new Vec3(0, .4, .3 * direction),
            new Vec3(0, .8, .6 * direction));
    var travel = new RopeTraversal();
    check(travel.move(line, 2, RopeNetwork.IN, 0, false).index() == 2, "No implicit arm choice");
    for (int sign : new int[] {-1, 1}) {
      var down = travel.move(line, 2 + .1 * sign, RopeNetwork.OUT, 0, false);
      check(down.index() == 2 && !down.climbing(), "Clamp to bottom");
      check(travel.move(line, 2, RopeNetwork.OUT, 0, false).index() == 2, "No descent past bottom");
      var up =
          travel.move(line, 2, RopeNetwork.IN | RopeNetwork.FORWARD, sign == 1 ? 0 : 180, false);
      check(up.climbing() && (up.index() - 2) * direction * sign > .25, "Select arm by movement");
    }
  }

  private static void loadedFork(int direction, double grip) {
    var points = new Vec3[29];
    for (int i = 0; i <= 28; i++) {
      int j = direction == 1 ? i : 28 - i;
      points[i] = new Vec3(3.0 * j / 28, Math.max(5 - j * .48, -(28 - j) * .48), 0);
    }
    var line = shape(true, points);
    var travel = new RopeTraversal();
    double index = direction == 1 ? grip : 28 - grip;
    double start = index;
    for (int t = -318; t < 106; t++) {
      int keys =
          t >= 35 && t < 57
              ? RopeNetwork.IN | RopeNetwork.LEFT
              : t >= 61 && t < 81
                  ? RopeNetwork.OUT
                  : t >= 84 ? RopeNetwork.IN | RopeNetwork.RIGHT : 0;
      double next = travel.move(line, index, keys, 0, false).index();
      if (t >= 84)
        check((next - index) * direction <= 0, "Reversed while climbing out of a U at tick " + t);
      index = next;
      if (t == 58) check((index - start) * direction > 3, "First arm");
      if (t == 82) check(Math.abs(index - start) < 1.5, "Return to bottom");
      line.step(
          t + 318,
          (a, b) -> b,
          t < 18 ? List.of() : List.of(new RopeLine.Load(index, new Vec3(0, -.06, 0))));
    }
    check((index - start) * direction < -2, "Second arm");
  }

  private static void target() {
    var p = new Vec3(0, 0, .5);
    var points = List.of(p, p.add(0, 1, 0), p.add(0, 1, 1), p.add(0, 0, 1));
    var eye = new RopeNetwork.Fitting(1, RopeLine.Kind.RING, BlockPos.ZERO, Direction.NORTH);
    var hit = RopeTarget.across(Vec3.ZERO, new Vec3(0, 0, 1), 2, points, List.of(eye), .2);
    check(hit != null && hit.index() == 3, "Current strand hid target across eye");
    check(
        RopeTarget.across(Vec3.ZERO, new Vec3(0, 0, 1), 2, points, List.of(), .2) == null,
        "Same span should release");
    check(
        !RopeTarget.separated(List.of(1), .2, 1) && RopeTarget.separated(List.of(1), 1.2, .2),
        "Fitting boundary");
  }

  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }
}
