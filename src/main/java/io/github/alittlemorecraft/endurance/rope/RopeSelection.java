package io.github.alittlemorecraft.endurance.rope;

import io.github.alittlemorecraft.endurance.rope.RopeNetwork.Fitting;
import io.github.alittlemorecraft.endurance.rope.RopeNetwork.View;
import java.util.ArrayList;
import java.util.EnumMap;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Intersectiond;

/** Pick the visible braid, including wraps and bends that do not follow the physics links. */
final class RopeSelection {
  record Hit(View line, Fitting fitting, RopeLine.Stopper stopper, AABB outline) {
    Item item() {
      if (stopper != null) return RopeItems.stopper(stopper);
      if (fitting != null) return RopeItems.fitting(fitting.kind());
      return RopeItems.ROPE.get();
    }

    boolean ring() {
      return fitting != null && fitting.kind() == RopeLine.Kind.RING;
    }
  }

  private static final EnumMap<Direction, AABB> RINGS = new EnumMap<>(Direction.class);
  private final Vec3 start;
  private final Vec3 direction;
  private final Vec3 end;
  private double distance;
  private Hit hit;

  RopeSelection(Vec3 start, Vec3 end) {
    this.start = start;
    this.end = end;
    direction = end.subtract(start).normalize();
    distance = start.distanceTo(end);
  }

  Hit hit() {
    return hit;
  }

  Vec3 point() {
    return start.add(direction.scale(distance));
  }

  // The opening belongs to the eye, just like the block outline of an iron piton.
  private static AABB ringBounds(Direction face) {
    var vertices = new ArrayList<Vec3>();
    new RopeMesh(
            (a, b, c, d, color) -> {
              vertices.add(a);
              vertices.add(b);
              vertices.add(c);
              vertices.add(d);
            })
        .fitting(Vec3.ZERO, Vec3.atLowerCornerOf(face.getNormal()), true);
    AABB bounds = new AABB(Vec3.ZERO, Vec3.ZERO);
    for (var point : vertices) bounds = bounds.minmax(new AABB(point, point));
    return bounds;
  }

  void fitting(View line, Fitting fitting, Vec3 pin) {
    AABB bounds =
        fitting.kind() == RopeLine.Kind.RING
            ? RINGS.computeIfAbsent(fitting.face(), RopeSelection::ringBounds).move(pin)
            : new AABB(pin, pin).inflate(.145);
    if (closer(bounds)) hit = new Hit(line, fitting, null, bounds);
  }

  void stopper(View line, RopeLine.Stopper kind, Vec3 pin) {
    if (closer(new AABB(pin, pin).inflate(.13))) hit = new Hit(line, null, kind, null);
  }

  private boolean closer(AABB bounds) {
    var intercept = bounds.clip(start, end);
    if (intercept.isEmpty()) return false;
    double depth = start.distanceTo(intercept.get());
    if (depth >= distance) return false;
    distance = depth;
    return true;
  }

  void strand(View line, Vec3 a, Vec3 b, Vec3 c, Vec3 d, boolean fade) {
    if (a.distanceToSqr(start) > (distance + 1) * (distance + 1)) return;
    double first = triangle(a, b, c);
    double second = triangle(a, c, d);
    double depth = first < 0 ? second : second < 0 ? first : Math.min(first, second);
    if (depth < 0 || depth >= distance || fade && depth <= .22) return;
    distance = depth;
    hit = new Hit(line, null, null, null);
  }

  private double triangle(Vec3 a, Vec3 b, Vec3 c) {
    return Intersectiond.intersectRayTriangle(
        start.x,
        start.y,
        start.z,
        direction.x,
        direction.y,
        direction.z,
        a.x,
        a.y,
        a.z,
        b.x,
        b.y,
        b.z,
        c.x,
        c.y,
        c.z,
        1.e-10);
  }
}
