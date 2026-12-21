package io.github.alittlemorecraft.endurance.rope;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

final class RopeBridgeTest {
  private static final RopeLine.Terrain AIR = (a, b) -> b;

  private RopeBridgeTest() {}

  public static void main(String[] args) {
    for (int sign : new int[] {-1, 1}) {
      bridge(sign);
      pendulum(sign);
      takeUp(sign);
    }
  }

  private static void pin(RopeLine l, int i, RopeLine.Kind kind) {
    l.pin(i, new RopeLine.Support(BlockPos.containing(l.at(i)), Direction.UP, kind, l.at(i)));
  }

  private static RopeLine line(int sign, int end, int eye, double gap) {
    var l = new RopeLine(new UUID(0, 73));
    for (int i = 0; i <= end; i++) {
      int j = sign == 1 ? i : end - i;
      double t = Math.min(1, (double) j / eye);
      var p = new Vec3(gap * t, -3 * Math.sin(t * Math.PI) - Math.max(0, j - eye) * .5, 0);
      l.add(p, p);
    }
    pin(l, sign == 1 ? 0 : end, RopeLine.Kind.ANCHOR);
    pin(l, sign == 1 ? eye : end - eye, eye == end ? RopeLine.Kind.ANCHOR : RopeLine.Kind.RING);
    return l;
  }

  private static void bridge(int sign) {
    var l = line(sign, 42, 42, 13.013);
    for (int t = 0; t < 400; t++) l.step(t, AIR, List.of());
    Vec3 rest = l.at(21);
    if (Math.abs(rest.x - 6.5065) > .24 || rest.y > -6)
      throw new AssertionError("Unbalanced crossing " + rest);
    for (int g : new int[] {21, 14, 28}) {
      int at = sign == 1 ? g : 42 - g;
      var loads = List.of(new RopeLine.Load(at, new Vec3(0, -.06, 0)));
      for (int t = 0; t < 220; t++) l.step(t, AIR, loads);
      if (g == 21 && l.at(at).y > rest.y - .38)
        throw new AssertionError("Rider failed to load bridge " + rest + " to " + l.at(at));
      for (int i = 0; i <= l.end(); i++) {
        if (l.at(i).y < l.at(at).y - .15) throw new AssertionError("Weight left at " + i);
        if (i > 0 && l.at(i).distanceTo(l.at(i - 1)) > .51) throw new AssertionError("Stretch");
      }
    }
    for (int t = 0; t < 400; t++) l.step(t, AIR, List.of());
    if (l.at(21).distanceTo(rest) > .25) throw new AssertionError("No recovery " + l.at(21));
  }

  private static void pendulum(int sign) {
    var l = line(sign, 40, 28, 12);
    int g = sign == 1 ? 14 : 26;
    var rest = List.of(new RopeLine.Load(g, new Vec3(0, -.06, 0)));
    for (int t = 0; t < 200; t++) l.step(t, AIR, rest);
    double z = l.at(g).z;
    double move = 0;
    for (int t = 200; t < 240; t++) {
      l.step(t, AIR, List.of(new RopeLine.Load(g, new Vec3(0, -.06, .085))));
      move = Math.max(move, l.at(g).z - z);
    }
    if (move < .5) throw new AssertionError("Swing suppressed " + move);
  }

  private static void takeUp(int sign) {
    var l = line(sign, 40, 28, 12.17);
    int tip = sign == 1 ? 40 : 0;
    var pull = List.of(new RopeLine.Load(tip, Vec3.ZERO, new Vec3(12.17, -10, 0)));
    for (int t = 0; t < 200; t++) l.step(t, AIR, pull);
    l = RopeRoutes.read(RopeRoutes.write(l));
    if (l.units() != 20 || Math.abs(l.at(tip).y + 7.83) > .015)
      throw new AssertionError("The last fraction of slack was not passed " + l.at(tip));
    for (int t = 0; t < 80; t++) l.step(t, AIR, pull);
    if (Math.abs(l.at(tip).y + 7.83) > .015) throw new AssertionError("Slack after load");
  }
}
