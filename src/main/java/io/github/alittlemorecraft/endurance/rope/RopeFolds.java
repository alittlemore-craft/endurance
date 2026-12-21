package io.github.alittlemorecraft.endurance.rope;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.BitSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Local contact constraints for a pile of slack. */
final class RopeFolds {
  // Allow for compression under the next gravity step and the square cross section.
  private static final double CLEARANCE = .145;
  private final List<Vec3> points;
  private final List<Vec3> previous;
  private final RopeLine.Terrain terrain;
  private final BitSet fixed = new BitSet();
  private boolean moved;

  RopeFolds(RopeLine line, RopeLine.Terrain terrain, List<RopeLine.Load> loads) {
    points = line.points;
    previous = line.previous;
    this.terrain = terrain;
    line.supports.keySet().forEach(fixed::set);
    for (var load : loads) fixed.set((int) Math.round(load.index()));
  }

  void settle(BitSet resting) {
    // Index the midpoints of long strands once per substep. The query radius
    // covers both half-links, their thickness and movement during projection.
    int size = points.size();
    var bins = size > 80 ? new Long2IntOpenHashMap(size) : null;
    int[] next = bins == null ? null : new int[size];
    BitSet nearby = new BitSet(size);
    if (bins != null) {
      bins.defaultReturnValue(-1);
      for (int j = 0; j < size - 1; j++) {
        Vec3 p = points.get(j).lerp(points.get(j + 1), .5);
        next[j] = bins.put(BlockPos.containing(p).asLong(), j);
      }
    } else nearby.set(0, size);
    for (int pass = 0; pass < 4; pass++) {
      moved = false;
      for (int i = 0; i < size - 1; i++) {
        if (bins != null) {
          Vec3 p = points.get(i).lerp(points.get(i + 1), .5);
          nearby.clear();
          nearby.set(i + 1, Math.min(size, i + 3));
          for (var cell :
              BlockPos.betweenClosed(
                  BlockPos.containing(p.add(-1, -1, -1)), BlockPos.containing(p.add(1, 1, 1)))) {
            for (int j = bins.get(cell.asLong()); j > i; j = next[j]) nearby.set(j);
          }
        }
        for (int j = nearby.nextSetBit(i + 1); j >= 0; j = nearby.nextSetBit(j + 1)) {
          Vec3 a = points.get(i), b = points.get(j);
          double d2 = a.distanceToSqr(b);
          if (j - i <= 2 && resting.get(i) && resting.get(j)) {
            // Resisting compression across two links also limits hairpin bends.
            double space = j == i + 1 ? .4 : .48;
            if (d2 < space * space) {
              Vec3 shift =
                  b.subtract(a).normalize().scale(Math.min(.04, (space - Math.sqrt(d2)) * .35));
              move(i, shift.reverse());
              move(j, shift);
            }
          }
          if (j - i < 2 || j + 1 >= points.size()) continue;
          if (d2 <= 1.6) separate(i, j);
        }
      }
      if (!moved) break;
    }
  }

  // Project onto the closest points of the two links. Moving their endpoints
  // in proportion to the contact weights keeps crossed strands from interleaving.
  private void separate(int i, int j) {
    Vec3 a = points.get(i), b = points.get(j);
    Vec3 c = points.get(i + 1), d = points.get(j + 1);
    if (apart(a.x, c.x, b.x, d.x) || apart(a.z, c.z, b.z, d.z) || apart(a.y, c.y, b.y, d.y)) return;
    Vec3 u = c.subtract(a);
    Vec3 v = d.subtract(b);
    Vec3 gap = b.subtract(a);
    double uu = u.lengthSqr(), vv = v.lengthSqr(), uv = u.dot(v);
    double ug = u.dot(gap), vg = v.dot(gap);
    if (uu < 1.e-8 || vv < 1.e-8) return;
    double det = uu * vv - uv * uv;
    double s = det < 1.e-9 ? 0 : Math.clamp((ug * vv - vg * uv) / det, 0, 1);
    double t = Math.clamp((s * uv - vg) / vv, 0, 1);
    s = Math.clamp((ug + t * uv) / uu, 0, 1);
    Vec3 n = gap.add(v.scale(t)).subtract(u.scale(s));
    if (n.lengthSqr() >= CLEARANCE * CLEARANCE) return;
    Vec3 normal = n.lengthSqr() < 1.e-10 ? u.cross(v).normalize() : n.normalize();
    Vec3 shift = normal.scale((CLEARANCE - n.length()) * .58);
    move(i, shift.scale(s - 1));
    move(i + 1, shift.scale(-s));
    move(j, shift.scale(1 - t));
    move(j + 1, shift.scale(t));
  }

  private static boolean apart(double a, double b, double c, double d) {
    return Math.max(a, b) + CLEARANCE < Math.min(c, d)
        || Math.max(c, d) + CLEARANCE < Math.min(a, b);
  }

  private void move(int i, Vec3 delta) {
    if (delta.lengthSqr() < 1.e-10 || fixed.get(i)) return;
    Vec3 p = points.get(i);
    Vec3 next = terrain.sweep(p, p.add(delta));
    moved |= p.distanceToSqr(next) > 1.e-10;
    points.set(i, next);
    previous.set(i, previous.get(i).add(next.subtract(p)));
  }
}
