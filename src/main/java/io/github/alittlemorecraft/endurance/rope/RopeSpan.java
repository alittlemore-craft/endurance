package io.github.alittlemorecraft.endurance.rope;

import java.util.Arrays;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Project the links between supports together, so neither end owns the slack. */
final class RopeSpan {
  private final Vec3[] direction;
  private final double[] mass, pivot, force, next, length;

  RopeSpan(int count) {
    direction = new Vec3[count];
    mass = new double[count];
    pivot = new double[count];
    force = new double[count];
    next = new double[count];
    length = new double[count];
  }

  int capacity() {
    return direction.length;
  }

  void project(RopeLine line, int start, int end, List<RopeLine.Load> loads) {
    int n = end - start;
    Vec3 a = line.points.get(start), b = line.points.get(end);
    double stock = line.stock(start, end);
    if (line.taut.contains(line.supports.get(end)) && line.supports.containsKey(start)) {
      var axis = b.subtract(a).normalize();
      Vec3 down = new Vec3(0, -1, 0).add(axis.scale(axis.y));
      double load = 0;
      for (var rider : loads)
        if (rider.index() > start && rider.index() < end)
          load += Math.sin(Math.PI * (rider.index() - start) / n);
      double sag = Math.min(.025 + .065 * load, Math.min(.16, a.distanceTo(b) * .02));
      for (int j = 1; j < n; j++) {
        double t = j / (double) n;
        line.points.set(start + j, a.lerp(b, t).add(down.scale(4 * sag * t * (1 - t))));
      }
      return;
    }
    if (a.distanceTo(b) >= stock - 1.e-6) {
      for (int j = 1; j < n; j++)
        line.points.set(start + j, a.lerp(b, line.stock(start, start + j) / stock));
      return;
    }
    Arrays.fill(mass, 0, n + 1, 1);
    for (var load : loads) {
      if (load.hand() != null || load.index() <= start || load.index() >= end) continue;
      double at = load.index() - start;
      int j = (int) at;
      mass[j] += 80 * (1 - (at - j));
      mass[j + 1] += 80 * (at - j);
    }
    mass[0] = mass[n] = Double.POSITIVE_INFINITY;
    for (int j = 0; j < n; j++) length[j] = line.stock(start + j, start + j + 1);
    for (int pass = 0; pass < 5; pass++) {
      // Only adjacent length constraints share a particle. Eliminate the
      // lower diagonal, then back substitute for each link's tension.
      double worst = 0;
      for (int j = 0; j < n; j++) {
        Vec3 v = line.points.get(start + j + 1).subtract(line.points.get(start + j));
        double dist = v.length();
        direction[j] = dist < 1.e-8 ? Vec3.ZERO : v.scale(1 / dist);
        double error = dist - length[j];
        worst = Math.max(worst, error);
        double coupling = j == 0 ? 0 : direction[j].dot(direction[j - 1]) / mass[j];
        // Across a sharp fold the coupling changes sign. Compression
        // on a slack link must not become a pull on the opposite leg.
        if (coupling < 0 && (force[j - 1] < 0 || error < 0)) coupling = 0;
        double diag = 1 / mass[j] + 1 / mass[j + 1] + 1.e-7;
        if (j != 0) {
          next[j - 1] = coupling / pivot[j - 1];
          diag -= coupling * next[j - 1];
          error += force[j - 1] * next[j - 1];
        }
        pivot[j] = diag;
        force[j] = error;
      }
      if (worst < .00001) break;
      for (int j = n - 1; j >= 0; j--) {
        double tension = force[j] / pivot[j];
        if (j + 1 < n) tension += next[j] * force[j + 1];
        force[j] = Math.max(0, tension);
      }
      for (int j = 1; j < n; j++) {
        Vec3 delta =
            direction[j]
                .scale(force[j])
                .subtract(direction[j - 1].scale(force[j - 1]))
                .scale(1 / mass[j]);
        if (delta.lengthSqr() > .25) delta = delta.normalize().scale(.5);
        line.points.set(start + j, line.points.get(start + j).add(delta));
      }
    }
  }
}
