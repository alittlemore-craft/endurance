package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.world.phys.Vec3;

/** The first span inward from a terminal knot. Inventory changes are always whole units. */
record FixedSpan(int end, int next) {
  enum Result {
    SHORT,
    BLOCKED,
    STOPPER,
    TIED,
    TAUT,
    RETURNED,
    ADDED,
    LIMIT
  }

  static FixedSpan at(RopeLine line, int end) {
    if (end != 0 && end != line.end()) return null;
    var support = line.supports.get(end);
    if (support == null || support.kind() == RopeLine.Kind.RING) return null;
    var other = end == 0 ? line.supports.higherEntry(end) : line.supports.lowerEntry(end);
    if (other == null || other.getValue().kind() == RopeLine.Kind.RING) return null;
    return new FixedSpan(end, other.getKey());
  }

  static Result tie(RopeLine line, int end, RopeLine.Support target, RopeLine.Terrain terrain) {
    if (line.stoppers.containsKey(end)) return Result.STOPPER;
    int next = end == 0 ? line.supports.firstKey() : line.supports.lastKey();
    var start = line.at(next);
    double spare = line.stock(end, next) - start.distanceTo(target.pin());
    if (spare < -1.e-6) return Result.SHORT;
    if (!clear(start, target.pin(), terrain)) return Result.BLOCKED;
    line.install(end, target, terrain);
    var span = at(line, end);
    if (span != null && spare < 1 - 1.e-6) span.tighten(line);
    return Result.TIED;
  }

  private static boolean clear(Vec3 start, Vec3 stop, RopeLine.Terrain terrain) {
    int count = Math.max(1, (int) Math.ceil(start.distanceTo(stop) / 2));
    Vec3 a = start;
    for (int i = 1; i <= count; i++) {
      Vec3 b = start.lerp(stop, i / (double) count);
      if (terrain.correction(a, b) != null) return false;
      a = b;
    }
    return true;
  }

  private void tighten(RopeLine line) {
    if (line.taut.add(line.supports.get(Math.max(end, next)))) line.revision++;
  }

  Result adjust(RopeLine line, boolean pay, RopeLine.Terrain terrain) {
    Vec3 a = line.at(end), b = line.at(next);
    var support = line.supports.get(Math.max(end, next));
    if (pay) {
      if (line.units() == RopeLine.LIMIT) return Result.LIMIT;
      line.taut.remove(support);
      int first = end == 0 ? 1 : end;
      var inside = line.at(end == 0 ? 1 : end - 1);
      for (int i = 0; i < 2; i++) {
        Vec3 point = a.lerp(inside, (i + 1) / 3.);
        int index = end == 0 ? first + i : first;
        line.points.add(index, point);
        line.previous.add(index, point);
      }
      line.shiftSupports(first - 1, 2);
      return Result.ADDED;
    }
    if (!clear(a, b, terrain)) return Result.BLOCKED;
    double spare = line.stock(end, next) - a.distanceTo(b);
    if (spare < -1.e-6) return Result.SHORT;
    if (spare < 1 - 1.e-6 || Math.abs(end - next) <= 2) {
      tighten(line);
      return Result.TAUT;
    }
    int first = end == 0 ? 1 : end - 2;
    if (!line.stoppers.subMap(first, first + 2).isEmpty()) return Result.STOPPER;
    line.points.subList(first, first + 2).clear();
    line.previous.subList(first, first + 2).clear();
    line.shiftSupports(first - 1, -2);
    if (spare < 2 - 1.e-6) line.taut.add(support);
    return Result.RETURNED;
  }
}
