package io.github.alittlemorecraft.endurance.ledge;

import io.github.alittlemorecraft.endurance.hook.Hooks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

record LedgeSpace(
    ServerPlayer player,
    LedgeFrame frame,
    List<AABB> shapes,
    List<AABB> supports,
    double radius,
    double height) {
  static final double GAP = .025;

  record Catch(LedgeSpace space, LedgePath edge, boolean vault) {}

  record Timing(int rise, int cross, int descent, int normalDuration, int windup) {
    static Timing forRoute(boolean vault, int tiers, double drop) {
      int rise = vault ? 5 : 8 + (tiers == 0 ? 0 : tiers == 1 ? 5 : 9);
      int cross = tiers == 0 ? 5 : 6;
      int descent = drop < .05 ? 0 : Math.max(5, (int) Math.ceil(drop / .31));
      return new Timing(rise, cross, descent, rise + cross + descent, 0);
    }

    Timing solo(int tiers, boolean barrier) {
      // Only the initial pull slows down when a single fence stands on the caught block.
      if (tiers == 1) return new Timing(rise + 4, cross, descent, normalDuration, 0);
      return new Timing(rise * 3 / 2, 8, descent * 3 / 2, normalDuration, barrier ? 0 : 8);
    }

    int duration() {
      return rise + cross + descent + windup;
    }

    // Stretch the first ten frames over eighteen ticks. At the join the slope is exactly one.
    double phase(int tick) {
      double midpoint = windup + (duration() - windup) * .5;
      if (windup == 0 || tick >= midpoint) return tick - windup;
      double remaining = 1 - tick / midpoint;
      return tick - windup + windup * remaining * remaining;
    }

    float progress(int tick) {
      return (float) (phase(tick) / (duration() - windup));
    }

    double cost(int preparation) {
      return 7. * normalDuration / (duration() + preparation);
    }

    float animationTick(int tick, boolean vault) {
      int top = vault ? 5 : 8;
      double phase = phase(tick);
      if (phase <= rise) return (float) phase * top / rise;
      return top + Math.min(5, (float) (phase - rise) * 5F / cross);
    }
  }

  record Route(
      Vec3 high, Vec3 across, Vec3 landing, @Nullable Vec3 railHand, int tiers, Timing timing) {
    Route solo(boolean barrier) {
      return new Route(high, across, landing, railHand, tiers, timing.solo(tiers, barrier));
    }

    Vec3 position(Vec3 start, int tick) {
      double phase = timing.phase(tick);
      int rise = timing.rise();
      if (phase <= rise) return start.lerp(high, phase / rise);
      int cross = timing.cross();
      if (phase <= rise + cross) return high.lerp(across, (phase - rise) / cross);
      return across.lerp(landing, (phase - rise - cross) / timing.descent());
    }

    int duration() {
      return timing.duration();
    }

    Vec3 hand(Vec3 initial, int tick) {
      if (railHand == null) return initial;
      return initial.lerp(railHand, Math.clamp((tick / (double) timing.rise() - .1) * 3, 0, 1));
    }
  }

  static LedgeSpace scan(ServerPlayer player, LedgeFrame frame, Vec3 center) {
    var level = player.level();
    var dimensions = player.getDimensions(Pose.STANDING);
    double height = dimensions.height();
    var localX = frame.local(frame.world(center).add(1, 0, 0)).subtract(center);
    double radius = dimensions.width() * .5 * (Math.abs(localX.x) + Math.abs(localX.z)) + GAP;
    List<AABB> shapes = new ArrayList<>();
    List<AABB> supports = new ArrayList<>();
    var ctx = CollisionContext.of(player);
    var bounds = new AABB(center, center).inflate(2.3, height + 1.6, 2.3);
    for (BlockPos pos :
        BlockPos.betweenClosed(
            BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
            BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))) {
      var chunk = frame.chunk(level, pos);
      if (chunk == null) continue;
      var state = chunk.getBlockState(pos);
      if (state.isAir()) continue;
      var boxes = state.getCollisionShape(level, pos, ctx);
      if (boxes.isEmpty()) continue;
      // Rungs still obstruct the body, even when approached from the side.
      boolean ladder = state.isLadder(level, pos, player);
      for (var box : boxes.toAabbs()) {
        var shape = box.move(pos.getX(), pos.getY(), pos.getZ());
        shapes.add(shape);
        if (!ladder) supports.add(shape);
      }
    }
    return new LedgeSpace(player, frame, shapes, supports, radius, height);
  }

  static @Nullable Catch find(ServerPlayer player, Vec3 velocity, @Nullable Vec3 hook) {
    var geometry = Hooks.geometry();
    Vec3 world = geometry.toWorld(player, player.position());
    Vec3 forward =
        hook == null ? geometry.toWorldMotion(player, player.getLookAngle()) : hook.subtract(world);
    double score = Double.POSITIVE_INFINITY;
    Catch best = null;
    double reach = player.getDimensions(Pose.STANDING).height() * .96;
    Vec3 hands = world.add(0, reach, 0);
    for (var frame : geometry.ledgeFrames(player.level(), new AABB(hands, hands).inflate(1.4))) {
      Vec3 start = frame.local(world);
      Vec3 look = frame.local(world.add(forward)).subtract(start);
      look = new Vec3(look.x, 0, look.z).normalize();
      var space = scan(player, frame, frame.local(hands));
      for (var shape : space.supports) {
        double dy = shape.maxY - start.y - reach;
        if (dy > .4 || shape.maxY <= start.y) continue;
        for (Direction out : Direction.Plane.HORIZONTAL) {
          Vec3 normal = LedgePath.vector(out);
          if (look.dot(normal) > -.25) continue;
          double gap = start.dot(normal) - LedgePath.face(shape, out) - space.radius;
          if (gap < -.18 || gap > .45) continue;
          var edge = new LedgePath(shape, out, start.add(0, dy, 0).subtract(normal.scale(gap)));
          boolean vault = hook == null && edge.lowRail(space.shapes, space.radius - GAP);
          Vec3 hand = edge.hand();
          double half = space.radius - GAP;
          double lateralSquared = edge.narrow() ? Math.max(.065, half * half) : .065;
          if (hand.distanceToSqr(edge.feet().add(0, reach, 0))
              > space.radius * space.radius + lateralSquared) continue;
          // A fence on level ground has no room below the rim for a full hanging pose.
          if (vault) edge = new LedgePath(shape, out, edge.feet().add(0, -dy, 0));
          edge = edge.fit(space.shapes, space.radius, space.height, vault);
          double distance = dy * dy + gap * gap;
          if (distance >= score || hook != null && hand.distanceToSqr(frame.local(hook)) > 1.5)
            continue;
          Vec3 motion = frame.motion(hand);
          if (!LedgePath.safeApproach(velocity, motion)
              || !LedgePath.canCatch(
                  space.shapes,
                  start,
                  half,
                  shape.maxY,
                  reach,
                  hook == null && velocity.y > motion.y,
                  vault,
                  hook != null)) continue;
          if (!space.exposed(edge) || !space.clear(start, edge.feet())) continue;
          if ((hook != null || vault) && space.route(edge, vault) == null) continue;
          best = new Catch(space, edge, vault);
          score = distance;
        }
      }
    }
    return best;
  }

  // A fence stops entities half a block above the visible crossbar.
  static Vec3 visibleHand(ServerPlayer player, LedgeFrame frame, LedgePath edge) {
    Vec3 hand = edge.hand();
    return fence(player, frame, edge, hand) ? hand.add(0, -.5, 0) : hand;
  }

  boolean singleRail(LedgePath edge) {
    return fence(player, frame, edge, edge.hand())
        && !fence(player, frame, edge, edge.hand().add(0, -1, 0));
  }

  private static boolean fence(ServerPlayer player, LedgeFrame frame, LedgePath edge, Vec3 hand) {
    if (!edge.narrow()) return false;
    BlockPos pos =
        BlockPos.containing(hand.subtract(LedgePath.vector(edge.out()).scale(.01)).add(0, -.51, 0));
    if (Math.abs(hand.y - pos.getY() - 1.5) > 1.e-5) return false;
    var chunk = frame.chunk(player.level(), pos);
    if (chunk == null) return false;
    var state = chunk.getBlockState(pos);
    return state.is(BlockTags.FENCES)
        || state.is(BlockTags.WALLS)
        || state.is(BlockTags.FENCE_GATES);
  }

  boolean exposed(LedgePath edge) {
    if (!supports.contains(edge.block())) return false;
    Vec3 above = edge.hand().subtract(LedgePath.vector(edge.out()).scale(.01)).add(0, .02, 0);
    for (var shape : shapes) if (shape.contains(above)) return false;
    return true;
  }

  boolean clear(Vec3 start, Vec3 end) {
    double half = radius - GAP;
    AABB swept =
        new AABB(start, end).inflate(half, 0, half).expandTowards(0, height, 0).deflate(1.e-5);
    for (var box : shapes) if (swept.intersects(box)) return false;
    var geometry = Hooks.geometry();
    Vec3 from = geometry.toPlayerCoordinates(player, frame.world(start));
    Vec3 to = geometry.toPlayerCoordinates(player, frame.world(end));
    var box =
        player
            .getDimensions(Pose.STANDING)
            .makeBoundingBox(from)
            .expandTowards(to.subtract(from))
            .deflate(1.e-5);
    var chunks = player.level().getChunkSource();
    for (int x = (int) Math.floor(box.minX) >> 4; x <= (int) Math.floor(box.maxX) >> 4; x++) {
      for (int z = (int) Math.floor(box.minZ) >> 4; z <= (int) Math.floor(box.maxZ) >> 4; z++) {
        if (chunks.getChunkNow(x, z) == null) return false;
      }
    }
    return player.level().getWorldBorder().isWithinBounds(box)
        && player.level().noCollision(player, box);
  }

  // Step beside the rescuer when their feet occupy the destination. Two
  // overlapping players can otherwise push each other straight back off the bow.
  Route besideHelper(LedgePath edge, Route direct, ServerPlayer helper) {
    Vec3 target = direct.landing();
    Vec3 partner = frame.local(Hooks.geometry().toWorld(helper, helper.position()));
    double space = radius + helper.getBbWidth() * .71 + .08;
    if (target.subtract(partner).horizontalDistance() >= space) return direct;
    Vec3 tangent = LedgePath.vector(edge.out().getClockWise());
    if (partner.subtract(target).dot(tangent) > 0) tangent = tangent.scale(-1);
    for (int side : new int[] {1, -1}) {
      Vec3 end = target.add(tangent.scale(space * side));
      if (end.subtract(partner).horizontalDistance() < space - 1.e-5) continue;
      var shifted = toLanding(direct, end);
      if (shifted != null) return shifted;
    }
    return direct;
  }

  @Nullable
  Route toLanding(Route route, Vec3 end) {
    Vec3 high = route.high();
    Vec3 across = new Vec3(end.x, high.y, end.z);
    if (!clear(high, across) || !clear(across, end)) return null;
    for (var box : shapes)
      if (Math.abs(box.maxY - end.y) < 1.e-5
          && end.x >= box.minX
          && end.x <= box.maxX
          && end.z >= box.minZ
          && end.z <= box.maxZ)
        return new Route(high, across, end, route.railHand(), route.tiers(), route.timing());
    return null;
  }

  @Nullable
  Route route(LedgePath edge, boolean vault) {
    var barrier = edge.narrow() ? null : barrierAbove(edge);
    var rim = barrier == null ? edge : barrier;
    Vec3 landing =
        rim.narrow()
            ? rim.landing(shapes, radius, fence(player, frame, rim, rim.hand()))
            : rim.foothold(shapes, radius - GAP, height, GAP);
    if (landing == null) return null;
    double y = rim.block().maxY + GAP;
    Vec3 high = new Vec3(edge.feet().x, y, edge.feet().z);
    Vec3 across = new Vec3(landing.x, y, landing.z);
    if (!clear(edge.feet(), high) || !clear(high, across) || !clear(across, landing)) return null;
    int tiers = barrier == null ? 0 : (int) (barrier.block().maxY - edge.block().maxY);
    Vec3 hand = barrier == null ? null : visibleHand(player, frame, barrier);
    return new Route(
        high, across, landing, hand, tiers, Timing.forRoute(vault, tiers, y - landing.y));
  }

  // A handhold on the supporting block leaves no standing room in front of the fence.
  private @Nullable LedgePath barrierAbove(LedgePath edge) {
    LedgePath rim = null;
    for (int tier = 0; tier < 2; tier++) {
      double base = edge.block().maxY + tier;
      LedgePath next = null;
      for (var shape : supports) {
        if (Math.abs(shape.minY - base) > 1.e-5 || Math.abs(shape.maxY - base - 1.5) > 1.e-5)
          continue;
        if (shape.minX >= edge.block().maxX
            || shape.maxX <= edge.block().minX
            || shape.minZ >= edge.block().maxZ
            || shape.maxZ <= edge.block().minZ) continue;
        var candidate = new LedgePath(shape, edge.out(), edge.feet());
        Vec3 hand = candidate.hand();
        Vec3 along = LedgePath.vector(edge.out().getClockWise());
        if (Math.abs(hand.subtract(edge.feet()).dot(along)) >= radius - GAP
            || !fence(player, frame, candidate, hand)) continue;
        if (next == null
            || LedgePath.face(shape, edge.out()) > LedgePath.face(next.block(), edge.out()))
          next = candidate;
      }
      if (next == null) break;
      rim = next;
    }
    return rim;
  }
}
