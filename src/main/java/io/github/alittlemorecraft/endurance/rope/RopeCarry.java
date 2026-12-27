package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Keep ordinary walking, including acceleration and stepping, until the slack runs out. */
record RopeCarry(Vec3 pivot, double length, Vec3 second, double remaining) {
  RopeCarry(Vec3 pivot, double length) {
    this(pivot, length, null, 0);
  }

  boolean slack(Vec3 hand) {
    return hand.distanceTo(pivot) < length
        && (second == null || hand.distanceTo(second) < remaining);
  }

  boolean outward(Vec3 hand, Vec3 step) {
    return hand.subtract(step).subtract(pivot).dot(step) > 1.e-5;
  }

  Vec3 correction(Player player, Vec3 previousFeet) {
    Vec3 reach = Ropes.reach(player);
    return correction(previousFeet.add(reach), player.position().add(reach));
  }

  // A grip can start beyond the arm's reach. Stop further extension without
  // dragging the feet toward the strand on pickup or when the player turns.
  Vec3 correction(Vec3 before, Vec3 hand) {
    Vec3 result = constrain(pivot, length, before, hand);
    if (second != null) {
      result = constrain(second, remaining, before, result);
      if (result.distanceTo(pivot) > Math.max(length, before.distanceTo(pivot)) + 1.e-6)
        result = before;
    }
    return result == hand ? Vec3.ZERO : result.subtract(hand);
  }

  private static Vec3 constrain(Vec3 center, double stock, Vec3 before, Vec3 hand) {
    double limit = Math.max(stock, before.distanceTo(center));
    Vec3 offset = hand.subtract(center);
    double distance = offset.length();
    if (distance <= limit + 1.e-7) return hand;
    // Restrict a level step to the circle at hand height. Projecting onto the
    // sphere lifts the feet below a high knot and cancels grounded payout.
    if (before.y == hand.y) {
      double radius = Math.sqrt(Math.max(0, limit * limit - offset.y * offset.y));
      double scale = radius / offset.horizontalDistance();
      return new Vec3(center.x + offset.x * scale, hand.y, center.z + offset.z * scale);
    }
    return center.add(offset.scale(limit / distance));
  }

  Vec3 tangent(Vec3 motion, Vec3 correction) {
    if (correction == Vec3.ZERO) return motion;
    Vec3 inward = correction.normalize();
    return motion.subtract(inward.scale(Math.min(0, motion.dot(inward))));
  }
}
