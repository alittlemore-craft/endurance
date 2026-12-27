package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.world.phys.Vec3;

/** Resolve input against the strand at the grip before applying the rider's load. */
final class RopeTraversal {
  private static final double STEP = .26;
  private static final int MOVEMENT =
      RopeNetwork.IN
          | RopeNetwork.OUT
          | RopeNetwork.LEFT
          | RopeNetwork.RIGHT
          | RopeNetwork.FORWARD
          | RopeNetwork.BACK;
  private boolean waitForNeutral;
  private boolean suppressSwing;
  private int previousKeys, chosen;
  private Vec3 heading = Vec3.ZERO;

  record Step(double index, boolean climbing, Vec3 swing) {}

  void waitForNeutral() {
    waitForNeutral = true;
  }

  // A tick without a movement packet cannot establish that the player released the keys.
  void receive(int keys) {
    if ((keys & MOVEMENT) == 0) waitForNeutral = false;
  }

  boolean reeling(int keys) {
    return !waitForNeutral && (keys & (RopeNetwork.IN | RopeNetwork.OUT)) != 0;
  }

  Step move(RopeLine line, double index, int keys, float yaw, boolean grounded) {
    if (waitForNeutral) return new Step(index, false, Vec3.ZERO);
    Vec3 motion =
        new Vec3(
                axis(keys, RopeNetwork.LEFT, RopeNetwork.RIGHT),
                0,
                axis(keys, RopeNetwork.FORWARD, RopeNetwork.BACK))
            .normalize()
            .yRot((float) -Math.toRadians(yaw));
    boolean up = (keys & RopeNetwork.IN) != 0;
    boolean down = (keys & RopeNetwork.OUT) != 0;
    if (keys != previousKeys || motion.dot(heading) < .7) {
      chosen = 0;
      heading = motion;
      previousKeys = keys;
    }
    if (motion.lengthSqr() == 0) suppressSwing = false;
    if (!up && !down) return new Step(index, false, suppressSwing ? Vec3.ZERO : motion);
    suppressSwing = motion.lengthSqr() > 0;
    if (up == down) return new Step(index, false, Vec3.ZERO);

    var left = branch(line, index, -1, up, motion, grounded);
    var right = branch(line, index, 1, up, motion, grounded);
    Branch take;
    if (chosen != 0) take = chosen < 0 ? left : right;
    else if (left == null) take = right;
    else if (right == null) take = left;
    else if (Math.abs(left.alignment - right.alignment) < .05
        || Math.max(left.alignment, right.alignment) < .05) take = null;
    else take = left.alignment > right.alignment ? left : right;
    if (take == null) return new Step(index, false, Vec3.ZERO);
    if (up && motion.lengthSqr() > 0 && left != null && right != null) chosen = take.direction;
    double target = index + STEP * take.direction * take.speed;
    if (take.direction * (target - take.limit) > 0) target = take.limit;
    return new Step(target, take.climbing && target != index, Vec3.ZERO);
  }

  private static int axis(int keys, int positive, int negative) {
    return ((keys & positive) != 0 ? 1 : 0) - ((keys & negative) != 0 ? 1 : 0);
  }

  private record Branch(
      int direction, int limit, double alignment, double speed, boolean climbing) {}

  private static Branch branch(
      RopeLine line, double index, int direction, boolean up, Vec3 motion, boolean grounded) {
    int next = direction < 0 ? (int) Math.ceil(index) - 1 : (int) index + 1;
    if (next < 0 || next > line.end()) return null;
    Integer ahead = direction < 0 ? line.supports.floorKey(next) : line.supports.ceilingKey(next);
    Integer behind =
        direction < 0 ? line.supports.ceilingKey(next + 1) : line.supports.floorKey(next - 1);
    if (ahead != null && behind != null) {
      // The loaded V can be steeper than 45 degrees on both sides of a level bridge.
      Vec3 span = line.at(ahead).subtract(line.at(behind));
      if (span.horizontalDistance() > 1e-6
          && Math.abs(span.y) <= span.horizontalDistance() + 1e-7) {
        double along = horizontal(span).dot(motion);
        if (!up || along < .05) return null;
        return new Branch(direction, ahead, along, Math.min(along, 1), span.y > .001);
      }
    }
    int end = ahead != null ? ahead : direction < 0 ? 0 : line.end();
    Vec3 delta = line.at(next).subtract(line.at(next - direction));
    boolean rising = delta.y > 0;
    // A flat loose strand over the lip has no useful vertical tangent yet.
    if (Math.abs(delta.y) < .025
        || grounded && !up && (ahead == null || behind == null)
        || index == 0 && line.loose(0)
        || index == line.end() && line.loose(line.end())) {
      rising = ahead != null && (behind == null || line.at(ahead).y > line.at(behind).y);
    }
    // The loaded low point moves under the rider. Measure a full block of
    // ascent from the grip, even when the first vertex is only a fraction away.
    double probe = index + direction * Math.min(2, Math.abs(end - index));
    Vec3 toward = line.at(probe).subtract(line.at(index));
    if (up && motion.lengthSqr() > 0 && toward.y > .025) rising = true;
    if (up != rising) return null;
    // Stop at the turning point rather than crossing the bottom on a fractional step.
    if (next != end && (line.at(next + direction).y - line.at(next).y) * (up ? 1 : -1) < -.025)
      end = next;
    return new Branch(direction, end, horizontal(toward).dot(motion), 1, up);
  }

  private static Vec3 horizontal(Vec3 vector) {
    return new Vec3(vector.x, 0, vector.z).normalize();
  }
}
