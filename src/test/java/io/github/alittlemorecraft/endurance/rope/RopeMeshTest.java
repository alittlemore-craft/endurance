package io.github.alittlemorecraft.endurance.rope;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class RopeMeshTest {
  private RopeMeshTest() {}

  private static void floorBends() {
    Vec3 start = new Vec3(-.5, 0, 0), end = new Vec3(0, 0, .5);
    var points = List.of(start, Vec3.ZERO, end);
    var output = new ArrayList<Vec3>();
    for (boolean blocked : new boolean[] {false, true}) {
      output.clear();
      RopeMesh.span(
          output,
          points,
          new RopeLine.Terrain() {
            @Override
            public Vec3 sweep(Vec3 a, Vec3 b) {
              return b;
            }

            @Override
            public Vec3 correction(Vec3 a, Vec3 b) {
              if (b.y < 0) return new Vec3(0, -b.y, 0);
              return blocked
                  ? RopeTerrain.separate(a, b, new AABB(-.5, -1, .02, -.02, 1, .5))
                  : null;
            }
          });
      if (blocked && !output.equals(points)) throw new AssertionError("Cut a solid corner");
      if (!blocked
          && (output.contains(Vec3.ZERO)
              || !start.equals(output.getFirst())
              || !end.equals(output.getLast())))
        throw new AssertionError("Missing rounded bend or moved endpoint");
    }
  }

  private static void roundedGrip() {
    Vec3 bend = Vec3.ZERO;
    var points = List.of(new Vec3(-.5, 0, 0), bend, new Vec3(0, .5, 0), bend, new Vec3(.5, 0, 0));
    var mesh = new RopeMesh((a, b, c, d, color) -> {});
    for (int index : new int[] {1, 3}) {
      var strand = mesh.route(points, List.of(), (a, b) -> b, index);
      var contact = strand.path().get((int) strand.grip());
      if (contact.distanceTo(bend) < .05 || contact.x * (index - 2) <= 0 || contact.y < .04)
        throw new AssertionError("Fist missed its rounded branch: " + contact);
    }
  }

  private static void liftedBend() {
    Vec3 start = new Vec3(-.5, 0, 0), end = new Vec3(-.34, .17, .29);
    Vec3 previous = null;
    for (double height : new double[] {.048, .052, .056, .060}) {
      var path = new ArrayList<Vec3>();
      Vec3 bend = new Vec3(0, height, 0);
      RopeMesh.span(path, List.of(start, bend, end), (a, b) -> b);
      Vec3 middle = path.get(path.size() / 2);
      if (middle.distanceTo(bend) < .04 || previous != null && middle.distanceTo(previous) > .005)
        throw new AssertionError("Lifting slack off the floor pinched a bend");
      previous = middle;
    }
  }

  private static void settlingEye() {
    Vec3 normal = new Vec3(0, 0, 1);
    var mesh = new RopeMesh((a, b, c, d, color) -> {});
    for (boolean reverse : List.of(false, true)) {
      var eye = new RopeMesh.Eye(reverse ? 1 : 2, normal, true, reverse);
      Vec3 previous = null;
      for (int mm = 290; mm <= 505; mm++) {
        Vec3 near = new Vec3(-.03, .146, .416).normalize().scale(mm * .001);
        var points = List.of(new Vec3(-.02, .645, .438), near, Vec3.ZERO, new Vec3(0, -.5, 0));
        var path =
            mesh.route(reverse ? points.reversed() : points, List.of(eye), (a, b) -> b, 0).path();
        if (reverse) path = path.reversed();
        int i = 0;
        while (path.get(i + 1).y > .24) i++;
        Vec3 a = path.get(i), b = path.get(i + 1);
        Vec3 crossing = a.lerp(b, (.24 - a.y) / (b.y - a.y));
        if (previous != null && previous.distanceTo(crossing) > .025)
          throw new AssertionError(
              "Eye approach jumped at " + mm + " mm by " + previous.distanceTo(crossing));
        previous = crossing;
      }
    }
  }

  private static void tetherAtWall() {
    for (double width : new double[] {.498, .6}) {
      for (int side : new int[] {-1, 1}) {
        for (int yaw = 0; yaw < 360; yaw++) {
          var left = new Vec3(1, 0, 0).yRot((float) -Math.toRadians(yaw));
          var exit = RopeMesh.tetherExit(Vec3.ZERO, left, side, width);
          if (exit.dot(left) * side < width * .35)
            throw new AssertionError("Tether crosses the body at yaw " + yaw);
          if (Math.max(Math.abs(exit.x), Math.abs(exit.z)) + .875 / 16 > width / 2 + 1e-7)
            throw new AssertionError("Tether enters wall at yaw " + yaw + ": " + exit);
        }
      }
    }
  }

  private record Edge(Vec3 from, Vec3 to) {}

  private static void closedFittings() {
    for (double radius : new double[] {.112, .066}) {
      var edges = new java.util.HashSet<Edge>();
      var colors = new java.util.HashSet<Integer>();
      var mesh =
          new RopeMesh(
              (a, b, c, d, color) -> {
                colors.add(color);
                for (var edge :
                    List.of(new Edge(a, b), new Edge(b, c), new Edge(c, d), new Edge(d, a)))
                  if (!edges.add(edge))
                    throw new AssertionError("Repeated fitting face at " + edge);
              });
      var axis = new Vec3(.8, .6, 0);
      mesh.eye(new Vec3(6, 80, -7), axis, new Vec3(0, 0, 1), radius, 0xff2d9595);
      if (!colors.equals(java.util.Set.of(0xff2d9595, 0xffeab042)))
        throw new AssertionError("Missing eye or gate");
      checkSeams(edges);
      for (double drop : new double[] {0, radius * 3}) {
        edges.clear();
        mesh.waistband(
            new Vec3(-9, 60, 0),
            axis,
            new Vec3(0, 0, -1),
            new Vec3(.6, -.8, 0),
            radius / .11,
            drop,
            0xff394351);
        checkSeams(edges);
      }
    }
  }

  private static void checkSeams(java.util.Set<Edge> edges) {
    if (edges.isEmpty()) throw new AssertionError("Missing fitting");
    for (var edge : edges)
      if (!edges.contains(new Edge(edge.to, edge.from)))
        throw new AssertionError("Fitting segments must share their seams: " + edge);
  }

  private static void slidingTether() {
    var clips = new ArrayList<TetherEye>();
    var vertices = new ArrayList<Vec3>();
    var mesh = new RopeMesh((a, b, c, d, color) -> vertices.addAll(List.of(a, b, c, d)));
    var up = new Vec3(0, 1, 0);
    for (var along : List.of(up, up.reverse())) {
      var points = List.of(along.reverse(), Vec3.ZERO, along);
      for (double grip : new double[] {0, .01, .99, 1, 1.01, 1.99, 2}) {
        clips.clear();
        mesh.tether(strand -> clips.add(TetherEye.on(strand, grip, along, RiderState.Mode.HAND)));
        var route = mesh.route(points, List.of(), null, -1);
        if (!clips.isEmpty())
          throw new AssertionError("A personal clasp was drawn during rope picking");
        mesh.drawTethers(route);
        if (clips.size() != 1) throw new AssertionError("A clasp moved to a different rope");
        var clip = clips.getFirst();
        if (Math.abs(clip.center().y) > .94 || Math.abs(clip.along().dot(up)) < .999)
          throw new AssertionError("A tether slipped over the rope end");
        if (Math.abs(grip - 1) < .02
            && Math.abs(clip.center().y - ((grip - 1) * along.y - .255)) > 1e-6)
          throw new AssertionError("The climbing clasp rose into the hand");
        for (int metal : new int[] {0xffdce2df, 0xff2d9595}) {
          vertices.clear();
          var lock = clip.draw(mesh, new Vec3(.45, -1, 0), metal);
          if (Math.abs(lock.x - .114) > 1e-6) throw new AssertionError("Strap missed the gate");
          for (int sign : new int[] {-1, 1}) {
            var center = clip.center().add(0, sign * .044, 0);
            if (vertices.stream().noneMatch(p -> Math.abs(p.y - center.y) < .018 && p.x < -.08))
              throw new AssertionError("Missing band on the climbing clasp");
          }
          if (vertices.stream().anyMatch(p -> Math.hypot(p.x, p.z) < .055))
            throw new AssertionError("Personal clasp cuts the braid");
        }
      }
    }
    var bend = List.of(new Vec3(-.5, 0, 0), Vec3.ZERO, new Vec3(0, -.5, 0));
    var strand = mesh.route(bend, List.of(), (a, b) -> null, 1);
    var clip = TetherEye.on(strand, 1, up.reverse(), RiderState.Mode.HAND);
    if (Math.abs(clip.center().x) > 1e-6 || clip.center().y >= -.2 || clip.along().y > -.999)
      throw new AssertionError("Clasp left the rounded strand");
  }

  private static void wrenchOpening() {
    var vertices = new ArrayList<Vec3>();
    var mesh = new RopeMesh((a, b, c, d, color) -> vertices.addAll(List.of(a, b, c, d)));
    var path = List.of(Vec3.ZERO, new Vec3(0, 0, .5), new Vec3(.5, 0, .5));
    var pins = new ArrayList<Vec3>();
    mesh.wrench(.5, (point, axis) -> pins.add(point));
    mesh.route(path, List.of());
    if (!pins.equals(List.of(new Vec3(0, 0, .25))))
      throw new AssertionError("The jaw missed the cable");
    var center = pins.getFirst();
    var inside = vertices.stream().filter(p -> Math.abs(p.z - center.z) < .063).toList();
    if (inside.isEmpty() || inside.stream().anyMatch(p -> Math.abs(p.y) > .5 / 16))
      throw new AssertionError("The cable clipped the wrench jaw");
    vertices.clear();
    mesh.wrench(1, (point, axis) -> pins.add(point));
    var round = mesh.route(path, List.of(), (a, b) -> b, 1);
    if (pins.size() != 2
        || pins.getLast().distanceTo(round.point(1)) > 1e-6
        || pins.getLast().distanceTo(path.get(1)) < .05)
      throw new AssertionError("A rounded bend left the wrench behind");
    for (var cable : List.of(new Vec3(0, .6, .8), new Vec3(0, -1, 0), new Vec3(.6, .8, 0))) {
      vertices.clear();
      mesh.wrench(1, (point, axis) -> pins.add(point));
      mesh.route(List.of(cable.scale(-.5), Vec3.ZERO, cable.scale(.5)), List.of());
      var pose = WrenchPose.at(pins.getLast(), cable);
      var inverse = pose.rotation().conjugate(new org.joml.Quaternionf());
      var jaw =
          vertices.stream()
              .map(v -> v.toVector3f().rotate(inverse))
              .filter(v -> Math.abs(v.z) <= 1.0 / 16 && Math.abs(v.y) < 1.5 / 16)
              .toList();
      if (jaw.isEmpty() || jaw.stream().anyMatch(v -> Math.abs(v.y) > .5 / 16))
        throw new AssertionError("The braid cut through the vertical wrench on " + cable);
    }
  }

  private static void selection() {
    var pin = new Vec3(0, 0, 2);
    var ring = new RopeNetwork.Fitting(1, RopeLine.Kind.RING, BlockPos.ZERO, Direction.NORTH);
    var points = List.of(pin.add(0, -.5, 0), pin, pin.add(0, .5, 0));
    var line =
        new RopeNetwork.View(
            ResourceLocation.withDefaultNamespace("overworld"),
            new UUID(0, 1),
            1,
            points,
            List.of(ring));
    var end = new Vec3(0, 0, 4);
    var aim = new RopeSelection(Vec3.ZERO, end);
    aim.fitting(line, ring, pin);
    var mesh = new RopeMesh((a, b, c, d, color) -> aim.strand(line, a, b, c, d, true));
    mesh.strand(points);
    if (aim.hit() == null || !aim.hit().ring())
      throw new AssertionError("A strand inside the eye hid the sliding ring");
    mesh.strand(List.of(new Vec3(-.5, 0, 1), new Vec3(.5, 0, 1)));
    if (aim.hit() == null || aim.hit().fitting() != null || aim.point().z >= 1)
      throw new AssertionError("Selected a fitting behind the foreground braid");
    var clipped = new RopeSelection(Vec3.ZERO, new Vec3(0, 0, 1.8));
    clipped.fitting(line, ring, pin);
    if (clipped.hit() != null) throw new AssertionError("Picked through a wall");
    var offset = new Vec3(.175, 0, 0);
    var miss = new RopeSelection(offset, end.add(offset));
    miss.fitting(line, ring, pin);
    new RopeMesh((a, b, c, d, color) -> miss.strand(line, a, b, c, d, true)).strand(points);
    if (miss.hit() != null) throw new AssertionError("Picked outside the eye's outline");
    for (var kind : RopeLine.Stopper.values()) {
      var stop = new RopeSelection(Vec3.ZERO, end);
      stop.stopper(line, kind, pin);
      if (stop.hit() == null || stop.hit().stopper() != kind)
        throw new AssertionError("Lost stopper material");
    }
  }

  static void verify() {
    selection();
    wrenchOpening();
    closedFittings();
    slidingTether();
    tetherAtWall();
    settlingEye();
    roundedGrip();
    liftedBend();
    handConnection();
    floorBends();
    var pin = new Vec3(2.35, -.28, 3.25 / 16);
    Vec3 front = new Vec3(0, 0, 1);
    var guide = RopeMesh.thread(front, true);
    var old = new Surface();
    old.mesh.strand(
        List.of(
            pin.add(-.14, -.28, -.018),
            pin.add(-.18, .045, -.03),
            pin.subtract(guide.scale(.11)),
            pin,
            pin.add(guide.scale(.11)),
            pin.add(.096, -.25, .12)));
    var iron = new Surface();
    iron.mesh.fitting(pin, front, true);
    if (!iron.crosses(old))
      throw new AssertionError("Missed a return strand cutting through the rim");
    check(
        iron,
        pin,
        front,
        true,
        List.of(
            pin.add(-.14, -.28, -.018),
            pin.add(-.18, .045, -.03),
            pin,
            pin.add(.096, -.25, .12),
            pin.add(.11, -.70, .12)));
    var tangent = guide.cross(front);
    var fixed = pin.add(tangent.scale(.4)).add(guide.scale(.15));
    var a =
        check(
            iron,
            pin,
            front,
            true,
            List.of(fixed, pin, pin.subtract(tangent.scale(.40)).add(guide.scale(.149))));
    var b =
        check(
            iron,
            pin,
            front,
            true,
            List.of(fixed, pin, pin.subtract(tangent.scale(.40)).add(guide.scale(.151))));
    for (var vertex : a.triangles) {
      if (b.triangles.stream().noneMatch(tri -> tri.a.distanceToSqr(vertex.a) < .01 * .01))
        throw new AssertionError("A two millimetre tip movement swapped the sides of the eye");
    }
    for (int angle = 0; angle < 360; angle += 3) {
      double turn = Math.toRadians(angle);
      Vec3 loose =
          pin.add(tangent.scale(.46 * Math.cos(turn)))
              .add(guide.scale(.46 * Math.sin(turn)))
              .add(front.scale(.025));
      check(iron, pin, front, true, List.of(fixed, pin, loose));
    }
    check(iron, pin, front, true, List.of(fixed, pin, pin.add(tangent.scale(.135))));

    for (var face : Direction.values()) {
      var normal = Vec3.atLowerCornerOf(face.getNormal());
      for (boolean ring : List.of(true, false)) {
        var metal = new Surface();
        metal.mesh.fitting(pin, normal, ring);
        Vec3 axis = RopeMesh.thread(normal, ring);
        Vec3 side = axis.cross(normal);
        for (int sign : List.of(1, -1)) {
          var end = pin.add(axis.scale(.47 * sign));
          var straight = pin.subtract(axis.scale(.42 * sign));
          check(metal, pin, normal, ring, List.of(straight, pin, end));
          for (double offset : List.of(-.31, -.14, .004, .23)) {
            var start = pin.add(axis.scale(.33 * sign)).add(side.scale(offset));
            check(metal, pin, normal, ring, List.of(start, pin, end));
            check(metal, pin, normal, ring, List.of(start, pin.add(side.scale(.17)), pin, end));
          }
        }
      }
    }
    System.out.println(
        "Detected original rim intersection. Eye clearance passed for six mounting faces.");
  }

  private static void handConnection() {
    for (double grip : new double[] {1.95, 2, 2.05}) {
      var points = new ArrayList<Vec3>();
      for (int i = 0; i <= 5; i++) points.add(new Vec3(0, 1 - i * .5, 0));
      var pin = new java.util.BitSet();
      pin.set(2);
      Vec3 palm = new Vec3(.74, .1, .32);
      RopeMesh.grip(points, pin, grip, palm);
      if (!points.get(2).equals(Vec3.ZERO)
          || points.stream().noneMatch(p -> p.distanceTo(palm) < 1e-6))
        throw new AssertionError("An eye displaced the grip to the torso");
    }
    for (int mm = 0; mm <= 600; mm++) {
      Vec3 palm = new Vec3(mm / 1000., 0, 0);
      Vec3 shift = RopeMesh.supportOffset(palm, Vec3.ZERO, .05);
      if (shift.length() > .24
          || mm <= 200 && palm.add(shift).length() > 1e-6
          || mm >= 500 && shift.length() > 1e-6
          || RopeMesh.supportOffset(palm, Vec3.ZERO, .5).length() > 1e-6)
        throw new AssertionError("Incorrect pose correction at fitting: " + mm);
    }
    for (int sign : new int[] {-1, 1}) {
      var points = new ArrayList<Vec3>();
      for (int i = 0; i <= 10; i++) points.add(new Vec3(0, (5 - i) * .5, 0));
      var pin = new java.util.BitSet();
      pin.set(5);
      Vec3 palm = new Vec3(1.6, 0, .2);
      RopeMesh.grip(points, pin, 5 + sign * .05, palm);
      Vec3 loose = points.get(5 + sign * 2).subtract(palm);
      if (loose.length() < .4 || Math.abs(loose.normalize().dot(palm.normalize())) > .2)
        throw new AssertionError("Distant pickup folded the tail back across the hand");
    }
    for (double grip : new double[] {0, 3.25, 6}) {
      var points = new ArrayList<Vec3>();
      for (int i = 0; i <= 6; i++) points.add(new Vec3(i * .5, 0, 0));
      var pin = new java.util.BitSet();
      pin.set(2);
      Vec3 palm = new Vec3(grip * .5, -.24, .1);
      RopeMesh.grip(points, pin, grip, palm);
      if (points.get((int) grip).lerp(points.get((int) Math.ceil(grip)), grip % 1).distanceTo(palm)
              > 1e-6
          || !points.get(2).equals(new Vec3(1, 0, 0)))
        throw new AssertionError("Animated grip separated from line or moved a pin");
    }
    for (int tip : List.of(0, 16)) {
      int step = tip == 0 ? 1 : -1;
      for (int span : List.of(0, 1, 2, 3, 8, 16)) {
        var points = new ArrayList<Vec3>();
        for (int i = 0; i <= 16; i++) points.add(new Vec3(i * .5, 1.55, .5));
        var original = List.copyOf(points);
        Vec3 socket = points.get(tip).add(.09, -.43, -.17);
        RopeMesh.alignHand(points, tip, span, socket, new Vec3(0, 0, 1));
        if (!points.get(tip).equals(socket)) throw new AssertionError("Missing grip");
        for (int i = 1; i <= 16; i++) {
          int index = tip + step * i;
          if (i >= span) {
            if (!points.get(index).equals(original.get(index)))
              throw new AssertionError("The hand moved the next contact");
          } else {
            Vec3 expected = socket.lerp(original.get(tip + step * span), (double) i / span);
            if (expected.distanceTo(points.get(index)) > 1.e-6)
              throw new AssertionError("Kink at the hand under tension");
          }
        }
      }
    }
  }

  private static Surface check(
      Surface metal, Vec3 pin, Vec3 normal, boolean ring, List<Vec3> path) {
    var rope = new Surface();
    rope.mesh.route(path, List.of(new RopeMesh.Eye(path.indexOf(pin), normal, ring, false)));
    if (rope.triangles.stream().noneMatch(t -> t.a.distanceToSqr(pin) < .004))
      throw new AssertionError("The strand bypassed the eye");
    if (metal.crosses(rope))
      throw new AssertionError(
          "Rope penetrates " + (ring ? "ring" : "piton") + " on " + normal + " for " + path);
    return rope;
  }

  private static final class Surface {
    final List<Triangle> triangles = new ArrayList<>();
    final RopeMesh mesh =
        new RopeMesh(
            (a, b, c, d, color) -> {
              triangles.add(new Triangle(a, b, c));
              triangles.add(new Triangle(a, c, d));
            });

    boolean crosses(Surface other) {
      for (var t : triangles)
        for (var r : other.triangles) {
          if (t.box.intersects(r.box) && (t.pierces(r) || r.pierces(t))) return true;
        }
      return false;
    }
  }

  // Test the triangles actually sent to Minecraft, including the sides of the
  // square strand. A centreline alone can clear the eye while a corner cuts it.
  private record Triangle(Vec3 a, Vec3 b, Vec3 c, AABB box) {
    Triangle(Vec3 a, Vec3 b, Vec3 c) {
      this(a, b, c, new AABB(a, b).minmax(new AABB(c, c)).inflate(1.e-7));
    }

    boolean pierces(Triangle t) {
      return t.hit(a, b) || t.hit(b, c) || t.hit(c, a);
    }

    boolean hit(Vec3 from, Vec3 to) {
      Vec3 u = b.subtract(a), v = c.subtract(a), ray = to.subtract(from);
      Vec3 p = ray.cross(v);
      double determinant = u.dot(p);
      if (Math.abs(determinant) < 1.e-12) return false;
      Vec3 offset = from.subtract(a);
      double x = offset.dot(p) / determinant;
      if (x < 0 || x > 1) return false;
      Vec3 q = offset.cross(u);
      double y = ray.dot(q) / determinant;
      double distance = v.dot(q) / determinant;
      return y >= 0 && x + y <= 1 && distance >= 0 && distance <= 1;
    }
  }
}
