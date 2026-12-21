package io.github.alittlemorecraft.endurance.ledge;

import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Follows the outside of the collision shapes expanded by the climber's half width. */
record LedgePath(AABB block, Direction out, Vec3 feet) {
  private static final double EPS = 1.e-6;
  // Paths and farmland sit one sixteenth below the block carrying the fence.
  private static final double LOW_RAIL = 1.5 + 1.0 / 16 + EPS;
  private static final double STEP = .095;
  private static final double MAX_IMPACT = .68;

  static boolean safeApproach(Vec3 velocity, Vec3 contactMotion) {
    return velocity.distanceToSqr(contactMotion) <= MAX_IMPACT * MAX_IMPACT;
  }

  // By the time a held takeoff is deliberate, a two-block rim can be level with the waist.
  static boolean reachable(double rise, double reach, boolean rising, boolean vault) {
    return rise > 0
        && rise <= reach + .4
        && (vault || rise >= reach - .5 || rising && rise >= reach * .5);
  }

  static boolean canCatch(
      List<AABB> shapes,
      Vec3 start,
      double half,
      double top,
      double reach,
      boolean rising,
      boolean vault,
      boolean fromHook) {
    if (!reachable(top - start.y, reach, rising, vault)) return false;
    if (fromHook || vault) return true;
    // Measure the step from the ground under the approach, even halfway through a jump.
    for (var floor : shapes) {
      if (floor.maxY <= start.y + EPS
          && top - floor.maxY <= 1 + EPS
          && start.x + half > floor.minX + EPS
          && start.x - half < floor.maxX - EPS
          && start.z + half > floor.minZ + EPS
          && start.z - half < floor.maxZ - EPS) return false;
    }
    return true;
  }

  static Vec3 vector(Direction direction) {
    return Vec3.atLowerCornerOf(direction.getNormal());
  }

  // A straight wall can sit on wider posts. Clear both faces of the entire stack.
  private double railFace(List<AABB> shapes, Direction side, double radius) {
    double extent = face(block, side);
    Direction along = side.getClockWise();
    double center = feet.dot(vector(along));
    double opposite = face(block, side.getOpposite());
    for (var box : shapes) {
      if (box.maxY <= block.minY
          || box.maxY > block.maxY + EPS
          || face(box, along) <= center - radius
          || -face(box, along.getOpposite()) >= center + radius) continue;
      double front = face(box, side);
      if (front > extent
          && front + opposite <= .5 + EPS
          && face(box, side.getOpposite()) + face(block, side) >= -EPS) extent = front;
    }
    return extent;
  }

  LedgePath fit(List<AABB> shapes, double radius, double height, boolean vault) {
    double front = narrow() ? railFace(shapes, out, radius) : face(block, out);
    double offset = front + radius - feet.dot(vector(out));
    Vec3 aligned = feet.add(vector(out).scale(offset));
    double bottom = vault ? feet.y : block.maxY - height * .96;
    if (!narrow()) {
      // A low tread can put the usual hanging pose below the approach floor.
      double half = radius - LedgeSpace.GAP;
      for (var floor : shapes) {
        if (floor.maxY <= bottom
            || floor.maxY > block.maxY - height * .5
            || floor.maxX <= aligned.x - half + EPS
            || floor.minX >= aligned.x + half - EPS
            || floor.maxZ <= aligned.z - half + EPS
            || floor.minZ >= aligned.z + half - EPS) continue;
        bottom = floor.maxY;
      }
    }
    return new LedgePath(block, out, new Vec3(aligned.x, bottom, aligned.z));
  }

  Vec3 hand() {
    return new Vec3(
        Math.clamp(feet.x, block.minX, block.maxX),
        block.maxY,
        Math.clamp(feet.z, block.minZ, block.maxZ));
  }

  static double face(AABB box, Direction d) {
    return switch (d) {
      case NORTH -> -box.minZ;
      case SOUTH -> box.maxZ;
      case WEST -> -box.minX;
      case EAST -> box.maxX;
      default -> throw new IllegalArgumentException("Horizontal edge expected");
    };
  }

  private static boolean connected(AABB a, AABB b) {
    return Math.abs(a.maxY - b.maxY) < EPS
        && Math.min(a.maxX, b.maxX) + EPS >= Math.max(a.minX, b.minX)
        && Math.min(a.maxZ, b.maxZ) + EPS >= Math.max(a.minZ, b.minZ);
  }

  @Nullable
  LedgePath step(List<AABB> shapes, int side, double radius) {
    Direction along = side > 0 ? out.getClockWise() : out.getCounterClockWise();
    Vec3 tangent = vector(along);
    double position = feet.dot(tangent);
    double plane = face(block, out);
    double end = face(block, along) + radius;
    double advance = STEP;
    AABB next = block;
    AABB inside = null;
    for (var shape : shapes) {
      if (!connected(block, shape)) continue;
      double front = face(shape, out);
      double gap = -face(shape, along.getOpposite()) - radius - position;
      if (front > plane + EPS && gap >= -EPS && gap <= advance) {
        advance = Math.max(0, gap);
        inside = shape;
      }
      if (Math.abs(front - plane) < EPS && face(shape, along) + radius > end && gap <= STEP) {
        end = face(shape, along) + radius;
        next = shape;
      }
    }
    if (inside != null)
      return new LedgePath(inside, along.getOpposite(), feet.add(tangent.scale(advance)));
    if (position + advance > end) {
      if (end < position - EPS) return null;
      return new LedgePath(next, along, feet.add(tangent.scale(end - position)));
    }
    // Keep the nearest supporting segment until the hand actually crosses the seam.
    if (position + advance <= face(block, along)) next = block;
    return new LedgePath(next, out, feet.add(tangent.scale(advance)));
  }

  boolean narrow() {
    double depth = face(block, out) + face(block, out.getOpposite());
    // A half-block tread can support the climber. Tall wall posts can be just as wide.
    return depth < .5 || depth == .5 && block.getYsize() > 1;
  }

  boolean lowRail(List<AABB> shapes, double halfWidth) {
    if (!narrow()) return false;
    for (var shape : shapes) {
      double rise = block.maxY - shape.maxY;
      if (rise > 1
          && rise <= LOW_RAIL
          && feet.x + halfWidth > shape.minX + EPS
          && feet.x - halfWidth < shape.maxX - EPS
          && feet.z + halfWidth > shape.minZ + EPS
          && feet.z - halfWidth < shape.maxZ - EPS) return true;
    }
    return false;
  }

  /** A thin railing needs a standing place on the far side, not on top of the rail. */
  @Nullable
  Vec3 landing(List<AABB> shapes, double radius, boolean fence) {
    double distance =
        feet.dot(vector(out)) + railFace(shapes, out.getOpposite(), radius) + radius + .06;
    if (fence) {
      // Leave the entire footprint past the supporting block, even for a short, narrow player.
      double boundary = Math.ceil(face(block, out.getOpposite()) - EPS);
      distance = Math.max(distance, feet.dot(vector(out)) + boundary + radius);
    }
    Vec3 top = feet.subtract(vector(out).scale(distance));
    double best = Double.NEGATIVE_INFINITY;
    for (AABB box : shapes) {
      if (box.maxY > block.maxY + EPS || box.maxY < block.maxY - (LOW_RAIL + 1)) continue;
      if (top.x < box.minX - EPS
          || top.x > box.maxX + EPS
          || top.z < box.minZ - EPS
          || top.z > box.maxZ + EPS) continue;
      if ((box.getXsize() <= .5 || box.getZsize() <= .5) && box.maxY >= block.maxY - EPS) continue;
      best = Math.max(best, box.maxY);
    }
    if (!Double.isFinite(best)) return null;
    return new Vec3(top.x, best, top.z);
  }

  /** Clip the standing center to the free part of the gripped lip before sweeping the body. */
  @Nullable
  Vec3 foothold(List<AABB> shapes, double half, double height, double gap) {
    Direction side = out.getClockWise();
    Vec3 along = vector(side);
    Vec3 inward = vector(out.getOpposite());
    Vec3 lip = hand();
    double start = feet.dot(along);
    double end = lip.dot(along);
    double min = Math.min(start, end) - half;
    double max = Math.max(start, end) + half;
    double depth = face(block, out) + face(block, out.getOpposite());
    for (var shape : shapes) {
      if (shape.maxY <= lip.y + EPS
          || shape.minY >= lip.y + gap + height - EPS
          || face(shape, side) <= min + EPS
          || -face(shape, side.getOpposite()) >= max - EPS
          || face(shape, out.getOpposite()) <= feet.dot(inward) - half + EPS) continue;
      depth = Math.min(depth, -face(shape, out) - lip.dot(inward) - half);
    }
    if (depth <= EPS) return null;
    double distance = Math.min(half + gap + .04, depth - Math.min(gap, depth / 2));
    return lip.add(inward.scale(distance));
  }
}
