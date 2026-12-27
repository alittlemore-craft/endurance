package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.world.phys.Vec3;

final class RiderState {
  // A span passes above the head. On a vertical climb the strand runs in front of the chest.
  static Vec3 suspension(Mode mode, Vec3 tangent, double width, double height, float yaw) {
    double vertical = Math.clamp((Math.abs(tangent.y) - .48) / .45, 0, 1);
    vertical *= vertical * (3 - 2 * vertical);
    double lift = mode == Mode.TROLLEY ? 1.09 : 1.035;
    double forward = mode == Mode.HAND ? .42 : .5;
    double reach = width * (forward + (.78 - forward) * vertical);
    double rise = height * (lift + (.87 - lift) * vertical);
    if (mode == Mode.WRENCH) {
      // The rope supports the jaws. The hand hangs a fixed distance below
      // them even when a nearly vertical span runs past the rider's face.
      rise = height * .96 + WrenchPose.HANDLE_DROP;
      reach = width * .76;
    }
    double angle = Math.toRadians(yaw);
    return new Vec3(-Math.sin(angle) * reach, rise, Math.cos(angle) * reach);
  }

  enum Mode {
    HAND,
    TROLLEY,
    WRENCH,
    TETHER,
    PICKS,
    FALL
  }

  static final int HOLD = 12;
  static final int CROSS = 16;
  Mode mode = Mode.HAND;
  boolean exhaustionHang, stopped, waitForNeutral, braking, atFitting;
  double speed, lowering;
  int releasing, crossing, releaseKey;

  boolean riding() {
    return mode == Mode.TROLLEY || mode == Mode.WRENCH;
  }

  boolean clipped() {
    return riding() || mode == Mode.TETHER;
  }

  void reset(Mode next) {
    mode = next;
    stopped = braking = exhaustionHang = waitForNeutral = atFitting = false;
    speed = lowering = 0;
    releasing = crossing = releaseKey = 0;
  }

  // At an intact stopper the clip carries the rider. A free end supplies no such support.
  void resolve(boolean stamina, boolean gearIntact, boolean tether, boolean atStopper) {
    if (mode == Mode.TETHER) {
      if (!tether) reset(Mode.FALL);
      else exhaustionHang |= !stamina;
      return;
    }
    stopped = mode == Mode.TROLLEY && gearIntact && atStopper;
    if (stopped && !stamina) {
      crossing = 0;
      waitForNeutral = true;
    }
    if (gearIntact && (stamina || stopped)) return;
    reset(tether ? Mode.TETHER : Mode.FALL);
    exhaustionHang = tether && !stamina;
  }

  static double direction(int keys, Vec3 tangent, Vec3 look, float yaw) {
    int forward = axis(keys, RopeNetwork.FORWARD, RopeNetwork.BACK);
    int left = axis(keys, RopeNetwork.LEFT, RopeNetwork.RIGHT);
    Vec3 lateral = new Vec3(1, 0, 0).yRot((float) -Math.toRadians(yaw));
    double projection = look.scale(forward).add(lateral.scale(left)).dot(tangent);
    return Math.abs(projection) < .05 ? 0 : Math.signum(projection);
  }

  static int axis(int keys, int plus, int minus) {
    return ((keys & plus) != 0 ? 1 : 0) - ((keys & minus) != 0 ? 1 : 0);
  }

  void accelerate(double grade, double direction) {
    double gravity = -.046 * grade;
    double next = (speed * gravity > 0 ? speed : speed * .978) + gravity;
    braking = direction * next < 0;
    if (braking) next = Math.copySign(Math.max(0, Math.abs(next) - .075), next);
    else if (direction * gravity > 0) next += gravity * .55;
    speed = Math.clamp(next, -.6, .6);
  }
}
