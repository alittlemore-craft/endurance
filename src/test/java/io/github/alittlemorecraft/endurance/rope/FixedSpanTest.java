package io.github.alittlemorecraft.endurance.rope;

import io.github.alittlemorecraft.endurance.rope.RopeNetwork.Action;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class FixedSpanTest {
  private static final RopeLine.Terrain AIR = (a, b) -> b;
  private static final RopeLine.Terrain WALL =
      new RopeLine.Terrain() {
        @Override
        public Vec3 sweep(Vec3 a, Vec3 b) {
          return b;
        }

        @Override
        public Vec3 correction(Vec3 a, Vec3 b) {
          return RopeTerrain.separate(a, b, new AABB(2, -6, -1, 3, 2, 1));
        }
      };

  private FixedSpanTest() {}

  static void verify() {
    carryPress();
    levelStep();
    for (boolean reverse : new boolean[] {false, true}) {
      crossing(reverse);
      swing(reverse);
    }
    var carry = new RopeCarry(Vec3.ZERO, 8);
    var hand = new Vec3(8, 0, 0);
    if (carry.outward(hand, Vec3.ZERO)
        || carry.outward(hand, new Vec3(-.2, 0, 0))
        || carry.outward(hand, new Vec3(0, 0, .1))
        || !carry.outward(hand, new Vec3(.15, 0, 0)))
      throw new AssertionError("Only a step away from the pivot can feed a carried tip");
  }

  private static void levelStep() {
    for (double height : new double[] {8, -8}) {
      var carry = new RopeCarry(new Vec3(0, height, 0), 10);
      var before = new Vec3(6, 0, 0);
      var step = new Vec3(.2, 0, .1);
      var hand = before.add(step);
      var correction = carry.correction(before, hand);
      var result = hand.add(correction);
      if (result.y != 0
          || result.z <= 0
          || Math.abs(result.distanceTo(carry.pivot()) - 10) > 1.e-6
          || carry.tangent(step, correction).y != 0)
        throw new AssertionError("A taut diagonal must limit walking without lifting the feet");
    }
  }

  private static void carryPress() {
    var id = new UUID(0, 22);
    var press = new RopeClient.Feed(id, 2, 10, Action.DROP);
    if (!press.valid(id, 2, true, true, true)
        || press.valid(new UUID(0, 23), 2, true, true, true)
        || press.valid(id, 3, true, true, true)
        || press.valid(id, 2, false, true, true)
        || press.valid(id, 2, true, false, true)
        || press.valid(id, 2, true, true, false))
      throw new AssertionError("Carry press survived cancellation");
    for (int ticks = 1; ticks <= 24; ticks++) {
      boolean paid = press.paying(10 + ticks - 1);
      for (var action : new Action[] {Action.DROP, Action.TIE}) {
        if (paid != (ticks > 4) || press.release(10 + ticks, action) != (paid ? null : action))
          throw new AssertionError("Tap and hold overlapped at " + ticks);
      }
    }
    if (new RopeClient.Feed(id, 2, 10, Action.TIE).release(13, Action.DROP) != Action.TIE)
      throw new AssertionError("A lost target turned into a drop");
  }

  private static RopeLine.Support support(Vec3 point) {
    return new RopeLine.Support(
        BlockPos.containing(point), Direction.UP, RopeLine.Kind.ANCHOR, point);
  }

  private static RopeLine vertical(int units, boolean reverse) {
    var line = new RopeLine(new UUID(0, 19));
    for (int i = 0; i <= units * 2; i++) {
      var point = new Vec3(0, -(reverse ? units * 2 - i : i) * .5, 0);
      line.add(point, point);
    }
    line.pin(reverse ? line.end() : 0, support(Vec3.ZERO));
    return line;
  }

  private static void crossing(boolean reverse) {
    var line = vertical(10, reverse);
    int end = reverse ? 0 : line.end();
    var target = support(new Vec3(6.2, -3, 0));
    var original = List.copyOf(line.points);
    if (FixedSpan.tie(line, end, support(new Vec3(10.1, 0, 0)), AIR) != FixedSpan.Result.SHORT
        || FixedSpan.tie(line, end, target, WALL) != FixedSpan.Result.BLOCKED
        || !line.points.equals(original)
        || !line.loose(end)) throw new AssertionError("Failed tie disturbed held end");
    if (FixedSpan.tie(line, end, target, AIR) != FixedSpan.Result.TIED)
      throw new AssertionError("Could not tie crossing");
    for (int t = 0; t < 150; t++) line.step(t, AIR, List.of());
    if (line.at(10).y >= -2) throw new AssertionError("Early tie lost slack");
    if (FixedSpan.at(line, end).adjust(line, false, WALL) != FixedSpan.Result.BLOCKED
        || line.units() != 10) throw new AssertionError("Reeled through wall");
    int returned = 0;
    for (int i = 0; i < 5; i++) {
      var span = FixedSpan.at(line, (i & 1) == 0 ? 0 : line.end());
      var result = span.adjust(line, false, AIR);
      if (result == FixedSpan.Result.RETURNED) returned++;
      else if (result != FixedSpan.Result.TAUT) throw new AssertionError("Tension stopped early");
    }
    if (line.units() != 7 || returned != 3 || line.supports.size() != 2)
      throw new AssertionError("Wrong number of whole units returned");
    line = RopeRoutes.read(RopeRoutes.write(line));
    var center = target.pin().scale(.5);
    for (int t = 0; t < 70; t++) {
      line.step(
          t,
          AIR,
          t < 20
              ? List.of()
              : List.of(
                  new RopeLine.Load(7, new Vec3(0, -.06, 0)),
                  new RopeLine.Load(10, new Vec3(0, -.06, 0))));
      if (line.at(7).distanceTo(center) > (t < 20 ? .04 : .18))
        throw new AssertionError("Reloaded crossing sagged at " + line.at(7));
    }
    int payAt = reverse ? line.end() : 0;
    if (FixedSpan.at(line, payAt).adjust(line, true, AIR) != FixedSpan.Result.ADDED)
      throw new AssertionError("No payout");
    for (int t = 0; t < 150; t++) line.step(t, AIR, List.of());
    if (line.at(8).y >= -2 || line.units() + returned != 11)
      throw new AssertionError("Missing slack");
    FixedSpan.at(line, 0).adjust(line, false, AIR);
    var tail = line.split(6);
    if (line.units() + tail.units() != 7 || !line.taut.isEmpty() || !tail.taut.isEmpty())
      throw new AssertionError("Cut duplicated paid length or left detached tension");
    var shortLine = vertical(2, reverse);
    var other = support(new Vec3(1, -.7, 0));
    if (FixedSpan.tie(shortLine, reverse ? 0 : 4, other, AIR) != FixedSpan.Result.TIED)
      throw new AssertionError("Short diagonal tie");
    shortLine.step(1, AIR, List.of());
    if (shortLine.at(2).distanceTo(other.pin().scale(.5)) > .04)
      throw new AssertionError("Short diagonal lost tension");
  }

  private static void swing(boolean reverse) {
    double tip = 0, release = 0;
    for (int tail : new int[] {0, 4, 16, 32}) {
      double reach = 0, velocity = 0;
      for (int sign : new int[] {-1, 1}) {
        var line = vertical(16 + tail, reverse);
        int at = reverse ? line.end() - 32 : 32;
        var loads = List.of(new RopeLine.Load(at, new Vec3(sign * .085, -.06, 0)));
        for (int t = 0; t < 20; t++) {
          double before = line.at(at).x;
          line.step(t, AIR, loads);
          if (t == 19) velocity += sign * .5 * (line.at(at).x - before);
        }
        reach += sign * .5 * line.at(at).x;
      }
      System.out.println(
          "Swing reverse="
              + reverse
              + " tail="
              + tail
              + " reach="
              + reach
              + " release="
              + velocity);
      if (tail == 0) {
        tip = reach;
        release = velocity;
      }
      if (reach < 1.8
          || Math.abs(reach - tip) > .2 * tip
          || Math.abs(velocity - release) > .25 * release)
        throw new AssertionError("Free tail changed swing or release momentum at the same radius");
    }
  }
}
