package io.github.alittlemorecraft.endurance.compat;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.alittlemorecraft.endurance.hook.HookGeometry;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

public final class SableHookGeometry implements HookGeometry {
  @Override
  public Vec3 toWorld(Player player, Vec3 point) {
    var ship = Sable.HELPER.getContaining(player);
    return ship == null ? point : ship.logicalPose().transformPosition(point);
  }

  @Override
  public Vec3 toRenderWorld(Player player, Vec3 point) {
    var ship = Sable.HELPER.getContaining(player);
    return ship == null ? point : tracePose(ship).transformPosition(point);
  }

  @Override
  public Vec3 toPlayerCoordinates(Player player, Vec3 point) {
    var ship = Sable.HELPER.getContaining(player);
    return ship == null ? point : ship.logicalPose().transformPositionInverse(point);
  }

  @Override
  public @Nullable Hit trace(Level level, Vec3 start, Vec3 end, CollisionContext context) {
    if (start.distanceToSqr(end) < 1.0E-10) return null;
    Hit best = rawHit(level, null, start, end, context);
    double distance = hitDistance(start, best);
    var bounds = new BoundingBox3d(new AABB(start, end).inflate(0.001));
    for (var ship : Sable.HELPER.getAllIntersecting(level, bounds)) {
      if (ship.isRemoved()) continue;
      Hit hit = rawHit(level, ship, start, end, context);
      double candidate = hitDistance(start, hit);
      if (candidate < distance) {
        distance = candidate;
        best = hit;
      }
    }
    return best;
  }

  @Override
  public boolean sweepBlocked(
      Level level, Vec3 from, Vec3 bend, Vec3 to, CollisionContext context) {
    if (HookGeometry.sweepHitsBlocks(
        from,
        bend,
        to,
        pos -> {
          if (Sable.HELPER.isInPlotGrid(level, pos.getX() >> 4, pos.getZ() >> 4)) {
            return Shapes.empty();
          }
          var chunk = chunkAt(level, null, pos);
          return chunk == null
              ? null
              : chunk.getBlockState(pos).getCollisionShape(level, pos, context);
        })) return true;

    var bounds = new BoundingBox3d(HookGeometry.sweepBounds(from, bend, to).inflate(0.001));
    for (var ship : Sable.HELPER.getAllIntersecting(level, bounds)) {
      if (ship.isRemoved()) continue;
      var pose = tracePose(ship);
      if (HookGeometry.sweepHitsBlocks(
          pose.transformPositionInverse(from),
          pose.transformPositionInverse(bend),
          pose.transformPositionInverse(to),
          pos -> {
            var chunk = chunkAt(level, ship, pos);
            return chunk == null
                ? Shapes.empty()
                : chunk.getBlockState(pos).getCollisionShape(level, pos, context);
          })) return true;
    }
    return false;
  }

  private static double hitDistance(Vec3 start, @Nullable Hit hit) {
    Vec3 point = hit == null ? null : hit.contact().world();
    return point == null ? Double.POSITIVE_INFINITY : start.distanceToSqr(point);
  }

  private static @Nullable Hit rawHit(
      Level level, @Nullable SubLevel ship, Vec3 start, Vec3 end, CollisionContext context) {
    Pose3dc pose = ship == null ? null : tracePose(ship);
    Vec3 from = pose == null ? start : pose.transformPositionInverse(start);
    Vec3 to = pose == null ? end : pose.transformPositionInverse(end);
    BlockHitResult hit =
        BlockGetter.traverseBlocks(
            from,
            to,
            context,
            (collision, pos) -> {
              LevelChunk chunk = chunkAt(level, ship, pos);
              if (chunk == null) return null;
              var state = chunk.getBlockState(pos);
              return state.getCollisionShape(level, pos, collision).clip(from, to, pos);
            },
            ignored -> null);
    if (hit == null) return null;
    BlockPos pos = hit.getBlockPos();
    LevelChunk chunk = chunkAt(level, ship, pos);
    if (chunk == null) return null;
    BlockState original = chunk.getBlockState(pos);
    Function<Vec3, Attachment> attach = point -> new Contact(level, ship, pos, original, point);
    return HookGeometry.blockHit(level, hit, from, to, context, attach);
  }

  @Override
  public @Nullable RenderPoint renderPoint(Level level, MovingPoint point) {
    var container = SubLevelContainer.getContainer(level);
    if (container == null) return null;
    var ship = container.getSubLevel(point.ship());
    if (ship == null || ship.isRemoved()) return null;
    var pose = tracePose(ship);
    return new RenderPoint(
        pose.transformPosition(point.local()), new Quaternionf(pose.orientation()));
  }

  private static Pose3dc tracePose(SubLevel ship) {
    return ship instanceof ClientSubLevel client ? client.renderPose() : ship.logicalPose();
  }

  private static @Nullable LevelChunk chunkAt(Level level, @Nullable SubLevel ship, BlockPos pos) {
    if (ship != null) {
      var plot = ship.getPlot();
      return plot.getChunk(plot.toLocal(new ChunkPos(pos)));
    }
    var chunk = new ChunkPos(pos);
    if (Sable.HELPER.isInPlotGrid(level, chunk.x, chunk.z)) return null;
    return level.getChunkSource().getChunkNow(chunk.x, chunk.z);
  }

  private record Contact(
      Level level, @Nullable SubLevel ship, BlockPos block, BlockState state, Vec3 local)
      implements Attachment {
    @Override
    public @Nullable MovingPoint movingPoint(int index) {
      if (ship == null) return null;
      Vec3 motion = world().subtract(ship.lastPose().transformPosition(local));
      return new MovingPoint(index, ship.getUniqueId(), local, motion);
    }

    @Override
    public @Nullable Quaternionf localRotation(Vec3 velocity) {
      if (ship == null) return null;
      var rotation = new Quaternionf(ship.logicalPose().orientation()).conjugate();
      if (velocity.lengthSqr() < 1.0E-10) return rotation;
      return rotation.mul(
          new Quaternionf()
              .rotationTo(0, 1, 0, (float) velocity.x, (float) velocity.y, (float) velocity.z));
    }

    @Override
    public Vec3 world() {
      return ship == null ? local : tracePose(ship).transformPosition(local);
    }

    @Override
    public boolean valid(Level current) {
      if (current != level || ship != null && (ship.isRemoved() || ship.getLevel() != current)) {
        return false;
      }
      LevelChunk chunk = chunkAt(level, ship, block);
      return chunk != null && chunk.getBlockState(block) == state;
    }
  }
}
