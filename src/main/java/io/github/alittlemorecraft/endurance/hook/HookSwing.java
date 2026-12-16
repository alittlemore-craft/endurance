package io.github.alittlemorecraft.endurance.hook;

import net.minecraft.world.phys.Vec3;

final class HookSwing {
  static final double MIN_LENGTH = 0.4;
  static final double TAUT_DISTANCE = 0.012;

  private static final double STABILIZED_SWING = 0.76;

  private HookSwing() {}

  static double reelStep(boolean wind, boolean payOut, double speed) {
    if (wind) return -speed;
    return payOut ? HookItem.REEL_OUT : 0;
  }

  static double lengthAfterReel(double length, double maximum, double step) {
    return Math.clamp(length + step, MIN_LENGTH, maximum);
  }

  static Vec3 prepareTravel(
      Vec3 motion,
      Vec3 offset,
      double radius,
      double reelStep,
      boolean airborne,
      boolean stabilize) {
    double distance = offset.length();
    if (distance < TAUT_DISTANCE) return motion;
    Vec3 outward = offset.scale(1 / distance);
    double radial = motion.dot(outward);
    boolean followsPayout =
        reelStep > 0
            && airborne
            && offset.y < -0.1
            && distance >= radius - reelStep - TAUT_DISTANCE;
    boolean taut = followsPayout || distance + Math.max(0, radial) >= radius - TAUT_DISTANCE;
    Vec3 tangent = motion.subtract(outward.scale(radial));
    if (airborne) {
      // Vanilla air resistance otherwise dissipates a swing much faster than the reference.
      double swingGain = taut ? reelStep < 0 ? 1.017 : 1.047 : 1.01;
      tangent = tangent.scale(stabilize && taut && offset.y < -0.1 ? STABILIZED_SWING : swingGain);
    }
    if (taut) {
      if (followsPayout) radial = Math.max(radial, reelStep);
      radial = Math.min(radial, Math.max(0, radius - distance));
      // A corrected length can leave part of the next winding step slack.
      if (reelStep < 0) radial = Math.min(radial, Math.max(reelStep, radius - distance));
    }
    return tangent.add(outward.scale(radial));
  }

  static Vec3 keepTangent(Vec3 motion, Vec3 offset, double radius) {
    if (offset.length() < radius - TAUT_DISTANCE) return motion;
    return RopePath.tangent(motion, offset.normalize());
  }

  static Vec3 jump(Vec3 carriedMotion, Vec3 view, int agility) {
    Vec3 forward = new Vec3(view.x, 0, view.z).normalize().scale(0.18);
    return new Vec3(
        carriedMotion.x + forward.x,
        Math.max(carriedMotion.y, 0) + 0.29 + 0.04 * agility,
        carriedMotion.z + forward.z);
  }
}
