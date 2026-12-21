package io.github.alittlemorecraft.endurance.rope;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

final class RopeTensionTest {
  private RopeTensionTest() {}

  private static final RopeLine.Terrain AIR = (a, b) -> b;

  static void verify() {
    for (boolean reverse : new boolean[] {false, true}) {
      for (int idle : new int[] {0, 100}) {
        vertical(12, 4, reverse, idle);
        vertical(17, 12, reverse, idle);
      }
      secured(reverse);
    }
  }

  private static void pin(RopeLine line, int index, RopeLine.Kind kind) {
    var p = line.at(index);
    line.pin(index, new RopeLine.Support(BlockPos.containing(p), Direction.SOUTH, kind, p));
  }

  private static void vertical(int height, int tail, boolean reverse, int idle) {
    var line = new RopeLine(new UUID(0, 7));
    for (int i = 0; i <= (height + tail) * 2; i++) {
      Vec3 p = new Vec3(0, height - i * .5, .203125);
      line.add(p, p);
    }
    if (reverse) {
      Collections.reverse(line.points);
      Collections.reverse(line.previous);
    }
    int top = reverse ? line.end() : 0, dir = reverse ? -1 : 1;
    int ring = top + dir * height * 2;
    pin(line, top, RopeLine.Kind.ANCHOR);
    pin(line, ring, RopeLine.Kind.RING);
    var rider = new RopeLine.Load(top + dir * height, new Vec3(0, -.06, 0));
    for (int t = 0; t < idle + 300; t++) {
      var before = line.at(ring - dir);
      line.step(t, AIR, t < idle ? List.of() : List.of(rider));
      if (t < idle + 150) continue;
      if (!line.supports.containsKey(ring) || line.at(line.end() - top).y > -tail + .15)
        throw new AssertionError("A still rider above the ring drew in the hanging tail");
      if (line.at(ring - dir).distanceTo(before) > .03 || line.at(ring - dir).y < .45)
        throw new AssertionError("Taut rope jumped or looped below the eye");
    }
  }

  private static void secured(boolean reverse) {
    var line = new RopeLine(new UUID(0, 7));
    for (int i = 0; i <= 66; i++) {
      Vec3 p = new Vec3((reverse ? -1 : 1) * i / 33., Math.abs(i - 33) * .49, 0);
      line.add(p, p);
    }
    pin(line, 0, RopeLine.Kind.ANCHOR);
    pin(line, 66, RopeLine.Kind.ANCHOR);
    for (int t = 0; t < 300; t++)
      line.step(t, AIR, List.of(new RopeLine.Load(33, new Vec3(0, -.06, 0))));
    double length = 0;
    for (int i = 1; i <= line.end(); i++) length += line.at(i).distanceTo(line.at(i - 1));
    if (length > line.units() + .03 || line.at(33).y > 0)
      throw new AssertionError("Loaded span length " + length + " at " + line.at(33));
  }
}
