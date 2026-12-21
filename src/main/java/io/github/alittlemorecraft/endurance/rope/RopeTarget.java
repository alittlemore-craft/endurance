package io.github.alittlemorecraft.endurance.rope;

import java.util.List;
import net.minecraft.world.phys.Vec3;

record RopeTarget(double index, double distance, double miss) {
  private static final double CATCH_RANGE = 2;

  static boolean reachable(net.minecraft.world.entity.player.Player player, Vec3 point) {
    return player.getBoundingBox().distanceToSqr(point) <= CATCH_RANGE * CATCH_RANGE;
  }

  static RopeTarget aim(Vec3 eye, Vec3 look, double range, List<Vec3> points) {
    return aim(eye, look, range, points, 0, 0);
  }

  static boolean separated(Iterable<Integer> fittings, double from, double to) {
    for (int i : fittings) if (i > Math.min(from, to) && i < Math.max(from, to)) return true;
    return false;
  }

  static RopeTarget across(
      Vec3 eye,
      Vec3 look,
      double range,
      List<Vec3> points,
      List<RopeNetwork.Fitting> fittings,
      double grip) {
    int first = 0, last = points.size() - 1;
    for (var fitting : fittings) {
      int i = fitting.index();
      if (i < grip) first = Math.max(first, i);
      if (i > grip) last = Math.min(last, i);
    }
    return aim(eye, look, range, points, first, last);
  }

  private static RopeTarget aim(
      Vec3 eye, Vec3 look, double range, List<Vec3> points, int first, int last) {
    RopeTarget nearest = null;
    for (int i = 0; i < points.size(); i++) {
      if (first < last && i >= first && i < last) continue;
      Vec3 a = points.get(i).subtract(eye);
      if (a.lengthSqr() > (range + 2) * (range + 2)) continue;
      Vec3 edge = i + 1 < points.size() ? points.get(i + 1).subtract(points.get(i)) : Vec3.ZERO;
      double along = edge.dot(look);
      double perpendicular = edge.lengthSqr() - along * along;
      double t =
          perpendicular < 1e-8
              ? 0
              : Math.clamp((along * a.dot(look) - a.dot(edge)) / perpendicular, 0, 1);
      if (first < last && i + t >= first && i + t <= last) continue;
      Vec3 delta = a.add(edge.scale(t));
      double depth = delta.dot(look);
      if (depth < 0 || depth > range + .06) continue;
      double miss = Math.max(0, delta.lengthSqr() - depth * depth);
      if (miss > .18 * .18) continue;
      if (nearest == null
          || miss < nearest.miss - 1.e-4
          || miss <= nearest.miss + 1.e-4 && depth < nearest.distance - .4)
        nearest = new RopeTarget(i + t, depth, miss);
    }
    return nearest;
  }
}
