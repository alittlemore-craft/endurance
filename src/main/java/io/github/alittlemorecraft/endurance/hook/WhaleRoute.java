package io.github.alittlemorecraft.endurance.hook;

import io.github.alittlemorecraft.sky_fauna.WhaleSurfaces;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

record WhaleRoute(HookGeometry blocks, Function<AABB, List<Body>> nearby) implements HookGeometry {
  record Body(WhaleSurfaces.Pose pose, BiFunction<Integer, Vec3, Attachment> attach) {}

  @Override
  public boolean covered(Level level, Vec3 point) {
    for (var whale : nearby.apply(new AABB(point, point))) {
      if (whale.pose().contains(point)) return true;
    }
    return false;
  }

  @Override
  public boolean blocked(Level level, Vec3 from, Vec3 to, CollisionContext context) {
    for (var whale : nearby.apply(new AABB(from, to))) {
      if (whale.pose().clip(from, to) != null) return true;
    }
    return blocks.blocked(level, from, to, context);
  }

  @Override
  public @Nullable Hit trace(Level level, Vec3 from, Vec3 to, CollisionContext context) {
    var best = blocks.trace(level, from, to, context);
    var motion = to.subtract(from);
    for (var whale : nearby.apply(new AABB(from, to))) {
      var hit = whale.pose().clip(from, to);
      if (hit == null
          || best != null && hit.position().subtract(from).dot(motion) >= best.along(from, motion))
        continue;
      var solid = hit.solid();
      var corners = new ArrayList<Attachment>();
      HookGeometry.addCorners(
          solid.box(),
          solid.local(from),
          solid.local(to),
          point -> whale.attach().apply(solid.part(), solid.world(point)),
          corners);
      var impact = hit.position().add(hit.normal().scale(SURFACE_CLEARANCE));
      best =
          new Hit(
              BlockPos.containing(hit.position()),
              whale.attach().apply(solid.part(), impact),
              hit.normal(),
              corners);
    }
    return best;
  }

  @Override
  public boolean canSlideOff(Level level, CollisionContext context, Vec3 start, List<Vec3> points) {
    Vec3 end = points.getLast();
    var bounds = new AABB(start, end);
    for (var point : points) bounds = bounds.minmax(new AABB(start, point));
    var bodies = nearby.apply(bounds);
    if (bodies.isEmpty() || blocked(level, start, end, context)) return false;
    Vec3 line = end.subtract(start);
    double length = line.lengthSqr();
    if (length < 1e-8) return false;
    double radius = RopePath.length(start, points) * .5;
    double focus = Math.sqrt(length) * .5;
    Vec3 axis = line.normalize();
    // Two edges on a fin can hold each other even when the chain could slide off both.
    // Verify a continuous sweep of every link to an intermediate point and then to the chord.
    for (int i = 0; i < points.size() - 1; i++) {
      Vec3 bend = points.get(i);
      if (bodies.stream()
          .noneMatch(
              body -> body.pose().sweepBlocked(start, bend, end, HookGeometry::triangleIntersects)))
        continue;
      double t = Math.clamp(bend.subtract(start).dot(line) / length, 0, 1);
      Vec3 projection = start.lerp(end, t);
      Vec3 down = new Vec3(bend.x, projection.y, bend.z);
      if (clearFan(level, context, start, points, down)) return true;
      Vec3 normal = line.cross(bend.subtract(start)).normalize();
      Vec3 radial = bend.subtract(projection).normalize();
      // Project onto nearby planes through the chord. Each trial shortens the two legs.
      for (double slope : new double[] {1, .5, .25, 2}) {
        double weight = 1 / (1 + slope * slope);
        Vec3 center = projection.lerp(bend, weight);
        Vec3 offset = normal.scale(bend.distanceTo(projection) * weight * slope);
        if (clearFan(level, context, start, points, center.add(offset))
            || clearFan(level, context, start, points, center.subtract(offset))) return true;
      }
      // A contact may also have to slide along the edge. With the two endpoints
      // as foci, the ellipsoid bounds trials by the available chain length.
      double axial = Math.clamp((2 * t - 1) * focus + Math.copySign(.5, t - .5), -focus, focus);
      var center = start.lerp(end, .5).add(axis.scale(axial));
      double reach =
          Math.sqrt(
              Math.max(
                  0, (radius * radius - focus * focus) * (1 - axial * axial / (radius * radius))));
      for (int turn = 1; turn <= 10; turn++) {
        double angle = turn * Math.PI / 40;
        var pivot = center.add(radial.scale(reach * Math.cos(angle)));
        var offset = normal.scale(reach * Math.sin(angle));
        if (clearFan(level, context, start, points, pivot.add(offset))
            || clearFan(level, context, start, points, pivot.subtract(offset))) return true;
      }
    }
    return false;
  }

  private boolean clearFan(
      Level level, CollisionContext context, Vec3 start, List<Vec3> points, Vec3 via) {
    if (sweepBlocked(level, start, via, points.getLast(), context)) return false;
    Vec3 previous = start;
    for (var next : points) {
      if (sweepBlocked(level, previous, via, next, context)) return false;
      previous = next;
    }
    return true;
  }

  @Override
  public boolean sweepBlocked(
      Level level, Vec3 from, Vec3 bend, Vec3 to, CollisionContext context) {
    for (var whale : nearby.apply(HookGeometry.sweepBounds(from, bend, to))) {
      if (whale.pose().sweepBlocked(from, bend, to, HookGeometry::triangleIntersects)) return true;
    }
    return blocks.sweepBlocked(level, from, bend, to, context);
  }
}
