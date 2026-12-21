package io.github.alittlemorecraft.endurance.rope;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class RopeContactTest {
  private RopeContactTest() {}

  static void verify() {
    reel();
    throwRange();
    for (boolean reverse : new boolean[] {false, true}) {
      hangingBight(reverse, false);
      hangingBight(reverse, true);
      guide(reverse, false, false, false, false);
      guide(reverse, true, false, false, false);
      guide(reverse, true, true, false, false);
      guide(reverse, true, false, true, false);
      guide(reverse, true, false, true, true);
    }
    unloadedShelf();
    quietCorner();
    for (boolean reverse : new boolean[] {false, true}) {
      slope(reverse);
      pile(reverse);
    }
  }

  private static void unloadedShelf() {
    var terrain = new Steps(20, 0, false);
    var line = start(new Vec3(0, 1.5, 0), 7);
    for (int i = 1; i <= 8; i++) {
      var v = new Vec3(.5 * i, 1.5, -.016 * i);
      line.add(v, v);
    }
    pin(line, 8, RopeLine.Kind.RING);
    for (int i = 1; i <= 8; i++) {
      var v =
          new Vec3(
              4 + .13 * Math.min(i, 3) + .5 * Math.max(i - 3, 0),
              1.5 - (1.445 / 3) * Math.min(i, 3),
              -.128);
      line.add(v, v);
    }
    for (int t = 0; t < 100; t++) {
      if (t >= 25 && t <= 46 && (t - 25) % 7 == 0) line.feed(new Vec3(0, 0, -1));
      line.step(t, terrain, List.of());
      require(
          line.end() - line.supports.lastKey() == 8,
          "Unloaded shelf falsely pulled a half-block through the ring");
    }
  }

  private static void throwRange() {
    var floor = new Steps(20, 0, false);
    for (int units : new int[] {12, 24}) {
      double last = 0;
      for (int charge : new int[] {0, 10, 20}) {
        var line = start(new Vec3(0, 1.55, 0), 7);
        var hand = new Vec3(1.5, 1.55, 0);
        for (int t = 0; t < 130; t++) {
          if (t < units * 3 && t % 3 == 0) line.feed(new Vec3(1, 0, 0));
          line.step(
              t,
              floor,
              t > 100 ? List.of(new RopeLine.Load(line.end(), Vec3.ZERO, hand)) : List.of());
        }
        var tip = line.at(line.end());
        line.throwEnd(line.end(), RopeThrow.impulse(Vec3.directionFromRotation(-20, -90), charge));
        for (int t = 130; t < 230 && line.at(line.end()).y > .056; t++)
          line.step(t, floor, List.of());
        double distance = line.at(line.end()).x - tip.x;
        System.out.println(
            "First landing, stock=" + units + " charge=" + charge + " distance=" + distance);
        require(
            line.at(line.end()).y <= .056 && distance > last, "Charged throw must reach farther");
        if (charge == 0) require(distance < 2.5, "A tap became a hard throw");
        if (charge == 20)
          require(distance > 7 && distance < 9, "Full charge misses the eight-block target");
        last = distance;
      }
    }
  }

  private static void guide(
      boolean reverse, boolean second, boolean fixed, boolean floor, boolean pulled) {
    var terrain = new Steps(floor ? 20 : 3, 0, false);
    var line = start(new Vec3(0, 1.6, 0), 7);
    for (int i = 1; i <= 16; i++) {
      var v =
          new Vec3(
              Math.min(i * .5, 4), Math.max(floor ? .055 : -10, 1.6 - Math.max(0, i - 8) * .5), 0);
      line.add(v, v);
    }
    if (second) pin(line, 4, RopeLine.Kind.RING);
    pin(line, 8, fixed ? RopeLine.Kind.ANCHOR : RopeLine.Kind.RING);
    for (int t = 0; t < 380; t++) {
      if (t >= 100 && t < 124 && t % 3 == 0) line.feed(new Vec3(1, 0, 0));
      if (t == 124 && reverse) {
        Collections.reverse(line.points);
        Collections.reverse(line.previous);
        var supports = new java.util.TreeMap<>(line.supports);
        line.supports.clear();
        supports.forEach((i, s) -> line.pin(line.end() - i, s));
      }
      int tip = reverse && t >= 124 ? 0 : line.end();
      Vec3 hand = new Vec3(4 + Math.clamp(.1 * (t - 124), 0, 11.5), 1.6, 0);
      line.step(
          t,
          terrain,
          pulled && t >= 124 ? List.of(new RopeLine.Load(tip, Vec3.ZERO, hand)) : List.of());
    }
    int tip = reverse ? 0 : line.end();
    int guide = reverse ? line.supports.firstKey() : line.supports.lastKey();
    int tail = Math.abs(tip - guide);
    System.out.println(
        "Tail links="
            + tail
            + " reversed="
            + reverse
            + " two="
            + second
            + " fixed="
            + fixed
            + " floor="
            + floor
            + " pull="
            + pulled);
    require(
        line.units() == 16 && line.supports.size() == (second ? 3 : 2), "Lost hardware or stock");
    require(line.at(guide).equals(new Vec3(4, 1.6, 0)), "Moving strand displaced eye");
    if (fixed || floor && !pulled)
      require(tail == 8, "No pull through a fixed stop or unloaded ring");
    else if (pulled)
      require(line.at(tip).x > 15.4, "Guide prevented walking away with a loose end");
    else
      require(tail == 24 && line.at(tip).y < -10.2, "Added rope did not run through loaded guides");
  }

  private static void pin(RopeLine line, int i, RopeLine.Kind kind) {
    line.pin(
        i, new RopeLine.Support(BlockPos.containing(line.at(i)), Direction.EAST, kind, line.at(i)));
  }

  private static void hangingBight(boolean reversed, boolean fixed) {
    var line = new RopeLine(new UUID(0, 7));
    for (int i = 0; i <= 34; i++) {
      Vec3 v;
      if (i <= 16) v = new Vec3(3 - (i * .18), 3 - i * .32, 0);
      else if (i <= 21) v = new Vec3(.06, -2.12 + (i - 16) * .435, 0);
      else v = new Vec3(.06 - (i - 21) * .5, .055, 0);
      line.add(v, v);
    }
    if (reversed) {
      Collections.reverse(line.points);
      Collections.reverse(line.previous);
    }
    int tip = reversed ? 0 : line.end();
    int rider = reversed ? line.end() - 16 : 16;
    pin(line, line.end() - tip, RopeLine.Kind.KNOT);
    if (fixed) pin(line, tip, RopeLine.Kind.ANCHOR);
    var anchor = line.at(tip);
    var ground = new Steps(0, 0, false);
    var load = List.of(new RopeLine.Load(rider, new Vec3(0, -.06, 0)));
    for (int t = 0; t < 160; t++) {
      line.step(t, ground, load);
      for (int i = 1; i <= line.end(); i++) {
        var a = line.at(i - 1);
        var b = line.at(i);
        require(ground.correction(a, b) == null, "Weighted span crosses the lip");
      }
    }
    System.out.println(
        "Bight reversed="
            + reversed
            + " fixed="
            + fixed
            + " rider="
            + line.at(rider)
            + " tail="
            + line.at(tip));
    if (fixed)
      require(
          line.at(tip).equals(anchor) && line.at(rider).y > -3.2,
          "Second anchor slipped under load");
    else
      require(
          line.at(tip).x > 0 && line.at(rider).y < -4.8,
          "Hanging load failed to draw the tail over the lip");
  }

  private static void quietCorner() {
    var terrain = new Steps(8, 0, true);
    for (int id : new int[] {19, 79, 102}) {
      var line = payout(terrain, 16, id);
      for (int t = 88; t < 128; t++) line.step(t, terrain, List.of());
      var rest = List.copyOf(line.points);
      for (int t = 128; t < 248; t++) {
        line.step(t, terrain, List.of());
        for (int i = 1; i <= line.end(); i++)
          require(
              rest.get(i).distanceTo(line.at(i)) < .06,
              "Unloaded folds crawled across level ground");
      }
      double y = line.at(line.end()).y;
      for (int t = 248; t < 256; t++) line.step(t, (a, b) -> b, List.of());
      require(line.at(line.end()).y < y - .4, "Removing the floor left a pile suspended");
    }
  }

  private static void reel() {
    var line = start(Vec3.ZERO, 19);
    for (int i = 1; i <= 32; i++) {
      Vec3 point = new Vec3(0, -.5 * i, 0);
      line.add(point, point);
    }
    line.reel();
    for (int t = 0; t < 40; t++) {
      line.step(t, (from, to) -> to, List.of());
      require(line.points.getLast().y < -14.9, "One block retrieved caused excess recoil");
    }
  }

  private static RopeLine start(Vec3 point, int id) {
    var line = new RopeLine(new UUID(0, id));
    line.add(point, point);
    line.pin(0, new RopeLine.Support(BlockPos.ZERO, Direction.EAST, RopeLine.Kind.KNOT, point));
    return line;
  }

  private static RopeLine payout(Steps terrain, int length, int id) {
    var line = start(new Vec3(.12, 1.1, .25), id);
    for (int t = 0; t < length * 3 + 40; t++) {
      if (t < length * 3 && t % 3 == 0) line.feed(new Vec3(1, 0, 0));
      line.step(t, terrain, List.of());
    }
    require(line.units() == length, "Lost stock while paying out");
    return line;
  }

  private static void slope(boolean reverse) {
    var terrain = new Steps(2, 2, false);
    var line = payout(terrain, 32, 79);
    if (reverse) {
      Collections.reverse(line.points);
      Collections.reverse(line.previous);
      line.pin(line.end(), line.supports.remove(0));
    }
    int end = reverse ? 0 : line.end();
    line.throwEnd(end, new Vec3(.92, .24, 0));
    double deepest = 0, rise = 0, longest = 0;
    for (int t = 136; t < 496; t++) {
      line.step(t, terrain, List.of());
      double height = line.at(end).y;
      if (height >= 0 && deepest == 0) continue;
      deepest = Math.min(deepest, height);
      rise = Math.max(rise, height - deepest);
      for (int i = 1; i <= line.end(); i++) {
        Vec3 a = line.at(i - 1), b = line.at(i);
        longest = Math.max(longest, a.distanceTo(b));
        require(terrain.correction(a, b) == null, "Crossed a step at tick " + t);
      }
    }
    System.out.println("Stair descent=" + deepest + " rise=" + rise + " longest=" + longest);
    require(deepest < -27 && rise < .65 && longest < .6, "Stepped descent rebounded or stalled");
    require(line.units() == 32, "Lost stock on steps");
  }

  private static void pile(boolean wall) {
    var terrain = new Steps(3, 5, wall);
    var line = payout(terrain, 16, 19);
    double clearance = Double.POSITIVE_INFINITY, bend = 1, length = 0;
    for (int i = 1; i <= line.end(); i++) {
      Vec3 a = line.at(i - 1), b = line.at(i);
      length += a.distanceTo(b);
      if (i < line.end()) {
        double dot = b.subtract(a).normalize().dot(line.at(i + 1).subtract(b).normalize());
        bend = Math.min(bend, dot);
      }
      for (int j = i + 2; j <= line.end(); j++) {
        Vec3 c = line.at(j - 1), d = line.at(j);
        for (int sample = 0; sample <= 16; sample++) {
          Vec3 p = a.lerp(b, sample / 16.);
          Vec3 delta = d.subtract(c);
          double fraction =
              Math.clamp(p.subtract(c).dot(delta) / Math.max(1.e-10, delta.lengthSqr()), 0, 1);
          clearance = Math.min(clearance, p.distanceTo(c.lerp(d, fraction)));
        }
      }
    }
    System.out.println(
        "Pile wall=" + wall + " length=" + length + " gap=" + clearance + " bend=" + bend);
    require(clearance > .109 && bend > -.94 && length > 10, "Packed or crossed folds");
    for (int i = 0; i < 16; i++) {
      line.reel();
      for (int t = 0; t < 3; t++) line.step(88 + 3 * i + t, terrain, List.of());
    }
    require(line.end() == 0, "Corner retrieval did not recover all stock");
  }

  private static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  // Axis-aligned stair solids extend below the entire test. Sweep vertically first.
  private static final class Steps implements RopeLine.Terrain {
    private final List<AABB> boxes = new ArrayList<>();

    Steps(int width, int height, boolean wall) {
      for (int i = 0; i <= height; i++)
        boxes.add(new AABB(-20, -160, -20, width + i, -i, 20).inflate(.055));
      if (wall) boxes.add(new AABB(-20, -160, -20, 25, 4, 0).inflate(.055));
    }

    @Override
    public Vec3 correction(Vec3 a, Vec3 b) {
      for (var box : boxes) {
        Vec3 c = RopeTerrain.separate(a, b, box);
        if (c != null) return c;
      }
      return null;
    }

    @Override
    public Vec3 sweep(Vec3 a, Vec3 b) {
      double x = a.x, y = b.y, z = a.z;
      for (var box : boxes)
        if (x < box.maxX - 1e-7 && z < box.maxZ - 1e-7 && a.y >= box.maxY - 1e-7)
          y = Math.max(y, box.maxY);
      x = b.x;
      for (var box : boxes)
        if (y < box.maxY - 1e-7 && z < box.maxZ - 1e-7 && a.x >= box.maxX - 1e-7)
          x = Math.max(x, box.maxX);
      z = b.z;
      for (var box : boxes)
        if (y < box.maxY - 1e-7 && x < box.maxX - 1e-7 && a.z >= box.maxZ - 1e-7)
          z = Math.max(z, box.maxZ);
      return new Vec3(x, y, z);
    }
  }
}
