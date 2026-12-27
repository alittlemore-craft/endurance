package io.github.alittlemorecraft.endurance.rope;

import java.util.Arrays;
import net.minecraft.world.phys.Vec3;

/** Reuse packed coordinates for repeated distance passes between collision checks. */
final class RopeLinks {
  private double[] x = {}, y = {}, z = {}, length = {};
  private boolean[] pinned = {};

  private int firstLoad, lastLoad;

  void relax(RopeLine line, int passes, int first, int last) {
    firstLoad = first;
    lastLoad = last;
    int n = line.points.size();
    if (x.length < n) {
      int cap = Math.max(n, Math.min(RopeLine.LIMIT * 2 + 1, x.length * 2));
      x = new double[cap];
      y = new double[cap];
      z = new double[cap];
      length = new double[cap];
      pinned = new boolean[cap];
    }
    Arrays.fill(pinned, 0, n, false);
    Arrays.fill(length, 0, n, .5);
    for (var entry : line.supports.entrySet()) {
      int i = entry.getKey();
      pinned[i] = true;
      double offset = entry.getValue().offset();
      if (i > 0) length[i] += offset;
      if (i + 1 < n) length[i + 1] -= offset;
    }
    for (int i = 0; i < n; i++) {
      Vec3 p = line.points.get(i);
      x[i] = p.x;
      y[i] = p.y;
      z[i] = p.z;
    }
    for (int pass = 0; pass < passes; pass++) {
      for (int i = 1; i < n; i++) constrain(i - 1, i);
      for (int i = n - 1; i > 0; i--) constrain(i - 1, i);
    }
    for (int i = 0; i < n; i++) if (!pinned[i]) line.points.set(i, new Vec3(x[i], y[i], z[i]));
  }

  private void constrain(int a, int b) {
    if (pinned[a] && pinned[b]) return;
    double dx = x[b] - x[a], dy = y[b] - y[a], dz = z[b] - z[a];
    double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
    if (dist < 1.e-6) return;
    double error = dist - length[b];
    double amount = (error < 0 ? error * .003 : error) / dist;
    // Beyond the outermost rider the loose tail follows a much heavier grip.
    // On the support side keep the same response as a rider holding the tip.
    double share =
        pinned[a] ? 0 : pinned[b] ? 1 : a == lastLoad ? 1.0 / 82 : b == firstLoad ? 81.0 / 82 : .5;
    if (!pinned[a]) {
      x[a] += dx * amount * share;
      y[a] += dy * amount * share;
      z[a] += dz * amount * share;
    }
    if (!pinned[b]) {
      x[b] -= dx * amount * (1 - share);
      y[b] -= dy * amount * (1 - share);
      z[b] -= dz * amount * (1 - share);
    }
  }
}
