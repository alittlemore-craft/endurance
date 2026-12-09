package io.github.alittlemorecraft.endurance.compat;

import com.simibubi.create.content.kinetics.chainConveyor.ServerChainConveyorHandler;
import dev.ryanhcode.sable.Sable;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

public final class ShipTravel {
  private ShipTravel() {}

  static boolean hasSimulated() {
    var mods = ModList.get();
    return mods.isLoaded("sable") && mods.isLoaded("create") && mods.isLoaded("simulated");
  }

  public static boolean onZipline(ServerPlayer player) {
    return hasSimulated() && SimulatedTravel.onZipline(player);
  }

  public static boolean onHandle(ServerPlayer player) {
    return hasSimulated() && SimulatedTravel.onHandle(player);
  }

  public static boolean onConveyor(ServerPlayer player) {
    return ModList.get().isLoaded("create") && Conveyor.isRiding(player);
  }

  public static void releaseHandle(ServerPlayer player) {
    if (hasSimulated()) SimulatedTravel.releaseHandle(player);
  }

  public static void releaseZipline(ServerPlayer player) {
    if (hasSimulated()) SimulatedTravel.releaseZipline(player);
  }

  public static void clear(ServerPlayer player) {
    if (hasSimulated()) SimulatedTravel.clear(player);
  }

  public static ClimbFrame climbFrame(ServerPlayer player) {
    return ModList.get().isLoaded("sable")
        ? SableClimb.frame(player)
        : new ClimbFrame(null, player.getY());
  }

  public record ClimbFrame(@Nullable Object body, double height) {}

  private static final class Conveyor {
    private static boolean isRiding(ServerPlayer player) {
      return ServerChainConveyorHandler.hangingPlayers.containsKey(player.getUUID());
    }
  }

  private static final class SableClimb {
    private static ClimbFrame frame(ServerPlayer player) {
      var body = Sable.HELPER.getTrackingSubLevel(player);
      if (body == null) return new ClimbFrame(null, player.getY());
      var world = Sable.HELPER.projectOutOfSubLevel(player.level(), player.position());
      return new ClimbFrame(body, body.logicalPose().transformPositionInverse(world).y);
    }
  }
}
