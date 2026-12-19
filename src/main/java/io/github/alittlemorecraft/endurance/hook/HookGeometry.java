package io.github.alittlemorecraft.endurance.hook;

import io.github.alittlemorecraft.endurance.ledge.LedgeFrame;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/** Coordinate and collision adapter for the terrain and independently moving bodies. */
public interface HookGeometry {
  double SURFACE_CLEARANCE = 0.025;

  default List<LedgeFrame> ledgeFrames(Level level, AABB bounds) {
    return List.of(LedgeFrame.TERRAIN);
  }

  default @Nullable LedgeFrame deck(Level level, UUID id) {
    return null;
  }

  default Vec3 toWorld(Player player, Vec3 point) {
    return point;
  }

  default Vec3 toRenderWorld(Player player, Vec3 point) {
    return toWorld(player, point);
  }

  default Vec3 toPlayerCoordinates(Player player, Vec3 world) {
    return world;
  }

  default Vec3 toWorldMotion(Player player, Vec3 localMotion) {
    return toWorld(player, player.position().add(localMotion))
        .subtract(toWorld(player, player.position()));
  }

  default Vec3 toPlayerMotion(Player player, Vec3 worldMotion) {
    Vec3 origin = toWorld(player, player.position());
    return toPlayerCoordinates(player, origin.add(worldMotion))
        .subtract(toPlayerCoordinates(player, origin));
  }

  default @Nullable Hit trace(Level level, Vec3 from, Vec3 to, CollisionContext context) {
    if (from.distanceToSqr(to) < 1.0E-10) return null;
    return BlockGetter.traverseBlocks(
        from,
        to,
        context,
        (collision, cell) -> {
          var chunk = level.getChunkSource().getChunkNow(cell.getX() >> 4, cell.getZ() >> 4);
          if (chunk == null) return unloaded(cell.immutable());
          var state = chunk.getBlockState(cell);
          BlockHitResult hit = state.getCollisionShape(level, cell, collision).clip(from, to, cell);
          if (hit == null) return null;
          BlockPos block = hit.getBlockPos().immutable();
          return blockHit(
              level,
              hit,
              from,
              to,
              collision,
              point ->
                  new Attachment() {
                    @Override
                    public Vec3 world() {
                      return point;
                    }

                    @Override
                    public boolean valid(Level current) {
                      return current == level
                          && loaded(current, block)
                          && current.getBlockState(block) == state;
                    }
                  });
        },
        ignored -> null);
  }

  default boolean blocked(Level level, Vec3 from, Vec3 to, CollisionContext context) {
    return trace(level, from, to, context) != null;
  }

  default boolean covered(Level level, Vec3 point) {
    return false;
  }

  private static Hit unloaded(BlockPos block) {
    // An unobserved segment cannot take a bend or anchor until its terrain is known.
    return new Hit(
        block,
        new Attachment() {
          @Override
          public @Nullable Vec3 world() {
            return null;
          }

          @Override
          public boolean valid(Level current) {
            return false;
          }
        },
        Vec3.ZERO,
        List.of());
  }

  static boolean loaded(Level level, BlockPos position) {
    return level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4) != null;
  }

  static Hit blockHit(
      Level level,
      BlockHitResult hit,
      Vec3 from,
      Vec3 to,
      CollisionContext context,
      Function<Vec3, Attachment> attach) {
    BlockPos block = hit.getBlockPos().immutable();
    Vec3 point = hit.getLocation();
    var step = hit.getDirection().getNormal();
    Vec3 outward = new Vec3(step.getX(), step.getY(), step.getZ());
    var corners = new ArrayList<Attachment>();
    var shape = level.getBlockState(block).getCollisionShape(level, block, context);
    for (AABB component : shape.toAabbs()) {
      AABB bounds = component.move(block);
      if (bounds.inflate(0.0001).contains(point)) {
        addCorners(bounds, from, to, attach, corners);
      }
    }
    Attachment contact = attach.apply(point.add(outward.scale(SURFACE_CLEARANCE)));
    Vec3 worldPoint = contact.world();
    Vec3 nextPoint = attach.apply(point.add(outward)).world();
    Vec3 normal =
        worldPoint == null || nextPoint == null
            ? outward
            : nextPoint.subtract(worldPoint).normalize();
    return new Hit(block, contact, normal, List.copyOf(corners));
  }

  static void addCorners(
      AABB box,
      Vec3 from,
      Vec3 to,
      Function<Vec3, Attachment> attach,
      List<Attachment> candidates) {
    box = box.inflate(SURFACE_CLEARANCE);
    double[] minimum = {box.minX, box.minY, box.minZ};
    double[] maximum = {box.maxX, box.maxY, box.maxZ};
    for (int edge = 0; edge < 3; edge++) {
      int first = (edge + 1) % 3;
      int second = (edge + 2) % 3;
      for (double side : new double[] {minimum[first], maximum[first]}) {
        for (double other : new double[] {minimum[second], maximum[second]}) {
          double[] coordinates = new double[3];
          coordinates[first] = side;
          coordinates[second] = other;
          double low = minimum[edge];
          double high = maximum[edge];
          // Refine the free coordinate along this edge instead of routing to a voxel corner.
          for (int refinement = 0; refinement < 12; refinement++) {
            double left = (2 * low + high) / 3;
            double right = (low + 2 * high) / 3;
            coordinates[edge] = left;
            double leftLength = distanceVia(coordinates, from, to);
            coordinates[edge] = right;
            if (leftLength <= distanceVia(coordinates, from, to)) high = right;
            else low = left;
          }
          coordinates[edge] = (low + high) * 0.5;
          candidates.add(attach.apply(point(coordinates)));
        }
      }
    }
    for (double x : new double[] {box.minX, box.maxX}) {
      for (double y : new double[] {box.minY, box.maxY}) {
        for (double z : new double[] {box.minZ, box.maxZ}) {
          candidates.add(attach.apply(new Vec3(x, y, z)));
        }
      }
    }
  }

  default boolean canSlideOff(
      Level level, CollisionContext context, Vec3 start, List<Vec3> points) {
    return false;
  }

  default boolean sweepBlocked(
      Level level, Vec3 from, Vec3 bend, Vec3 to, CollisionContext context) {
    return sweepHitsBlocks(
        from,
        bend,
        to,
        pos -> {
          var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
          return chunk == null
              ? null
              : chunk.getBlockState(pos).getCollisionShape(level, pos, context);
        });
  }

  static AABB sweepBounds(Vec3 from, Vec3 bend, Vec3 to) {
    return new AABB(from, bend).minmax(new AABB(bend, to));
  }

  static boolean sweepHitsBlocks(
      Vec3 from, Vec3 bend, Vec3 to, Function<BlockPos, @Nullable VoxelShape> shapeAt) {
    AABB bounds = sweepBounds(from, bend, to);
    // Some block shapes, such as fences, extend beyond their owning voxel.
    for (BlockPos pos :
        BlockPos.betweenClosed(
            Mth.floor(bounds.minX) - 1,
            Mth.floor(bounds.minY) - 1,
            Mth.floor(bounds.minZ) - 1,
            Mth.floor(bounds.maxX) + 1,
            Mth.floor(bounds.maxY) + 1,
            Mth.floor(bounds.maxZ) + 1)) {
      var shape = shapeAt.apply(pos);
      if (shape == null) {
        if (triangleIntersects(new AABB(pos), from, bend, to)) return true;
      } else if (!shape.isEmpty()) {
        for (AABB component : shape.toAabbs()) {
          if (triangleIntersects(component.move(pos), from, bend, to)) return true;
        }
      }
    }
    return false;
  }

  static boolean triangleIntersects(AABB bounds, Vec3 from, Vec3 bend, Vec3 to) {
    // Clip the swept triangle to the solid interior. Touching an edge can release the bend.
    List<Vec3> polygon = List.of(from, bend, to);
    for (Axis axis : Axis.values()) {
      polygon = clipPlane(polygon, axis, bounds.min(axis) + 1.0E-6, 1);
      if (polygon.isEmpty()) return false;
      polygon = clipPlane(polygon, axis, bounds.max(axis) - 1.0E-6, -1);
      if (polygon.isEmpty()) return false;
    }
    return true;
  }

  private static List<Vec3> clipPlane(List<Vec3> polygon, Axis axis, double limit, int inward) {
    var clipped = new ArrayList<Vec3>(polygon.size() + 1);
    Vec3 previous = polygon.getLast();
    double previousDistance = inward * (previous.get(axis) - limit);
    for (Vec3 point : polygon) {
      double distance = inward * (point.get(axis) - limit);
      if ((previousDistance >= 0) != (distance >= 0)) {
        clipped.add(previous.lerp(point, previousDistance / (previousDistance - distance)));
      }
      if (distance >= 0) clipped.add(point);
      previous = point;
      previousDistance = distance;
    }
    return clipped;
  }

  private static double distanceVia(double[] coordinates, Vec3 from, Vec3 to) {
    Vec3 point = point(coordinates);
    return from.distanceTo(point) + point.distanceTo(to);
  }

  private static Vec3 point(double[] coordinates) {
    return new Vec3(coordinates[0], coordinates[1], coordinates[2]);
  }

  record MovingPoint(int index, UUID ship, Vec3 local, Vec3 motion, int entity, int part) {
    public MovingPoint(int index, UUID ship, Vec3 local, Vec3 motion) {
      this(index, ship, local, motion, 0, -1);
    }
  }

  record RenderPoint(Vec3 position, Quaternionf orientation) {}

  default @Nullable RenderPoint renderPoint(Level level, MovingPoint point) {
    return null;
  }

  interface Attachment {
    default @Nullable MovingPoint movingPoint(int index) {
      return null;
    }

    default @Nullable Quaternionf localRotation(Vec3 velocity) {
      return null;
    }

    @Nullable
    Vec3 world();

    boolean valid(Level level);
  }

  record Hit(BlockPos block, Attachment contact, Vec3 normal, List<Attachment> corners) {
    public static @Nullable Hit first(
        Vec3 start, Vec3 motion, @Nullable Hit block, @Nullable Hit body) {
      if (block == null) return body;
      if (body == null) return block;
      return body.along(start, motion) < block.along(start, motion) ? body : block;
    }

    double along(Vec3 start, Vec3 motion) {
      Vec3 outer = contact.world();
      if (outer == null) return Double.NEGATIVE_INFINITY;
      return outer.subtract(normal.scale(SURFACE_CLEARANCE)).subtract(start).dot(motion);
    }
  }
}
