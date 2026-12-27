package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.world.phys.Vec3;

final class Trolley {
  private static final double KNOT_CLEARANCE = 1.7; // Half-block links.

  private Trolley() {}

  static double wear(double from, double to) {
    return Math.abs(to - from) / 16;
  }

  static double advance(
      RiderState state, RopeLine line, double index, int keys, Vec3 look, float yaw) {
    if (state.atFitting) return index;
    Vec3 tangent =
        line.at(Math.min(line.end(), index + 1))
            .subtract(line.at(Math.max(0, index - 1)))
            .normalize();
    state.accelerate(tangent.y, RiderState.direction(keys, tangent, look, yaw));
    double to = Math.clamp(index + 2 * state.speed, 0, line.end());
    int direction = Double.compare(to, index);
    if (direction != 0) {
      int next = direction > 0 ? (int) index + 1 : (int) Math.ceil(index) - 1;
      for (int node = next;
          node >= 0 && node <= line.end() && (node - to) * direction <= KNOT_CLEARANCE;
          node += direction) {
        var support = line.supports.get(node);
        boolean stopper = state.mode == RiderState.Mode.TROLLEY && line.stoppers.containsKey(node);
        if (support == null && !stopper) continue;
        // Leave room for the jaws or wheels before the wrap around the log.
        double stop = node;
        if (!stopper && support != null && support.kind() == RopeLine.Kind.KNOT) {
          stop -= KNOT_CLEARANCE * direction;
          if ((stop - index) * direction < 0) stop = index;
        }
        if ((stop - to) * direction > 0) break;
        state.atFitting = support != null;
        state.speed = 0;
        state.stopped = stopper;
        return stop;
      }
    }
    if (to == 0 || to == line.end()) state.speed = 0;
    return to;
  }

  static int sign(RopeLine line, int node, int up) {
    double diff = line.at(Math.min(line.end(), node + 1)).y - line.at(Math.max(0, node - 1)).y;
    return diff > 0 ? up : -up;
  }
}
