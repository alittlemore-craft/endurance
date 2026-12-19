package io.github.alittlemorecraft.endurance.ledge;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** A handhold and its route stay in the coordinates of the blocks that support them. */
public interface LedgeFrame {
  LedgeFrame TERRAIN = new LedgeFrame() {};

  default @Nullable UUID ship() {
    return null;
  }

  default boolean valid(Level level) {
    return true;
  }

  default Vec3 local(Vec3 point) {
    return point;
  }

  default Vec3 world(Vec3 point) {
    return point;
  }

  default Vec3 render(Vec3 point, float partialTick) {
    return world(point);
  }

  default Vec3 motion(Vec3 point) {
    return Vec3.ZERO;
  }

  default @Nullable LevelChunk chunk(Level level, BlockPos pos) {
    return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
  }
}
