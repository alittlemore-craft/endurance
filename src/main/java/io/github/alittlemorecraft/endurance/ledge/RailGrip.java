package io.github.alittlemorecraft.endurance.ledge;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The collision rim of a fence is wider and higher than its visible handholds. */
record RailGrip(
    LedgeFrame frame, Vec3 hand, Vec3 inward, BlockPos block, List<AABB> outline, boolean fence) {
  static @Nullable RailGrip at(Player player, LedgeFrame frame, Vec3 hand, Vec3 out) {
    if (Math.abs(hand.y - Math.rint(hand.y)) > 1.e-5) return null;
    var pos = BlockPos.containing(hand.subtract(out.scale(.01)).add(0, -.01, 0));
    var chunk = frame.chunk(player.level(), pos);
    if (chunk == null) return null;
    var state = chunk.getBlockState(pos);
    boolean fence = state.is(BlockTags.FENCES);
    if (!fence && !state.is(BlockTags.WALLS)) return null;
    var shape = state.getShape(player.level(), pos);
    if (shape.isEmpty()) return null;
    return new RailGrip(frame, hand, out.scale(-1), pos, shape.toAabbs(), fence);
  }

  Vec3 palm(double lateral, double height, double depth, float partial) {
    Vec3 tangent = new Vec3(inward.z, 0, -inward.x).normalize();
    Vec3 origin = Vec3.atLowerCornerOf(block);
    Vec3 target = hand.subtract(origin).add(tangent.scale(lateral)).add(inward.scale(depth));
    double best = Double.POSITIVE_INFINITY;
    Vec3 contact = target;
    for (var box : outline) {
      double x = Math.clamp(target.x, box.minX, box.maxX);
      double z = Math.clamp(target.z, box.minZ, box.maxZ);
      double y = box.maxY;
      if (fence) {
        // Fence outlines include air on either side of the two-pixel top rail.
        if (Math.abs(x - .5) > .125) {
          z = Math.clamp(z, .4375, .5625);
          y = Math.min(y, .9375);
        } else if (Math.abs(z - .5) > .125) {
          x = Math.clamp(x, .4375, .5625);
          y = Math.min(y, .9375);
        }
      }
      double distance = target.distanceToSqr(x, y, z);
      if (distance < best) {
        contact = new Vec3(x, y, z);
        best = distance;
      }
    }
    return frame.render(origin.add(contact).add(0, height, 0), partial);
  }
}
