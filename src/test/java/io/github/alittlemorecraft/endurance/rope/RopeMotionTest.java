package io.github.alittlemorecraft.endurance.rope;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

final class RopeMotionTest {
  private static final RopeLine.Terrain AIR = (a, b) -> b;

  private RopeMotionTest() {}

  static void verify() {
    cutBeforeRiderUpdate();
    for (int length : new int[] {35, 70}) fall(length);
    for (boolean reverse : new boolean[] {false, true}) {
      for (int hold : new int[] {0, 12}) hover(reverse, hold);
      folded(reverse);
      vertical(reverse);
      blend(reverse);
    }
  }

  private static void cutBeforeRiderUpdate() {
    var shortened = view(0, 2, 0);
    var frame = new RopeClient.Frame(shortened, shortened.points(), 0, 1);
    if (frame.contact(8.4, .5f) != null || frame.contact(10, .5f) != null)
      throw new AssertionError("Stale rider still attached after the cut");
    var end = shortened.points().getLast();
    var near = shortened.points().get(7).lerp(end, .75);
    if (!frame.contact(8, .5f).equals(end) || !frame.contact(7.75, .5f).equals(near))
      throw new AssertionError("Cut lost contact on the surviving span");
  }

  private static void fall(int length) {
    var l = new RopeLine(new UUID(0, 65));
    for (int i = 0; i <= length * 2; i++) {
      var p = new Vec3(i * .36, 0, 0);
      l.add(p, p);
    }
    l.pin(0, new RopeLine.Support(BlockPos.ZERO, Direction.UP, RopeLine.Kind.ANCHOR, l.at(0)));
    for (int t = 0; t < 30; t++) {
      double before = l.at(l.end()).y;
      l.step(t, AIR, List.of());
      double after = l.at(l.end()).y;
      if (after >= before || before - after > 2.1)
        throw new AssertionError("Free tip stalled or jumped at " + t);
      if (t == 19 && (after <= -16 || after >= -10))
        throw new AssertionError("First second of free descent: " + after);
      if (after <= -20) return;
    }
    throw new AssertionError("Excessive drag with slack");
  }

  private static void folded(boolean reverse) {
    var l = new RopeLine(new UUID(151, 12));
    for (int i = 0; i <= 48; i++) {
      double x = (reverse ? 48 - i : i) / 12.;
      var p = new Vec3(x, -.49 * Math.min(i, 48 - i), 0);
      l.add(p, p);
      if (i == 0 || i == 48)
        l.pin(
            i,
            new RopeLine.Support(BlockPos.containing(p), Direction.NORTH, RopeLine.Kind.KNOT, p));
    }
    for (int t = 0; t < 80; t++) {
      var tip = l.at(24);
      l.step(t, AIR, List.of());
      if (l.at(24).y > -11 || l.at(24).distanceTo(tip) > .12)
        throw new AssertionError("Unloaded fold launched at " + t + ": " + l.at(24));
    }
  }

  private static void vertical(boolean reverse) {
    var l = new RopeLine(new UUID(0, 65));
    int ring = reverse ? 1 : 69;
    int grip = reverse ? 58 : 12;
    for (int i = 0; i <= 70; i++) {
      var p = new Vec3(0, -.5 * Math.abs(ring - i), 0);
      l.add(p, p);
    }
    l.pin(
        ring, new RopeLine.Support(BlockPos.ZERO, Direction.SOUTH, RopeLine.Kind.RING, Vec3.ZERO));
    for (int t = 0; t < 220; t++) {
      var hand = new Vec3(0, -28.5 + Math.clamp((t - 20) * .375, 0, 22), .35);
      l.step(t, AIR, List.of(new RopeLine.Load(grip, Vec3.ZERO, hand)));
      if (t >= 160 && Math.abs(l.stock(grip, l.supports.firstKey()) - hand.length()) > .05)
        throw new AssertionError(
            "Slack still hanging over the eye at "
                + t
                + " "
                + l.stock(grip, l.supports.firstKey()));
    }
  }

  private static void hover(boolean reverse, int hold) {
    var l = new RopeLine(new UUID(0, 65));
    var eye = new Vec3(19.5, -18.59, 2.15);
    for (int i = 0; i <= 70; i++) {
      int j = reverse ? 70 - i : i;
      Vec3 p =
          j < 12
              ? new Vec3(0, (j - 12) * .5, 0)
              : j > 69 ? eye.add(0, -.5, 0) : Vec3.ZERO.lerp(eye, (j - 12) / 57.);
      l.add(p, p);
    }
    l.pin(
        reverse ? 1 : 69,
        new RopeLine.Support(BlockPos.containing(eye), Direction.SOUTH, RopeLine.Kind.RING, eye));
    int grip = reverse ? 70 - hold : hold;
    Vec3 dest = l.at(grip);
    double peak = 0;
    double min = Double.POSITIVE_INFINITY, max = 0;
    for (int t = -180; t < 400; t++) {
      var old = List.copyOf(l.points);
      var hand = dest.add(0, Math.clamp(t * .38, -22, 0), 0);
      l.step(t, AIR, List.of(new RopeLine.Load(grip, Vec3.ZERO, hand)));
      if (t < 240) continue;
      int ring = l.supports.firstKey();
      if (!eye.equals(l.at(ring)) || l.at(grip).distanceTo(hand) > .01)
        throw new AssertionError(
            "Lost contact "
                + reverse
                + " "
                + hold
                + " "
                + l.at(ring)
                + " "
                + l.at(grip).distanceTo(hand)
                + " "
                + l.stock(grip, ring));
      min = Math.min(min, l.stock(grip, ring));
      max = Math.max(max, l.stock(grip, ring));
      for (int j = 0; j <= l.end(); j++) peak = Math.max(peak, old.get(j).distanceTo(l.at(j)));
    }
    if (max - min > .02 || peak > .06)
      throw new AssertionError("Stopped hand, length range " + (max - min) + ", peak step " + peak);
  }

  private static RopeNetwork.View view(int pin, int rev, double y) {
    var points = new java.util.ArrayList<Vec3>();
    for (int i = 0; i <= 8; i++) points.add(i == pin ? Vec3.ZERO : new Vec3((i - pin) * .4, y, 0));
    return new RopeNetwork.View(
        ResourceLocation.withDefaultNamespace("overworld"),
        new UUID(0, 1),
        rev,
        points,
        List.of(new RopeNetwork.Fitting(pin, RopeLine.Kind.RING, BlockPos.ZERO, Direction.UP)));
  }

  private static void blend(boolean reverse) {
    int eye = reverse ? 3 : 4;
    var before = view(7 - eye, 1, 0);
    var after = view(eye, 2, -.2);
    var previous = new RopeClient.Frame(before, before.points(), 0, 1).previous(after, 1);
    var moving = new RopeClient.Frame(after, previous, 0, 1);
    var mid = moving.positions(.5f);
    var next = view(eye, 2, -.4);
    var continued = new RopeClient.Frame(next, moving.previous(next, .5), .5, 1);
    if (!continued.positions(.5f).equals(mid))
      throw new AssertionError("Early update skipped a frame");
    if (!mid.get(eye).equals(Vec3.ZERO)) throw new AssertionError("Moving eye");
    for (int i : new int[] {0, 2, 6, 8})
      if (mid.get(i).distanceTo(before.points().get(i).lerp(after.points().get(i), .5)) > 1.e-6)
        throw new AssertionError("Skipped interpolation at " + i);
  }
}
