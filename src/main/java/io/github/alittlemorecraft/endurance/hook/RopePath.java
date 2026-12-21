package io.github.alittlemorecraft.endurance.hook;

import io.github.alittlemorecraft.endurance.ledge.HookClimb;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

public final class RopePath {
  static final int MAX_BENDS = 16;
  private static final double MIN_SEGMENT_SQUARED = 0.0025;
  private final List<HookGeometry.Attachment> bends;

  public RopePath() {
    bends = new ArrayList<>();
  }

  private RopePath(List<HookGeometry.Attachment> bends) {
    this.bends = new ArrayList<>(bends);
  }

  RopePath copy() {
    return new RopePath(bends);
  }

  public boolean trace(
      HookGeometry geometry, Level level, CollisionContext context, Vec3 start, Vec3 end) {
    removeCovered(geometry, level);
    if (geometry.covered(level, start) || geometry.covered(level, end)) return false;
    simplify(geometry, level, context, start, end);
    var previous = List.copyOf(bends);
    if (traceSegments(geometry, level, context, start, end) <= bends.size()) {
      // A nearer, hidden edge can exhaust the forward search on a stepped canopy or a fin.
      // Keep the existing wrap and approach the obstruction from the other exposed side.
      bends.clear();
      bends.addAll(previous.reversed());
      if (traceSegments(geometry, level, context, end, start) <= bends.size()) {
        bends.clear();
        bends.addAll(previous);
        return false;
      }
      Collections.reverse(bends);
      if (!clearSegments(geometry, level, context, start, end)) {
        bends.clear();
        bends.addAll(previous);
        return false;
      }
    }
    simplify(geometry, level, context, start, end);
    return true;
  }

  private boolean clearSegments(
      HookGeometry geometry, Level level, CollisionContext context, Vec3 from, Vec3 end) {
    for (var bend : bends) {
      Vec3 point = bend.world();
      if (point == null || geometry.blocked(level, from, point, context)) return false;
      from = point;
    }
    return !geometry.blocked(level, from, end, context);
  }

  private void removeCovered(HookGeometry geometry, Level level) {
    // A rotating joint can swallow a previously exposed corner.
    bends.removeIf(
        bend ->
            !bend.valid(level) || bend.world() == null || geometry.covered(level, bend.world()));
  }

  boolean canReachFrom(
      HookGeometry geometry,
      Level level,
      CollisionContext context,
      Vec3 start,
      Vec3 end,
      double limit) {
    RopePath check = copy();
    return check.trace(geometry, level, context, start, end) && check.distance(start, end) <= limit;
  }

  static List<Vec3> visualRoute(
      HookGeometry geometry,
      Level level,
      CollisionContext context,
      Vec3 eye,
      Vec3 grip,
      List<Vec3> sampledPath,
      Vec3 socket,
      boolean moving) {
    Vec3 start = visibleEndpoint(geometry, level, context, eye, grip);
    Vec3 end = visibleEndpoint(geometry, level, context, sampledPath.getLast(), socket);
    var path = new RopePath();
    for (int index = 0; index < sampledPath.size() - 1; index++) {
      path.bends.add(new VisualBend(sampledPath.get(index)));
    }
    // The rendered grip and socket can clear an edge before the server eye and impact do.
    path.removeCovered(geometry, level);
    if (moving) path.simplify(geometry, level, context, start, end);
    int segments = path.traceSegments(geometry, level, context, start, end);
    var visible = new ArrayList<Vec3>(segments + 1);
    visible.add(start);
    visible.addAll(path.points(end).subList(0, segments));
    return visible;
  }

  private static Vec3 visibleEndpoint(
      HookGeometry geometry, Level level, CollisionContext context, Vec3 outside, Vec3 socket) {
    var obstruction = geometry.trace(level, outside, socket, context);
    if (obstruction == null) return socket;
    Vec3 surface = obstruction.contact().world();
    return surface != null ? surface : outside;
  }

  record VisualBend(Vec3 world) implements HookGeometry.Attachment {
    @Override
    public boolean valid(Level level) {
      return true;
    }
  }

  private int traceSegments(
      HookGeometry geometry, Level level, CollisionContext context, Vec3 start, Vec3 end) {
    Vec3 previous = start;
    int index = 0;
    while (index <= bends.size()) {
      Vec3 next = index == bends.size() ? end : bends.get(index).world();
      HookGeometry.Hit obstruction = geometry.trace(level, previous, next, context);
      if (obstruction == null) {
        previous = next;
        index++;
      } else {
        if (bends.size() == MAX_BENDS) break;
        HookGeometry.Attachment bend =
            chooseBend(geometry, level, context, previous, next, obstruction);
        if (bend == null) break;
        bends.add(index, bend);
      }
    }
    return index;
  }

  private void simplify(
      HookGeometry geometry, Level level, CollisionContext context, Vec3 start, Vec3 end) {
    for (int index = 0; index < bends.size(); ) {
      Vec3 previous = index == 0 ? start : bends.get(index - 1).world();
      Vec3 next = index + 1 == bends.size() ? end : bends.get(index + 1).world();
      Vec3 bend = bends.get(index).world();
      if (!geometry.blocked(level, previous, next, context)
          && !geometry.sweepBlocked(level, previous, bend, next, context)) {
        bends.remove(index);
        index = Math.max(0, index - 1);
      } else {
        index++;
      }
    }
    if (!bends.isEmpty() && geometry.canSlideOff(level, context, start, points(end))) {
      bends.clear();
    }
  }

  private HookGeometry.Attachment chooseBend(
      HookGeometry geometry,
      Level level,
      CollisionContext context,
      Vec3 from,
      Vec3 to,
      HookGeometry.Hit obstruction) {
    HookGeometry.Attachment best = null;
    double bestScore = Double.POSITIVE_INFINITY;
    Vec3 impact = obstruction.contact().world();
    if (impact == null) return null;

    for (var candidate : obstruction.corners()) {
      Vec3 point = candidate.world();
      if (point == null
          || point.distanceToSqr(from) < MIN_SEGMENT_SQUARED
          || point.distanceToSqr(to) < MIN_SEGMENT_SQUARED
          || contains(point)) continue;
      // Prefer the edge approached by the moving segment to a shorter route on the far side.
      double score = from.distanceTo(point) + point.distanceTo(to) + point.distanceTo(impact);
      if (score >= bestScore
          || geometry.covered(level, point)
          || geometry.blocked(level, from, point, context)) continue;
      best = candidate;
      bestScore = score;
    }
    return best;
  }

  private boolean contains(Vec3 point) {
    for (var bend : bends) {
      Vec3 existing = bend.world();
      if (existing != null && point.distanceToSqr(existing) < MIN_SEGMENT_SQUARED) return true;
    }
    return false;
  }

  Vec3 fromPlayer(Vec3 end) {
    return bends.isEmpty() ? end : bends.getFirst().world();
  }

  boolean movingSurfacePivot(HookGeometry.Attachment anchor) {
    return (bends.isEmpty() ? anchor : bends.getFirst()) instanceof HookClimb.Surface;
  }

  public Vec3 fromHead(Vec3 start) {
    return bends.isEmpty() ? start : bends.getLast().world();
  }

  List<HookGeometry.MovingPoint> movingPoints(@Nullable HookGeometry.Attachment anchor) {
    var moving = new ArrayList<HookGeometry.MovingPoint>();
    for (int i = 0; i <= bends.size(); i++) {
      var contact = i == bends.size() ? anchor : bends.get(i);
      if (contact == null) break;
      var point = contact.movingPoint(i);
      if (point != null) moving.add(point);
    }
    return List.copyOf(moving);
  }

  List<Vec3> points(Vec3 head) {
    List<Vec3> points = new ArrayList<>(bends.size() + 1);
    for (var bend : bends) points.add(Objects.requireNonNull(bend.world()));
    points.add(head);
    return points;
  }

  public double distance(Vec3 start, Vec3 end) {
    double distance = 0;
    for (var bend : bends) {
      Vec3 point = Objects.requireNonNull(bend.world());
      distance += start.distanceTo(point);
      start = point;
    }
    return distance + start.distanceTo(end);
  }

  static double length(Vec3 start, List<Vec3> points) {
    double length = 0;
    for (Vec3 point : points) {
      length += start.distanceTo(point);
      start = point;
    }
    return length;
  }

  static Vec3 constrain(Vec3 position, Vec3 center, double limit) {
    Vec3 radius = position.subtract(center);
    double distance = radius.length();
    return distance > limit ? center.add(radius.scale(limit / distance)) : position;
  }

  static Vec3 tangent(Vec3 velocity, Vec3 outward) {
    double radial = velocity.dot(outward);
    return radial > 0 ? velocity.subtract(outward.scale(radial)) : velocity;
  }
}
