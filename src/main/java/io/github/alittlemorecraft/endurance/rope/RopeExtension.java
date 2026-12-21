package io.github.alittlemorecraft.endurance.rope;

import java.util.TreeMap;
import net.minecraft.world.phys.Vec3;

final class RopeExtension {
  private RopeExtension() {}

  static void add(RopeLine line, int index, RopeLine.Terrain terrain) {
    boolean first = index == 0;
    var p = line.at(index);
    Vec3 direction = p.subtract(line.at(first ? 1 : index - 1)).normalize();
    if (direction.lengthSqr() < .01) direction = new Vec3(0, -1, 0);
    if (first) {
      var fixed = new TreeMap<>(line.supports);
      line.supports.clear();
      fixed.forEach((i, s) -> line.supports.put(i + 2, s));
    }
    for (int i = 0; i < 2; i++) {
      Vec3 next = terrain.sweep(p, p.add(direction.scale(.35)));
      if (next.distanceToSqr(p) < .01) {
        // A vertical end already resting on the floor must unfold sideways.
        direction = new Vec3(1, 0, 0);
        next = terrain.sweep(p, p.add(direction.scale(.22)));
      }
      int at = first ? 0 : line.points.size();
      line.points.add(at, next);
      line.previous.add(at, next);
      p = next;
    }
    line.revision++;
  }
}
