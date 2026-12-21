package io.github.alittlemorecraft.endurance.rope;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Collision shapes are shared by neighbouring links for the duration of one level tick. */
final class RopeTerrain implements RopeLine.Terrain {
  private static final double RADIUS = .055;
  private final Level level;
  private final Long2ObjectOpenHashMap<List<AABB>> blocks = new Long2ObjectOpenHashMap<>();

  private final Long2ByteOpenHashMap clearance = new Long2ByteOpenHashMap();

  RopeTerrain(Level level) {
    this.level = level;
  }

  static boolean resolve(
      List<Vec3> points,
      IntPredicate fixed,
      RopeLine.Terrain terrain,
      @Nullable List<Vec3> previous) {
    for (int pass = 0; pass < 10; pass++) {
      boolean changed = false;
      for (int j = 1; j < points.size(); j++) {
        int i = (pass & 1) == 0 ? j - 1 : points.size() - 1 - j;
        Vec3 a = points.get(i), b = points.get(i + 1);
        Vec3 correction = terrain.correction(a, b);
        if (correction == null) continue;
        boolean fixedA = fixed.test(i), fixedB = fixed.test(i + 1);
        if (fixedA && fixedB) continue;
        if (fixedA || fixedB) correction = correction.scale(2);
        if (!fixedA) shift(points, i, correction, terrain, previous);
        if (!fixedB) shift(points, i + 1, correction, terrain, previous);
        changed = true;
      }
      if (!changed) return pass > 0;
    }
    // At a stair seam the shallowest separating direction can point into
    // another block. Slide one endpoint along a face. Clipping successive
    // links to their first clear point can collapse the whole free end.
    for (int i = 0; i + 1 < points.size(); i++) {
      Vec3 a = points.get(i), b = points.get(i + 1);
      if (terrain.correction(a, b) == null) continue;
      Vec3 left = fixed.test(i) ? null : clear(points, i, i + 1, terrain);
      Vec3 right = fixed.test(i + 1) ? null : clear(points, i + 1, i, terrain);
      if (left != null && (right == null || left.lengthSqr() < right.lengthSqr()))
        shift(points, i, left, terrain, previous);
      else if (right != null) shift(points, i + 1, right, terrain, previous);
    }
    return true;
  }

  private static @Nullable Vec3 clear(
      List<Vec3> points, int i, int other, RopeLine.Terrain terrain) {
    Vec3 a = points.get(i), b = points.get(other);
    Vec3 best = null;
    int neighbour = i + (i - other);
    for (var axis : Direction.Axis.values()) {
      Vec3 target = terrain.sweep(a, a.with(axis, b.get(axis)));
      if (terrain.correction(target, b) != null) continue;
      double near = 0, far = 1;
      for (int step = 0; step < 12; step++) {
        double t = (near + far) * .5;
        if (terrain.correction(a.lerp(target, t), b) == null) far = t;
        else near = t;
      }
      Vec3 candidate = a.lerp(target, far);
      if (neighbour >= 0
          && neighbour < points.size()
          && terrain.correction(candidate, points.get(neighbour)) != null) continue;
      Vec3 delta = candidate.subtract(a);
      if (best == null || delta.lengthSqr() < best.lengthSqr()) best = delta;
    }
    return best;
  }

  private static void shift(
      List<Vec3> points,
      int index,
      Vec3 correction,
      RopeLine.Terrain terrain,
      @Nullable List<Vec3> previous) {
    Vec3 point = points.get(index);
    Vec3 cleared = terrain.sweep(point, point.add(correction));
    points.set(index, cleared);
    if (previous != null) previous.set(index, previous.get(index).add(cleared.subtract(point)));
  }

  @Override
  public Vec3 sweep(Vec3 from, Vec3 to) {
    if (!level.hasChunk(Mth.floor(to.x) >> 4, Mth.floor(to.z) >> 4)) return from;
    // Several adjacent links cross the same air in both half-steps. A
    // negative broad-phase query is valid only for this level tick.
    if (from.distanceToSqr(to) < .25 && clear(from, to)) return to;
    var volume = new AABB(from, from).inflate(RADIUS);
    return from.add(Entity.collideBoundingBox(null, to.subtract(from), volume, level, List.of()));
  }

  private boolean clear(Vec3 a, Vec3 b) {
    int x = Mth.floor(a.x) & ~1, y = Mth.floor(a.y) & ~1, z = Mth.floor(a.z) & ~1;
    if (b.x < x - .125
        || b.x > x + 2.125
        || b.z < z - .125
        || b.z > z + 2.125
        || b.y < y - .125
        || b.y > y + 2.125) return false;
    long key = BlockPos.asLong(x, y, z);
    byte status = clearance.get(key);
    if (status == 0) {
      var bounds = new AABB(x, y, z, x + 2, y + 2, z + 2).inflate(RADIUS + .125);
      status = (byte) (level.getBlockCollisions(null, bounds).iterator().hasNext() ? -1 : 1);
      clearance.put(key, status);
    }
    return status > 0;
  }

  private List<AABB> boxes(BlockPos pos) {
    long key = pos.asLong();
    List<AABB> cached = blocks.get(key);
    if (cached != null) return cached;
    var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    List<AABB> boxes;
    if (chunk == null) {
      boxes = List.of(new AABB(pos));
    } else {
      var shape = chunk.getBlockState(pos).getCollisionShape(level, pos);
      if (shape.isEmpty()) boxes = List.of();
      else {
        boxes = new ArrayList<>();
        for (AABB box : shape.toAabbs()) boxes.add(box.move(pos).inflate(RADIUS));
      }
    }
    blocks.put(key, boxes);
    return boxes;
  }

  @Override
  public @Nullable Vec3 correction(Vec3 a, Vec3 b) {
    var bounds = new AABB(a, b).inflate(RADIUS);
    // Fences and walls can extend into the cell above their own.
    for (BlockPos pos :
        BlockPos.betweenClosed(
            Mth.floor(bounds.minX),
            Mth.floor(bounds.minY) - 1,
            Mth.floor(bounds.minZ),
            Mth.floor(bounds.maxX),
            Mth.floor(bounds.maxY),
            Mth.floor(bounds.maxZ))) {
      for (AABB box : boxes(pos)) {
        Vec3 correction = separate(a, b, box);
        if (correction != null) return correction;
      }
    }
    return null;
  }

  // The three box axes and their crosses with the strand are the separating axes
  // for a segment and a box. Moving along the shallowest one clears the whole link.
  static @Nullable Vec3 separate(Vec3 a, Vec3 b, AABB box) {
    if (Math.max(a.x, b.x) <= box.minX + 1e-7
        || Math.min(a.x, b.x) >= box.maxX - 1e-7
        || Math.max(a.y, b.y) <= box.minY + 1e-7
        || Math.min(a.y, b.y) >= box.maxY - 1e-7
        || Math.max(a.z, b.z) <= box.minZ + 1e-7
        || Math.min(a.z, b.z) >= box.maxZ - 1e-7) return null;
    Vec3 segment = b.subtract(a);
    Vec3 center = a.lerp(b, .5).subtract(box.getCenter());
    Vec3 closest = null;
    double depth = Double.POSITIVE_INFINITY;
    for (int i = 0; i < 6; i++) {
      Vec3 axis =
          switch (i) {
            case 0 -> new Vec3(1, 0, 0);
            case 1 -> new Vec3(0, 1, 0);
            case 2 -> new Vec3(0, 0, 1);
            case 3 -> new Vec3(0, segment.z, -segment.y).normalize();
            case 4 -> new Vec3(-segment.z, 0, segment.x).normalize();
            default -> new Vec3(segment.y, -segment.x, 0).normalize();
          };
      if (axis == Vec3.ZERO) continue;
      double distance = center.dot(axis);
      double overlap =
          .5
                  * (Math.abs(axis.x) * box.getXsize()
                      + Math.abs(axis.y) * box.getYsize()
                      + Math.abs(axis.z) * box.getZsize()
                      + Math.abs(segment.dot(axis)))
              - Math.abs(distance);
      if (overlap <= 1e-7) return null;
      if (overlap < depth) {
        depth = overlap;
        closest = axis.scale(Math.copySign(overlap + 1e-6, distance));
      }
    }
    return closest;
  }
}
