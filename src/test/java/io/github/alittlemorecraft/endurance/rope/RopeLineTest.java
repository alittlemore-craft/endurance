package io.github.alittlemorecraft.endurance.rope;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class RopeLineTest {
  private RopeLineTest() {}

  private static final RopeLine.Terrain AIR = (from, to) -> to;

  public static void main(String[] args) {
    RiderStateTest.verify();
    SuspendedPoseTest.verify();
    for (var face : Direction.Plane.HORIZONTAL) {
      var stroke = PickStroke.mount(face, Vec3.ZERO, .6);
      for (int sign : new int[] {-1, 1}) {
        float yaw = face.getOpposite().toYRot() + sign * 360;
        require(stroke.facesWall(yaw + sign * 45), "Oblique climb was blocked");
        for (int angle : new int[] {46, 90, 180})
          require(!stroke.facesWall(yaw + sign * angle), "Climbing away from " + face);
      }
    }
    extendCutEnd();
    throwsFromGrip();
    RopeVoxelTest.verify();
    RopeContactTest.verify();
    RopeTensionTest.verify();
    FixedSpanTest.verify();
    RopeMotionTest.verify();
    RopeBridgeTest.main(args);
    RopeTraversalTest.verify();
    freeTailAndSwing();
    pickup();
    middleGrip();
    overhang();
    floorPile();
    paidPile();
    carriedTip(false);
    carriedTip(true);
    edgeAndReload();
    fittings();
    fallingSlack(false);
    fallingSlack(true);
    legacyPiton();
    RopeMeshTest.verify();
    split();
    interpolatedCorner();
  }

  private static void extendCutEnd() {
    var line = create(8);
    Vec3 pin = new Vec3(9.1, .5, .5);
    line.pin(
        16, new RopeLine.Support(new BlockPos(10, 0, 0), Direction.WEST, RopeLine.Kind.KNOT, pin));
    line.stoppers.put(12, RopeLine.Stopper.COPPER);
    var login = new net.minecraft.nbt.CompoundTag();
    login.putUUID("line", line.id);
    login.putInt("revision", line.revision);
    login.putDouble("index", 4);
    if (!TetherResume.matches(RopeRoutes.read(RopeRoutes.write(line)), login))
      throw new AssertionError("Lost unchanged support on restart");
    var tail = line.split(8);
    if (TetherResume.matches(line, login) || TetherResume.matches(tail, login))
      throw new AssertionError("Stale attachment after cut");
    var material = List.copyOf(tail.points);
    RopeExtension.add(tail, 0, AIR);
    var restored = RopeRoutes.read(RopeRoutes.write(tail));
    if (!line.stoppers.isEmpty()
        || !restored.stoppers.equals(java.util.Map.of(6, RopeLine.Stopper.COPPER)))
      throw new AssertionError("Lost or duplicated stopper");
    if (!restored.loose(0)
        || !restored.supports.containsKey(10)
        || !restored.points.subList(2, 11).equals(material)
        || restored.units() + line.units() != 9)
      throw new AssertionError("Free head insertion lost support, material or saved length");
  }

  private static RopeLine create(int units) {
    var line = new RopeLine(new java.util.UUID(0, 19));
    var start = new Vec3(1.1, .5, .5);
    line.add(start, start);
    line.pin(0, new RopeLine.Support(BlockPos.ZERO, Direction.EAST, RopeLine.Kind.KNOT, start));
    for (int i = 0; i < units; i++) line.feed(new Vec3(1, 0, 0));
    return line;
  }

  private static double thrownDistance(int index, int ticks) {
    var line = create(10);
    Vec3 from = line.at(index);
    line.throwEnd(index, RopeThrow.impulse(new Vec3(0, 0, 1), ticks));
    line.step(1, AIR, List.of());
    require(line.at(0).equals(line.supports.get(0).pin()), "Throw cannot dislodge a knot");
    return line.at(index).z - from.z;
  }

  private static void throwsFromGrip() {
    double tap = thrownDistance(20, 0);
    double charged = thrownDistance(20, 20);
    double middle = thrownDistance(10, 20);
    double base = thrownDistance(1, 20);
    require(tap > .04 && charged > tap * 1.5, "Charge increases reach");
    require(charged > middle && middle > base * 2 && base > 0, "Grip and both spans limit throw");
  }

  private static void freeTailAndSwing() {
    var line = create(32);
    var start = line.points.getFirst();
    for (int t = 0; t < 200; t++) line.step(t, AIR, List.of());
    var tip = line.points.getLast();
    require(
        start.distanceTo(tip) <= 32.1 && tip.y < start.y - 30,
        "No extension under gravity: " + tip);
    for (int t = 200; t < 230; t++) line.step(t, AIR, List.of());
    require(line.points.getLast().distanceTo(tip) > .01, "Winds move the tip");
    require(line.points.getFirst().equals(start), "Knot cannot drift");
    for (int t = 230; t < 255; t++)
      line.step(t, AIR, List.of(new RopeLine.Load(64, new Vec3(.085, -.06, 0))));
    require(
        line.points.getLast().x > tip.x + 1,
        "Swing input: " + line.points.getLast() + " from " + tip);
    var mid = line.at(16.5);
    var hit = RopeTarget.aim(mid.add(0, 0, -3), new Vec3(0, 0, 1), 4, line.points);
    require(hit != null && Math.abs(hit.index() - 16.5) < .01, "Visible moving segment");
    require(
        RopeTarget.aim(mid.add(0, 0, -3), new Vec3(0, 0, 1), 2, line.points) == null,
        "Out of reach");
  }

  private static void pickup() {
    for (double speed : new double[] {1.1, 0, -.1, -.4})
      require(RopeTarget.fallingRange(speed) == 2, "Ordinary catch gained extra reach");
    require(Math.abs(RopeTarget.fallingRange(-.6) - 2.5) < 1.e-9, "Uneven fall catch ramp");
    for (double speed : new double[] {-.8, -1.2, -3.9})
      require(RopeTarget.fallingRange(speed) == 3, "Fast fall catch exceeded its reach");
    var line = new RopeLine(new java.util.UUID(151, 1));
    var pin = new Vec3(0, 1.55, 4);
    for (int i = 0; i <= 16; i++) {
      Vec3 p =
          new Vec3(Math.sin(Math.PI * i / 8) * .88, Math.max(.075, 1.55 - i * .42), 4 - i * .175);
      line.add(p, p);
    }
    line.pin(0, new RopeLine.Support(BlockPos.ZERO, Direction.NORTH, RopeLine.Kind.KNOT, pin));
    RopeLine.Terrain floor = (from, to) -> to.y < .055 ? new Vec3(to.x, .055, to.z) : to;
    for (int t = 0; t < 110; t++) line.step(t, floor, List.of());
    var hand = new Vec3(.48, 1.575, .516);
    double height = 0, behind = 0;
    for (int t = 110; t < 130; t++) {
      line.step(t, floor, List.of(new RopeLine.Load(line.end(), Vec3.ZERO, hand)));
      for (var point : line.points) {
        height = Math.max(height, point.y - hand.y);
        behind = Math.max(behind, -point.z);
      }
    }
    System.out.println("Pickup overshoot=" + height + " behind player=" + behind);
    require(height < .1 && behind < .1, "Lifting a loose end threw slack past the player");
  }

  private static void middleGrip() {
    var line = create(12);
    Vec3 middle = line.at(0).add(3.5, 0, 0);
    Vec3 tip = middle.add(0, 0, 4);
    for (int t = 0; t < 12; t++) {
      line.step(
          t,
          AIR,
          List.of(new RopeLine.Load(12, Vec3.ZERO, middle), new RopeLine.Load(24, Vec3.ZERO, tip)));
      require(
          line.at(12).distanceTo(middle) < 1.e-6,
          "Grip midspan follows the carrier: " + line.at(12));
      require(line.at(24).distanceTo(tip) < 1.e-6, "Other holder retains the loose end");
      for (int i = 1; i <= line.end(); i++)
        require(line.at(i).distanceTo(line.at(i - 1)) <= .500001, "Stretch between two grips");
    }
    require(
        line.units() == 12 && line.supports.size() == 1, "Holding slack changed deployed stock");
  }

  private static void floorPile() {
    var line = create(10);
    RopeLine.Terrain floor = (from, to) -> to.y < .055 ? new Vec3(to.x, .055, to.z) : to;
    for (int t = 0; t < 140; t++) line.step(t, floor, List.of());
    double visible = 0;
    for (int i = 1; i <= line.end(); i++) visible += line.at(i - 1).distanceTo(line.at(i));
    System.out.println("Deployed ten blocks, visible folds=" + visible);
    require(visible > 6, "The pile collapsed into coincident links: " + visible);
    var old = List.copyOf(line.points);
    for (int t = 140; t < 160; t++) line.step(t, floor, List.of());
    double drift = 0;
    for (int i = 0; i <= line.end(); i++)
      drift = Math.max(drift, old.get(i).distanceTo(line.at(i)));
    System.out.println("Pile drift over one second=" + drift);
    for (int i = 0; i <= line.end(); i++)
      for (int j = i + 2; j <= line.end(); j++)
        require(line.at(i).distanceTo(line.at(j)) > .11, "Coincident folds at " + i + " and " + j);
    require(drift < .14, "Resting pile slides on level ground");
  }

  private static void paidPile() {
    var line = create(0);
    RopeLine.Terrain floor = (from, to) -> to.y < .055 ? new Vec3(to.x, .055, to.z) : to;
    for (int t = 0; t < 240; t++) {
      if (t < 72 && t % 3 == 0) line.feed(new Vec3(1, 0, 0));
      line.step(t, floor, List.of());
    }
    double nearest = Double.POSITIVE_INFINITY;
    for (int i = 1; i <= line.end(); i++) {
      for (int j = i + 2; j <= line.end(); j++) {
        nearest = Math.min(nearest, line.at(i).distanceTo(line.at(j)));
      }
    }
    System.out.println("24 blocks paid in sequence, minimum separation=" + nearest);
    require(nearest > .11, "Paid-out rope folds back into itself");
  }

  private static void overhang() {
    double shortDrop = slideSpeed(2);
    double longDrop = slideSpeed(8);
    require(longDrop > shortDrop, "A longer overhang should pull the same stock faster");
  }

  private static double slideSpeed(int hanging) {
    var line = new RopeLine(new java.util.UUID(151, 3));
    for (int i = 0; i <= 32; i++) {
      int offset = i - 32 + hanging;
      Vec3 p =
          new Vec3(
              offset < 0 ? Math.max(-5, offset * .5) : 0,
              offset > 0 ? -.5 * offset : 0,
              Math.max(0, -offset - 10) * .16);
      line.add(p, p);
    }
    line.pin(0, new RopeLine.Support(BlockPos.ZERO, Direction.UP, RopeLine.Kind.KNOT, line.at(0)));
    RopeLine.Terrain ground =
        new RopeLine.Terrain() {
          @Override
          public Vec3 sweep(Vec3 from, Vec3 to) {
            if (to.x >= 0 || to.y >= 0) return to;
            return from.y >= 0 ? new Vec3(to.x, 0, to.z) : new Vec3(0, to.y, to.z);
          }

          @Override
          public Vec3 correction(Vec3 a, Vec3 b) {
            return RopeTerrain.separate(a, b, new AABB(-20, -20, -20, 0, 0, 20));
          }
        };
    double early = 0, late = 0;
    double lateral = 0;
    for (int t = 0; t < 20; t++) {
      Vec3 old = line.points.getLast();
      line.step(t, ground, List.of());
      Vec3 tip = line.points.getLast();
      require(old.distanceTo(tip) < 1.01, "Unbounded slide");
      lateral = Math.max(lateral, Math.abs(tip.x));
      if (t < 4) early += old.y - tip.y;
      if (t >= 8 && t < 12) late += old.y - tip.y;
    }
    System.out.println(
        "Hanging links="
            + hanging
            + " initial descent="
            + early
            + " later="
            + late
            + " lateral="
            + lateral);
    require(lateral < 1.25, "A falling strand launched sideways");
    require(late > early, "A released strand must accelerate down the edge");
    return late;
  }

  private static void interpolatedCorner() {
    var step = new AABB(0, -1, 0, 1, 0, 1).inflate(.055);
    RopeLine.Terrain terrain =
        new RopeLine.Terrain() {
          @Override
          public Vec3 sweep(Vec3 a, Vec3 b) {
            return b;
          }

          @Override
          public Vec3 correction(Vec3 a, Vec3 b) {
            return RopeTerrain.separate(a, b, step);
          }
        };
    Vec3 top = new Vec3(.2, .055, .5), side = new Vec3(-.055, -.2, .5);
    for (int i = 0; i <= 10; i++) {
      var points =
          new java.util.ArrayList<>(List.of(new Vec3(-.2, .3, .5), top.lerp(side, i / 10.)));
      RopeTerrain.resolve(points, at -> at == 0, terrain, null);
      require(
          terrain.correction(points.getFirst(), points.getLast()) == null,
          "Thickness crosses step at " + i);
    }
    var carry = new RopeCarry(Vec3.ZERO, 2, new Vec3(3, 0, 0), 2);
    var far = new Vec3(4, 0, 0);
    require(carry.correction(far, far).equals(Vec3.ZERO), "Pickup moved standing player");
    var still = new Vec3(1.5, 0, 0);
    require(
        carry.correction(still, still.add(.2, 0, 0)).equals(Vec3.ZERO), "Slack resists walking");
    require(carry.correction(still, Vec3.ZERO).x == 1, "Other anchor did not limit travel");
  }

  private static void carriedTip(boolean reversed) {
    var line = new RopeLine(new java.util.UUID(151, 1));
    var knot = new Vec3(.5, 1.55, .5);
    for (int i = 0; i <= 16; i++) {
      int link = reversed ? 16 - i : i;
      var position = knot.add(link * .18, -Math.min(1.55, link * .34), 0);
      line.add(position, position);
    }
    line.pin(
        reversed ? line.end() : 0,
        new RopeLine.Support(BlockPos.ZERO, Direction.EAST, RopeLine.Kind.KNOT, knot));
    RopeLine.Terrain floor = (from, to) -> to.y < 0 ? new Vec3(to.x, 0, to.z) : to;
    double gap = 0, sag = 0, stretch = 0, rebound = 0;
    for (int t = 0; t < 70; t++) {
      if (!reversed && t == 49) line.reel();
      int held = reversed ? 0 : line.end();
      var hand = knot.add(Math.clamp(3 + .2 * t, 3, 8) - Math.clamp((t - 40) * .2, 0, 2), 0, 0);
      line.step(t, floor, List.of(new RopeLine.Load(held, Vec3.ZERO, hand)));
      gap = Math.max(gap, line.at(held).distanceTo(hand));
      for (int i = 1; i <= line.end(); i++) {
        stretch = Math.max(stretch, line.at(i).distanceTo(line.at(i - 1)) - .5);
        if (t >= 49) rebound = Math.max(rebound, line.at(i).y - knot.y);
        if (t >= 25 && t <= 40)
          sag =
              Math.max(sag, line.at(i).distanceTo(knot.lerp(hand, (reversed ? 16 - i : i) / 16.)));
      }
      require(line.at(reversed ? line.end() : 0).equals(knot), "Moving the end dislodged its knot");
    }
    System.out.println("Carried tip gap=" + gap + " taut sag=" + sag + " stretch=" + stretch);
    require(rebound < .1, "Walking back launched the strand above both ends: " + rebound);
    require(gap < 1.e-6 && sag < 1.e-5 && stretch < 1.e-6, "A held end must tension the full span");
  }

  private static void edgeAndReload() {
    var line = create(12);
    RopeLine.Terrain terrain =
        new RopeLine.Terrain() {
          @Override
          public Vec3 sweep(Vec3 from, Vec3 to) {
            if (to.x >= 4 || to.y >= 0) return to;
            if (from.y >= 0) return new Vec3(to.x, 0, to.z);
            return new Vec3(4, to.y, to.z);
          }

          @Override
          public Vec3 correction(Vec3 a, Vec3 b) {
            return RopeTerrain.separate(a, b, new AABB(-20, -20, -20, 4, 0, 20));
          }
        };
    for (int t = 0; t < 40; t++) line.step(t, terrain, List.of());
    require(line.points.getLast().y == 0, "Slack rests on the surface: " + line.points.getLast());
    line.throwEnd(line.end(), new Vec3(.88, .27, 0));
    double penetration = 0;
    for (int t = 40; t < 160; t++) {
      line.step(t, terrain, List.of());
      for (int i = 0; i < line.end(); i++) {
        for (int sample = 1; sample < 20; sample++) {
          Vec3 p = line.at(i + sample / 20.);
          penetration = Math.max(penetration, Math.min(4 - p.x, -p.y));
        }
      }
    }
    System.out.println("Cliff penetration in blocks: " + penetration);
    require(penetration < 1.e-6, "Link crosses rock by " + penetration);
    require(
        line.points.getLast().y < -3, "Thrown end uncoils over the edge: " + line.points.getLast());
    var loaded = RopeRoutes.read(RopeRoutes.write(line));
    require(
        loaded.points.equals(line.points) && loaded.supports.equals(line.supports),
        "Save and reload terrain contact");
    int recovered = 0;
    while (loaded.canReel()) {
      loaded.reel();
      recovered++;
    }
    require(loaded.units() == 0 && recovered == 12, "Full recovery");
  }

  private static void fallingSlack(boolean reversed) {
    var line = new RopeLine(new java.util.UUID(151, 2));
    for (int i = 0; i <= 16; i++) {
      double x = Math.min(10, i) * .3;
      double y =
          i <= 10 ? 1.8 - .98 * Math.sin(i * Math.PI / 10) : Math.max(.075, 1.8 - (i - 10) * .435);
      var p = new Vec3(x, y, i < 10 ? 3.925 : 3.796875 - .16 * (i - 10));
      line.add(p, p);
    }
    if (reversed) {
      java.util.Collections.reverse(line.points);
      java.util.Collections.reverse(line.previous);
    }
    int knot = reversed ? 16 : 0, ring = reversed ? 6 : 10;
    line.pin(
        knot,
        new RopeLine.Support(BlockPos.ZERO, Direction.NORTH, RopeLine.Kind.KNOT, line.at(knot)));
    line.pin(
        ring,
        new RopeLine.Support(
            BlockPos.ZERO.east(3), Direction.NORTH, RopeLine.Kind.RING, line.at(ring)));
    RopeLine.Terrain floor = (from, to) -> to.y < .055 ? new Vec3(to.x, .055, to.z) : to;
    double rise = 0;
    for (int t = 0; t < 60; t++) {
      line.step(t, floor, List.of());
      for (var point : line.points) rise = Math.max(rise, point.y - 1.8);
    }
    System.out.println("Slack rise above ring=" + rise);
    require(rise < .1, "Falling slack jumped above the ring");
  }

  private static void fittings() {
    for (var kind : List.of(RopeLine.Kind.RING, RopeLine.Kind.ANCHOR)) {
      var line = create(10);
      Vec3 pin = line.points.getFirst().add(0, -3, 0);
      line.pin(6, new RopeLine.Support(BlockPos.ZERO.below(3), Direction.EAST, kind, pin));
      for (int i = 1; i < 6; i++) line.points.set(i, line.points.getFirst().add(0, -i * .5, 0));
      for (int i = 7; i <= line.end(); i++) line.points.set(i, pin);
      line.previous.clear();
      line.previous.addAll(line.points);
      line.step(1, AIR, List.of(new RopeLine.Load(3, new Vec3(.22, 0, 0))));
      int after = line.supports.lastKey();
      require(line.points.get(after).equals(pin), "Stable support");
      if (kind == RopeLine.Kind.ANCHOR)
        require(after == 6 && !line.canReel(), "Fixed point stops transfer");
      else require(after > 6 && line.canReel(), "Sliding transfer");
      require(line.units() == 10, "Fitting conserves rope");
      if (kind == RopeLine.Kind.RING) {
        while (line.canReel()) line.reel();
        require(line.units() >= 3 && line.units() <= 4, "Reel stops at taut ring");
        require(line.points.get(line.supports.lastKey()).equals(pin), "Ring remains fixed");
      }
    }
  }

  private static void legacyPiton() {
    var line = create(5);
    var pin = line.points.getFirst();
    line.pin(0, new RopeLine.Support(BlockPos.ZERO, Direction.EAST, RopeLine.Kind.ANCHOR, pin));
    var tag = RopeRoutes.write(line);
    require(RopeRoutes.read(tag).supports.equals(line.supports), "Physical piton reload");
    tag.getList("points", Tag.TAG_COMPOUND).getCompound(0).remove("piton");
    var restored = RopeRoutes.read(tag);
    var support = restored.supports.firstEntry().getValue();
    require(
        support.kind() == RopeLine.Kind.LEGACY_ANCHOR
            && support.pin().equals(pin)
            && restored.points.equals(line.points),
        "Retain a route from before piton blocks");
    require(
        RopeRoutes.read(RopeRoutes.write(restored)).supports.equals(restored.supports),
        "An obstructed old fitting survives another save");
    var ring = tag.getList("points", Tag.TAG_COMPOUND).getCompound(0);
    ring.putString("kind", "RING");
    ring.putDouble("x", 1.075);
    var raised = RopeRoutes.read(tag);
    require(
        Math.abs(raised.points.getFirst().x - 1 - PitonBlock.DEPTH) < 1e-6
            && raised.supports.equals(RopeRoutes.read(RopeRoutes.write(raised)).supports),
        "An old sliding ring clears the wall exactly once");
  }

  private static void split() {
    var line = create(20);
    line.pin(
        30,
        new RopeLine.Support(
            BlockPos.ZERO.below(13),
            Direction.EAST,
            RopeLine.Kind.ANCHOR,
            new Vec3(1.1, -12.5, .5)));
    var tail = line.split(16);
    require(
        line.units() == 8 && tail.units() == 12 && tail.supports.containsKey(14),
        "Cut retains distal support");
    require(line.loose(16) && tail.loose(0), "Two cut ends");
    var loose = tail.split(6);
    require(
        tail.supports.isEmpty() && loose.units() + tail.units() + line.units() == 20,
        "Second cut only dislodges the unsupported span");
  }

  private static void require(boolean condition, String reason) {
    if (!condition) throw new AssertionError(reason);
  }
}
