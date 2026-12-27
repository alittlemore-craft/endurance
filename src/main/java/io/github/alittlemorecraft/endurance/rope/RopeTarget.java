package io.github.alittlemorecraft.endurance.rope;

import java.util.List;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

record RopeTarget(double index, double distance, double miss) {
  static final double CATCH_RANGE = 2;

  static double catchRange(Player player) {
    if (player.onGround() || player.getAbilities().flying) return CATCH_RANGE;
    // Compare the last travelled step on both sides, before gravity accelerates the next one.
    double dy =
        player.level().isClientSide() ? player.getY() - player.yo : player.getKnownMovement().y;
    return fallingRange(dy);
  }

  static double fallingRange(double dy) {
    return CATCH_RANGE + Math.clamp((-dy - .4) / .4, 0, 1);
  }

  static boolean reachable(Player player, Vec3 point) {
    return reachable(player, point, CATCH_RANGE);
  }

  static boolean reachable(Player player, Vec3 point, double range) {
    return player.getBoundingBox().distanceToSqr(point) <= range * range;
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
