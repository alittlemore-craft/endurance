package io.github.alittlemorecraft.endurance.rope;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The camera has no role in building the strand or its fittings. */
final class RopeMesh {
  private static final Vec3 UP = new Vec3(0, 1, 0), EAST = new Vec3(1, 0, 0);
  private static final double UNIT = 1. / 16;
  private final Quad faces;

  @FunctionalInterface
  interface Quad {
    void draw(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color);
  }

  RopeMesh(Quad faces) {
    this.faces = faces;
  }

  // A fitting stays on the wall. Absorb small differences between the
  // animated and simulated hand in the hanging pose, fading out on approach.
  static Vec3 supportOffset(Vec3 palm, Vec3 pin, double links) {
    Vec3 gap = pin.subtract(palm);
    double near = Math.clamp((.50 - gap.length()) / .30, 0, 1);
    double weight = near * near * (3 - 2 * near) * Math.clamp((.5 - Math.abs(links)) / .35, 0, 1);
    return gap.scale(weight);
  }

  // Animated arms can bob independently of the physical grip. Apply the visual
  // correction to both ends of its link and taper it before the next support.
  static void grip(List<Vec3> points, BitSet fixed, double index, Vec3 palm) {
    if (index < 0 || index > points.size() - 1) return;
    int a = (int) Math.floor(index), b = (int) Math.ceil(index);
    Vec3 held = points.get(a).lerp(points.get(b), index - a);
    if (palm.distanceToSqr(held) > 2.5 * 2.5) return;
    // The eye cannot move with the hand. Bring the adjacent free link to
    // the palm during pickup instead of offsetting it by the pin's error.
    if (fixed.get(a) || fixed.get(b)) {
      int eye = fixed.get(a) ? a : b;
      if (palm.distanceToSqr(points.get(eye)) < .16 * .16) return;
      int free = a != b ? (eye == a ? b : a) : eye + 1;
      if (a == b && (free >= points.size() || fixed.get(free))) free = eye - 1;
      if (free < 0 || fixed.get(free)) return;
      // Carry the first free link with the fist. Starting the taper at the
      // fist folds the descending run back into the incoming one at full reach.
      int out = free + (free - eye);
      if (out < 0 || out >= points.size() || fixed.get(out)) out = free;
      a = Math.min(free, out);
      b = Math.max(free, out);
      held = points.get(free);
    }
    Vec3 delta = palm.subtract(held);
    for (int i = b; i >= Math.max(0, a - 2) && !fixed.get(i); --i)
      points.set(i, points.get(i).add(delta.scale(1 - Math.max(0, a - i) / 3.)));
    for (int i = b + 1; i <= Math.min(points.size() - 1, b + 2) && !fixed.get(i); ++i)
      points.set(i, points.get(i).add(delta.scale(1 - (i - b) / 3.)));
  }

  // The viewmodel and the world use different projections. Moving just the last
  // vertex puts a sharp corner next to the palm, even on a fully tensioned line.
  static void alignHand(List<Vec3> points, int tip, int span, Vec3 socket, Vec3 inward) {
    Vec3 hand = points.set(tip, socket);
    if (span <= 1) return;
    int step = tip == 0 ? 1 : -1;
    Vec3 pin = points.get(tip + step * span);
    double slack = span * .5 - hand.distanceTo(pin);
    double reach = span - Math.max(0, span - 4) * Math.clamp(slack, 0, 1);
    Vec3 delta = socket.subtract(hand);
    for (int i = 1; i < reach; i++) {
      int link = tip + step * i;
      points.set(link, points.get(link).add(delta.scale(1 - i / reach)));
    }
    if (span < 4 || slack <= 0) return;
    // Round the exit over the inside of the fist before slack drops past the sleeve.
    Vec3 toward = pin.subtract(socket);
    double bend = Math.clamp(slack * 2, 0, 1) * Math.min(1, toward.length());
    Vec3 control = socket.add(inward.scale(.43)).add(toward.normalize().scale(.2));
    Vec3 next = points.get(tip + step * 3);
    for (int i = 1; i < 3; i++) {
      double t = i / 3.;
      int link = tip + i * step;
      Vec3 arc = socket.lerp(control, t).lerp(control.lerp(next, t), t);
      points.set(link, points.get(link).lerp(arc, bend));
    }
  }

  void wrap(AABB bounds, Vec3 pin, Vec3 normal) {
    double y = Math.clamp(pin.y, bounds.minY + .04, bounds.maxY - .04);
    AABB box = bounds.inflate(.06);
    double x0 = box.minX, x1 = box.maxX, z0 = box.minZ, z1 = box.maxZ;
    double r = .05;
    var path = new ArrayList<Vec3>();
    path.add(new Vec3(x0 + r, y, z0));
    path.add(new Vec3(x1 - r, y, z0));
    path.add(new Vec3(x1, y, z0 + r));
    path.add(new Vec3(x1, y, z1 - r));
    path.add(new Vec3(x1 - r, y, z1));
    path.add(new Vec3(x0 + r, y, z1));
    path.add(new Vec3(x0, y, z1 - r));
    path.add(new Vec3(x0, y, z0 + r));
    path.add(path.getFirst());
    strand(path);
    Vec3 side = normal.cross(UP).normalize();
    if (side == Vec3.ZERO) side = EAST;
    Vec3 cross = side.cross(normal);
    Vec3 outward = normal.scale(.047);
    strand(
        List.of(
            pin.add(side.scale(-.13)),
            pin.add(side.scale(-.055)).add(cross.scale(.07)),
            pin.add(side.scale(.045)).add(cross.scale(-.045)).add(outward),
            pin.add(side.scale(.055)).add(cross.scale(-.075)),
            pin.add(side.scale(-.065)).add(cross.scale(-.07)),
            pin.add(side.scale(-.045)).add(cross.scale(.05)).add(outward),
            pin.add(side.scale(.084)).add(cross.scale(.07)),
            pin.add(side.scale(.125)).add(cross.scale(-.035)).add(outward),
            pin.add(side.scale(.16)).add(cross.scale(-.18)).add(outward)));
  }

  static Vec3 thread(Vec3 outward, boolean ring) {
    Vec3 side = outward.cross(UP).normalize();
    if (side == Vec3.ZERO) side = EAST;
    Vec3 vertical = side.cross(outward);
    return outward.cross(side.add(vertical.scale(ring ? .48 : -.40))).normalize();
  }

  // Reserve space outside the rim to round the approach on either side.
  private static final double APPROACH = .32;

  // Fade a compressed link into its neighbour as the eye takes over the bend.
  // Dropping it in a single frame can move the strand by most of a block.
  private static void approach(List<Vec3> points, int eye, int limit, int step) {
    Vec3 pin = points.get(eye);
    int i = eye + step;
    while (i != limit && points.get(i).distanceToSqr(pin) < APPROACH * APPROACH) i += step;
    if (i == limit) return;
    Vec3 p = points.get(i);
    double distance = p.distanceTo(pin);
    if (distance >= .5) return;
    int outer = i + step;
    while (outer != limit && points.get(outer).distanceToSqr(pin) < APPROACH * APPROACH)
      outer += step;
    Vec3 next = points.get(outer);
    if (next.distanceToSqr(pin) <= distance * distance) return;
    double t = (distance - APPROACH) / (.5 - APPROACH);
    points.set(i, next.lerp(p, t * t * (3 - 2 * t)));
  }

  record Eye(int index, Vec3 normal, boolean ring, boolean reverse) {}

  void route(List<Vec3> points, List<Eye> eyes) {
    route(points, eyes, null);
  }

  void route(List<Vec3> points, List<Eye> eyes, RopeLine.Terrain terrain) {
    route(points, eyes, terrain, -1);
  }

  record Strand(List<Vec3> path, double grip, int[] nodes, List<Guide> guides) {
    Vec3 point(double index) {
      double at = mapped(nodes, index);
      int lo = (int) at;
      return path.get(lo).lerp(path.get((int) Math.ceil(at)), at - lo);
    }

    double distance(double index) {
      int from = (int) mapped(nodes, index);
      double length = path.get(from).distanceTo(point(index));
      for (int i = 1; i <= from; i++) length += path.get(i - 1).distanceTo(path.get(i));
      return length;
    }

    // Sample the same bend that guides the visible strand through a wrench.
    Vec3 guided(double distance) {
      double at = 0;
      for (int i = 1; i < path.size(); i++) {
        var a = path.get(i - 1);
        var b = path.get(i);
        double end = at + a.distanceTo(b);
        if (distance <= end && end > at) {
          var point = a.lerp(b, (distance - at) / (end - at));
          for (var guide : guides) point = guide.guide(point, distance);
          return point;
        }
        at = end;
      }
      return path.getLast();
    }
  }

  private static double mapped(int[] nodes, double grip) {
    int a = (int) grip, b = (int) Math.ceil(grip);
    while (a > 0 && nodes[a] == 0) a--;
    while (b > 0 && b + 1 < nodes.length && nodes[b] == 0) b++;
    return a == b ? nodes[a] : nodes[a] + (nodes[b] - nodes[a]) * (grip - a) / (b - a);
  }

  private record Jaw(double index, BiConsumer<Vec3, Vec3> place) {}

  private final List<Jaw> jaws = new ArrayList<>();
  private final List<Consumer<Strand>> tethers = new ArrayList<>();

  void wrench(double index, BiConsumer<Vec3, Vec3> place) {
    jaws.add(new Jaw(index, place));
  }

  void tether(Consumer<Strand> draw) {
    tethers.add(draw);
  }

  void drawTethers(Strand strand) {
    for (var draw : tethers) draw.accept(strand);
    tethers.clear();
  }

  Strand route(List<Vec3> points, List<Eye> eyes, RopeLine.Terrain terrain, double grip) {
    if (!eyes.isEmpty()) {
      points = new ArrayList<>(points);
      for (int k = 0; k < eyes.size(); k++) {
        int i = eyes.get(k).index;
        if (i > 0) approach(points, i, k == 0 ? 0 : eyes.get(k - 1).index, -1);
        if (i + 1 < points.size())
          approach(points, i, k + 1 == eyes.size() ? points.size() - 1 : eyes.get(k + 1).index, 1);
      }
    }
    int[] nodes = grip < 0 && jaws.isEmpty() && tethers.isEmpty() ? null : new int[points.size()];
    var path = new ArrayList<Vec3>(points.size());
    int at = 0;
    for (int k = 0; k < eyes.size(); k++) {
      Eye eye = eyes.get(k);
      int i = eye.index;
      int next = k + 1 < eyes.size() ? eyes.get(k + 1).index : points.size() - 1;
      Vec3 pin = points.get(i);
      int before = i - 1, after = i + 1;
      while (before > at && points.get(before).distanceToSqr(pin) < APPROACH * APPROACH) before--;
      while (after < next && points.get(after).distanceToSqr(pin) < APPROACH * APPROACH) after++;
      var incoming = before >= 0 ? points.get(before).subtract(pin) : Vec3.ZERO;
      var outgoing = after < points.size() ? points.get(after).subtract(pin) : Vec3.ZERO;
      var axis = thread(eye.normal, eye.ring);
      // Threading belongs to the attachment. Turning the carrier cannot exchange the two sides.
      if (eye.reverse) axis = axis.reverse();
      boolean shortStart = before == 0 && incoming.lengthSqr() < .26 * .26 && k == 0;
      boolean shortEnd =
          after == points.size() - 1 && outgoing.lengthSqr() < .26 * .26 && k == eyes.size() - 1;
      if (before >= at && !shortStart)
        span(path, points.subList(at, before + 1), terrain, nodes, at);
      if (before >= 0)
        path.addAll(
            lead(
                    pin,
                    axis.reverse(),
                    eye.normal,
                    incoming,
                    points.get(i - 1).subtract(pin),
                    before > at ? points.get(before - 1).subtract(points.get(before)) : Vec3.ZERO,
                    shortStart)
                .reversed());
      if (nodes != null) nodes[i] = path.size();
      path.add(pin);
      if (after < points.size())
        path.addAll(
            lead(
                pin,
                axis,
                eye.normal,
                outgoing,
                points.get(i + 1).subtract(pin),
                after < next ? points.get(after + 1).subtract(points.get(after)) : Vec3.ZERO,
                shortEnd));
      if (!eye.ring && points.size() > 1) hitch(pin, eye.normal, i == 0 ? axis : axis.reverse());
      at = shortEnd ? points.size() : after;
    }
    if (at < points.size()) span(path, points.subList(at, points.size()), terrain, nodes, at);
    if (nodes == null) {
      strand(path);
      return null;
    }
    // Several links can pass through a single rounded approach. Retain their
    // order along the strand even when another branch of a U touches it.
    nodes[nodes.length - 1] = path.size() - 1;
    // Place the tool after rounding the line or the braid can miss its narrow jaw.
    List<Guide> pins = jaws.isEmpty() ? List.of() : new ArrayList<>(jaws.size());
    var strand = new Strand(path, grip < 0 ? -1 : mapped(nodes, grip), nodes, pins);
    for (Jaw jaw : jaws) {
      var pin = strand.point(jaw.index);
      var a = strand.point(Math.max(0, jaw.index - .13));
      var b = strand.point(Math.min(nodes.length - 1, jaw.index + .13));
      var along = b.subtract(a).normalize();
      if (along.lengthSqr() < .01) along = UP;
      jaw.place.accept(pin, along);
      pins.add(new Guide(pin, strand.distance(jaw.index), WrenchPose.through(along)));
    }
    jaws.clear();
    strand(pins.isEmpty() ? path : throughJaws(path, pins), pins, STRAND_RADIUS);
    return grip < 0 && tethers.isEmpty() ? null : strand;
  }

  // Round bends between contacts without moving the simulated grip, the free
  // ends or the approaches to an eye. A blocked shortcut keeps the original bend.
  static void span(List<Vec3> path, List<Vec3> points, RopeLine.Terrain terrain) {
    span(path, points, terrain, null, 0);
  }

  private static void span(
      List<Vec3> path, List<Vec3> points, RopeLine.Terrain terrain, int[] nodes, int start) {
    for (int i = 0; i < points.size(); i++) {
      Vec3 p = points.get(i);
      if (terrain != null && i > 0 && i + 1 < points.size()) {
        Vec3 a = points.get(i - 1), b = points.get(i + 1);
        Vec3 u = a.subtract(p), v = b.subtract(p);
        if (u.lengthSqr() > 1e-6 && v.lengthSqr() > 1e-6) {
          double bend = 1 + u.normalize().dot(v.normalize());
          // A fold can ride over another turn. Tying the curve to floor contact
          // makes it pop between a round bend and a spike as the line settles.
          if (bend > .01) {
            double cut = .40 * Math.min(1, (bend - .01) * 3);
            Vec3 left = p.lerp(a, cut), right = p.lerp(b, cut);
            Vec3 mid = p.lerp(left.lerp(right, .5), .5);
            if (terrain.correction(left, mid) == null && terrain.correction(mid, right) == null) {
              path.add(left);
              if (nodes != null) nodes[start + i] = path.size();
              path.add(mid);
              path.add(right);
              continue;
            }
          }
        }
      }
      if (nodes != null) nodes[start + i] = path.size();
      path.add(p);
    }
  }

  // A return run has to clear the outside of the rim before it doubles back.
  // Reserve the full circumscribed strand radius on the face and the edge.
  private static List<Vec3> lead(
      Vec3 pin,
      Vec3 axis,
      Vec3 outward,
      Vec3 target,
      Vec3 adjacent,
      Vec3 beyond,
      boolean shortTip) {
    double height = target.dot(axis);
    Vec3 neck = pin.add(axis.scale(.105));
    if (height >= .20) return List.of(shortTip ? pin.add(target) : neck);
    Vec3 side = axis.cross(outward);
    double across = target.dot(side) + adjacent.dot(side) * .45;
    double front = Math.max(.019, target.dot(outward));
    Vec3 radial = side.scale(across).add(outward.scale(front)).normalize();
    var curve = new ArrayList<Vec3>();
    curve.add(pin.add(axis.scale(.066)));
    curve.add(pin.add(axis.scale(.099)).add(radial.scale(.035)));
    curve.add(pin.add(axis.scale(.103)).add(radial.scale(.114)));
    curve.add(pin.add(axis.scale(.095)).add(radial.scale(.170)));
    curve.add(pin.add(axis.scale(.075)).add(radial.scale(.206)));
    curve.add(pin.add(axis.scale(.042)).add(radial.scale(.222)));
    curve.add(pin.add(axis.scale(Math.clamp(height, -.094, .04))).add(radial.scale(.224)));
    if (height > .103) {
      double amount = (height - .103) / .097;
      Vec3 direct = pin.add(target);
      for (int j = 0; j < curve.size(); j++)
        curve.set(j, curve.get(j).lerp(neck.lerp(direct, (double) j / curve.size()), amount));
    }
    if (shortTip) {
      // A loose tip can settle inside the rim between physics samples. End
      // it along the guide instead of drawing a final chord back into iron.
      double left = target.length();
      Vec3 current = pin;
      for (int j = 0; j < curve.size(); j++) {
        var point = curve.get(j);
        double length = point.distanceTo(current);
        if (left < length) {
          curve.set(j, current.lerp(point, left / length));
          return curve.subList(0, j + 1);
        }
        left -= length;
        current = point;
      }
    } else if (height < -.11 && target.lengthSqr() > .36 * .36) {
      Vec3 a = curve.getLast();
      Vec3 d = pin.add(target);
      double length = Math.min(.11, a.distanceTo(d) * .32);
      Vec3 b = a.subtract(axis.scale(length));
      Vec3 c = d.subtract(beyond.normalize().scale(length));
      for (double t = .25; t < 1; t += .25) {
        Vec3 middle = b.lerp(c, t);
        curve.add(a.lerp(b, t).lerp(middle, t).lerp(middle.lerp(c.lerp(d, t), t), t));
      }
    }
    return curve;
  }

  private void hitch(Vec3 pin, Vec3 outward, Vec3 direction) {
    Vec3 across = direction.cross(outward);
    strand(
        List.of(
            pin,
            pin.subtract(direction.scale(.085)),
            pin.subtract(direction.scale(.122)).add(across.scale(.045)),
            pin.subtract(direction.scale(.125)).add(across.scale(.133)),
            pin.subtract(direction.scale(.084)).add(across.scale(.194)),
            pin.add(across.scale(.21)),
            pin.add(across.scale(.19)).add(direction.scale(.085)),
            pin.add(across.scale(.11)).add(direction.scale(.13)),
            pin.add(direction.scale(.19)),
            pin.add(across.scale(-.08)).add(direction.scale(.23)),
            pin.add(across.scale(-.13)).add(direction.scale(.34))));
  }

  void fitting(Vec3 pin, Vec3 outward, boolean ring) {
    Vec3 side = outward.cross(UP).normalize();
    if (side == Vec3.ZERO) side = EAST;
    Vec3 vertical = side.cross(outward);
    Vec3 origin = pin.subtract(outward.scale(3.25 * UNIT));
    double shaft = .875;
    beam(
        origin.subtract(outward.scale(.4 * UNIT)),
        origin.add(outward.scale(1.68 * UNIT)),
        side,
        vertical,
        shaft * UNIT,
        0xff747887);
    beam(origin, origin.add(outward.scale(.42 * UNIT)), side, vertical, 1.21 * UNIT, 0xff525866);
    // The eye lies across the rock face, ready for a vertical run.
    double x = ring ? 2.75 : 2.25;
    double y = x;
    Vec3 axis = side.add(vertical.scale(ring ? .48 : -.40)).normalize();
    Vec3 depth = outward.cross(axis).scale((ring ? .45 : .66) * UNIT);
    double rim = ring ? .875 : 1;
    for (int i = 0; i < 8; i++) {
      double t = (i + .5) * Math.PI / 4, next = t + Math.PI / 4;
      Vec3 a = edge(pin, axis, outward, x, y, t), b = edge(pin, axis, outward, x, y, next);
      Vec3 c = edge(pin, axis, outward, x - rim, y - rim, next),
          d = edge(pin, axis, outward, x - rim, y - rim, t);
      int steel = i == 0 || i == 1 ? 0xffc5cdd3 : i == 4 || i == 5 ? 0xff737a88 : 0xff949da9;
      rim(a, b, c, d, depth, steel, i < 3 ? 0xffa1aab6 : 0xff71798a, 0xff454d5b);
    }
  }

  private void rim(Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vec3 depth, int face, int outer, int inner) {
    faces.draw(a.add(depth), b.add(depth), c.add(depth), d.add(depth), face);
    faces.draw(d.subtract(depth), c.subtract(depth), b.subtract(depth), a.subtract(depth), face);
    faces.draw(a.subtract(depth), b.subtract(depth), b.add(depth), a.add(depth), outer);
    faces.draw(c.subtract(depth), d.subtract(depth), d.add(depth), c.add(depth), inner);
  }

  void waistband(
      Vec3 at, Vec3 left, Vec3 front, Vec3 up, double width, double extension, int color) {
    Vec3 depth = up.scale(width * .065);
    Vec3 across = left.scale(width * .45);
    at = at.add(front.scale(extension * .5));
    Vec3 forward = front.scale(width * .31 + extension * .5);
    for (int sign : new int[] {-1, 1}) {
      Vec3 a = at.add(forward.subtract(across).scale(sign));
      Vec3 b = at.add(forward.add(across).scale(sign));
      Vec3 c = at.add(across.subtract(forward).scale(sign));
      Vec3 u = front.subtract(left).scale(sign * width * .065);
      Vec3 v = front.add(left).scale(sign * width * .065);
      var innerU = u.add(front.scale(sign * width * .04));
      var innerV = v.add(front.scale(sign * width * .04));
      rim(a.add(u), b.add(v), b.subtract(innerV), a.subtract(innerU), depth, color, color, color);
      rim(b.add(v), c.subtract(u), c.add(innerU), b.subtract(innerV), depth, color, color, color);
    }
  }

  void eye(Vec3 at, Vec3 x, Vec3 y, double radius, int metal) {
    // Miter adjoining segments at one shared edge. Overlapping beam ends fight at the gate.
    double half = radius * .22;
    Vec3 depth = x.cross(y).scale(half);
    double slope = Math.tan(Math.PI / 8);
    Vec3 corner = x.subtract(y.scale(slope));
    Vec3 a = at.add(corner.scale(radius + half));
    Vec3 d = at.add(corner.scale(radius - half));
    for (int i = 0; i < 8; i++) {
      double angle = (i + .5) * Math.PI / 4;
      Vec3 next =
          i == 7
              ? corner
              : x.scale(Math.cos(angle))
                  .add(y.scale(Math.sin(angle)))
                  .scale(1 / Math.cos(Math.PI / 8));
      Vec3 b = at.add(next.scale(radius + half));
      Vec3 c = at.add(next.scale(radius - half));
      int color = i == 0 ? 0xffeab042 : metal;
      rim(a, b, c, d, depth, color, color, color);
      a = b;
      d = c;
    }
  }

  private static Vec3 edge(Vec3 pin, Vec3 axis, Vec3 outward, double x, double y, double t) {
    return pin.add(axis.scale(UNIT * x * Math.cos(t))).add(outward.scale(UNIT * y * Math.sin(t)));
  }

  void beam(Vec3 from, Vec3 to, Vec3 across, Vec3 up, double radius, int color) {
    Vec3 u = across.scale(radius), v = up.scale(radius);
    Vec3[] p = {u.add(v), u.subtract(v), u.add(v).reverse(), v.subtract(u)};
    for (int i = 0; i < 4; i++) {
      Vec3 a = p[i], b = p[(i + 1) % 4];
      faces.draw(from.add(a), to.add(a), to.add(b), from.add(b), color);
    }
    faces.draw(to.add(p[3]), to.add(p[2]), to.add(p[1]), to.add(p[0]), color);
  }

  private void cap(Vec3[] section, int color, boolean start, Vec3 center, List<Guide> pins) {
    if (!pins.isEmpty()) {
      section = section.clone();
      for (int i = 0; i < section.length; ++i) section[i] = fitJaw(section[i], center, pins);
    }
    if (start) faces.draw(section[3], section[2], section[1], section[0], color);
    else faces.draw(section[0], section[1], section[2], section[3], color);
  }

  private static final double STRAND_RADIUS = .875 * UNIT;

  // The tether suspends the waist directly under its clip. Deflect the descending
  // strand around the rider while keeping both ends of the clipped link in place.
  static void clearRider(
      List<Vec3> points,
      BitSet fixed,
      double clip,
      Vec3 feet,
      Vec3 outward,
      double width,
      double height) {
    double radius = width * .55 + STRAND_RADIUS;
    for (int i = 0; i < points.size(); i++) {
      if (fixed.get(i) || i == (int) clip || i == (int) Math.ceil(clip)) continue;
      Vec3 point = points.get(i);
      double y = point.y - feet.y;
      double end = Math.max(-y, y - height);
      if (end >= .65) continue;
      Vec3 offset = point.subtract(feet).multiply(1, 0, 1);
      double distance = offset.length();
      if (distance >= radius * 1.5) continue;
      double weight = Math.clamp(3 - 2 * distance / radius, 0, 1) * Math.min(1, 1 - end / .65);
      double shift = Math.max(0, radius - offset.dot(outward));
      points.set(i, point.add(outward.scale(shift * weight)));
    }
  }

  // The climber can turn diagonally with the collision box flush against a wall.
  static Vec3 tetherExit(Vec3 waist, Vec3 left, int side, double width) {
    double limit = Math.max(0, width * .5 - STRAND_RADIUS);
    Vec3 out = left.scale(side * width * .55);
    return waist.add(Math.clamp(out.x, -limit, limit), 0, Math.clamp(out.z, -limit, limit));
  }

  void strand(List<Vec3> path) {
    strand(path, List.of(), STRAND_RADIUS);
  }

  void strap(List<Vec3> path) {
    strand(path, List.of(), .028);
  }

  // The wrench stays vertical even on a free tail. Bend the visible braid
  // through the horizontal slot and keep the descending run clear of the fist.
  private record Guide(Vec3 pin, double position, Vec3 through) {
    Vec3 guide(Vec3 point, double at) {
      double distance = Math.abs(at - position);
      if (distance >= .85) return point;
      var delta = point.subtract(pin);
      Vec3 axis = at < position ? through.reverse() : through;
      if (distance <= .12) return pin.add(axis.scale(distance));
      double clearance = .16 * Math.clamp((.85 - distance) / .18, 0, 1);
      Vec3 outside = point.add(axis.scale(Math.max(0, clearance - delta.dot(axis))));
      double t = Math.min(1, (distance - .12) / .14);
      return pin.add(axis.scale(.12)).lerp(outside, t);
    }
  }

  private static List<Vec3> throughJaws(List<Vec3> path, List<Guide> pins) {
    var result = new ArrayList<Vec3>();
    Vec3 last = path.getFirst();
    double position = 0;
    for (var point : path) {
      double length = last.distanceTo(point);
      int samples = 1;
      for (var guide : pins) {
        if (position <= guide.position + .85 && position + length >= guide.position - .85) {
          samples = Math.max(1, (int) Math.ceil(length * 32));
          break;
        }
      }
      for (int i = 1; i <= samples; i++) {
        double t = (double) i / samples;
        Vec3 next = last.lerp(point, t);
        for (var guide : pins) next = guide.guide(next, position + length * t);
        result.add(next);
      }
      position += length;
      last = point;
    }
    return result;
  }

  // Compress the braid to fit Create's one-pixel opening. A jaw can sit halfway
  // between two links, so taper the intermediate sections as well as the ends.
  private static Vec3 fitJaw(Vec3 point, Vec3 center, List<Guide> pins) {
    double scale = 1;
    for (var guide : pins) {
      double d = center.distanceTo(guide.pin);
      scale = Math.min(scale, .49 + .51 * Math.max(0, (d - .09) / .16));
    }
    return scale < 1 ? center.lerp(point, scale) : point;
  }

  private void strand(List<Vec3> path, List<Guide> pins, double radius) {
    Vec3[] prev = null;
    Vec3 u = null, before = null, last = null;
    int sides = 4;

    int[] yarn = {0xffb78c56, 0xffc99966, 0xffd5ab76, 0xffbd935e};

    for (int i = 0; i < path.size(); i++) {
      Vec3 center = path.get(i);
      if (last != null && center.distanceToSqr(last) < 1e-8) continue;
      Vec3 after = Vec3.ZERO;
      if (i + 1 < path.size()) after = path.get(i + 1).subtract(center).normalize();
      if (before == null && after == Vec3.ZERO) continue;
      Vec3 tangent = before == null ? after : before.add(after).normalize();
      if (tangent == Vec3.ZERO) tangent = before;
      if (u != null) u = u.subtract(tangent.scale(u.dot(tangent))).normalize();
      if (u == null || u == Vec3.ZERO)
        u = tangent.cross(Math.abs(tangent.y) > .85 ? EAST : UP).normalize();
      Vec3 v = tangent.cross(u);
      Vec3[] section = new Vec3[sides];
      for (int j = 0; j < sides; j++) {
        double t = 2 * Math.PI * (j + .5) / sides;
        section[j] = center.add(u.scale(radius * Math.cos(t))).add(v.scale(radius * Math.sin(t)));
      }
      if (prev != null) {
        double length = center.distanceTo(last);
        int parts = length > .18 ? 4 : 1;
        boolean taper = false;
        for (var guide : pins) {
          if (guide.pin.distanceToSqr(center) <= (length + .25) * (length + .25)) {
            taper = true;
            break;
          }
        }
        int pieces = taper ? Math.max(parts, (int) Math.ceil(length * 32)) : parts;
        for (int j = 0; j < sides; j++) {
          int k = (j + 1) % sides;
          Vec3 a = prev[j], b = prev[k];
          if (taper) {
            a = fitJaw(a, last, pins);
            b = fitJaw(b, last, pins);
          }
          for (int part = 1; part <= pieces; part++) {
            double t = (double) part / pieces;
            Vec3 d = prev[j].lerp(section[j], t);
            Vec3 c = prev[k].lerp(section[k], t);
            if (taper) {
              var axis = last.lerp(center, t);
              d = fitJaw(d, axis, pins);
              c = fitJaw(c, axis, pins);
            }
            int tone = (i * 2 + (int) Math.ceil(t * parts) + j) % 4;
            faces.draw(a, b, c, d, yarn[tone]);
            a = d;
            b = c;
          }
        }

      } else cap(section, yarn[0], true, center, pins);
      prev = section;
      last = center;
      before = after;
    }
    if (prev != null) cap(prev, yarn[1], false, last, pins);
  }
}
