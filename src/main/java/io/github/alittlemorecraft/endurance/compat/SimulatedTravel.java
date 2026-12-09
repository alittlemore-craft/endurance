package io.github.alittlemorecraft.endurance.compat;

import com.simibubi.create.AllTags;
import com.simibubi.create.content.kinetics.chainConveyor.ServerChainConveyorHandler;
import dev.ryanhcode.sable.Sable;
import dev.simulated_team.simulated.content.blocks.handle.HandleBlockEntity;
import dev.simulated_team.simulated.content.blocks.handle.ServerHandleHoldingHandler;
import dev.simulated_team.simulated.content.blocks.rope.strand.server.ServerLevelRopeManager;
import io.github.alittlemorecraft.endurance.movement.StaminaReserve;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

public final class SimulatedTravel {
  private static final int ROPE_HEARTBEAT_TIMEOUT = 20;
  private static final Map<ServerPlayer, Travel> TRAVEL = new WeakHashMap<>();

  private SimulatedTravel() {}

  public static boolean handleStarted(HandleBlockEntity handle, UUID playerId) {
    if (!(handle.getLevel() instanceof ServerLevel level)
        || !(level.getPlayerByUUID(playerId) instanceof ServerPlayer player)) return true;

    Travel travel = travel(player);
    if (travel.handleReleased && exhaustedInAir(player)) {
      ServerHandleHoldingHandler.stopHolding(player);
      SimulatedNetwork.dropHandle(player, handle.getBlockPos());
      return false;
    }

    if (travel.handle != null && travel.handle != handle) {
      travel.handle.stopGrabbingServer(playerId);
    }
    travel.handle = handle;
    travel.handleReleased = false;
    return true;
  }

  public static void handleStopped(HandleBlockEntity handle, UUID playerId) {
    if (!(handle.getLevel() instanceof ServerLevel level)
        || !(level.getPlayerByUUID(playerId) instanceof ServerPlayer player)) return;

    Travel travel = TRAVEL.get(player);
    if (travel != null && travel.handle == handle) travel.handle = null;
  }

  public static boolean onHandle(ServerPlayer player) {
    Travel travel = TRAVEL.get(player);
    if (travel == null || travel.handle == null) return false;

    HandleBlockEntity handle = travel.handle;
    if (handle.isRemoved() || handle.getLevel() != player.level()) {
      travel.handle = null;
      return false;
    }
    if (!ServerHandleHoldingHandler.holdingPlayers.containsKey(player.getUUID())) return false;
    var center = Sable.HELPER.projectOutOfSubLevel(player.level(), handle.getGrabCenter());
    Vec3 eye = Sable.HELPER.projectOutOfSubLevel(player.level(), player.getEyePosition());
    return center.distanceSquared(eye.x, eye.y, eye.z) <= 36;
  }

  public static void releaseHandle(ServerPlayer player) {
    Travel travel = travel(player);
    HandleBlockEntity handle = travel.handle;
    if (handle == null) return;

    travel.handle = null;
    travel.handleReleased = true;
    handle.stopGrabbingServer(player.getUUID());
    ServerHandleHoldingHandler.stopHolding(player);
    SimulatedNetwork.dropHandle(player, handle.getBlockPos());
  }

  public static boolean reportZipline(ServerPlayer player, UUID ropeId, boolean stop) {
    Travel travel = travel(player);
    if (stop) {
      if (!ropeId.equals(travel.rope)) return false;
      travel.rope = null;
      return true;
    }

    if (travel.ropeReleased && exhaustedInAir(player) || !validZipline(player, ropeId)) {
      if (ropeId.equals(travel.rope)) releaseZipline(player);
      else SimulatedNetwork.dropRope(player, ropeId);
      return false;
    }

    travel.rope = ropeId;
    travel.ropeLevel = player.serverLevel();
    travel.ropeHeartbeat = player.tickCount;
    travel.ropeReleased = false;
    return true;
  }

  public static boolean onZipline(ServerPlayer player) {
    Travel travel = TRAVEL.get(player);
    if (travel == null || travel.rope == null) return false;
    if (travel.ropeLevel == player.serverLevel()
        && player.tickCount - travel.ropeHeartbeat <= ROPE_HEARTBEAT_TIMEOUT
        && AllTags.AllItemTags.CHAIN_RIDEABLE.matches(player.getMainHandItem())
        && ServerLevelRopeManager.getOrCreate(player.serverLevel()).getStrand(travel.rope)
            != null) {
      return true;
    }
    releaseZipline(player);
    return false;
  }

  public static void releaseZipline(ServerPlayer player) {
    Travel travel = travel(player);
    UUID rope = travel.rope;
    if (rope == null) return;

    travel.rope = null;
    travel.ropeLevel = null;
    travel.ropeReleased = true;
    ServerChainConveyorHandler.handleStopRidingPacket(player);
    SimulatedNetwork.dropRope(player, rope);
  }

  private static boolean exhaustedInAir(ServerPlayer player) {
    return !player.isCreative() && !player.onGround() && StaminaReserve.get(player).isDepleted();
  }

  private static boolean validZipline(ServerPlayer player, UUID ropeId) {
    if (!player.isAlive()
        || player.isSpectator()
        || player.isPassenger()
        || !AllTags.AllItemTags.CHAIN_RIDEABLE.matches(player.getMainHandItem())) return false;
    var rope = ServerLevelRopeManager.getOrCreate(player.serverLevel()).getStrand(ropeId);
    if (rope == null) return false;
    Vec3 eye = Sable.HELPER.projectOutOfSubLevel(player.level(), player.getEyePosition());
    double reach = player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE) + 1.5;
    return closeToRope(rope.getPoints(), eye, reach * reach);
  }

  private static boolean closeToRope(List<Vector3d> points, Vec3 position, double reachSquared) {
    for (int index = 1; index < points.size(); index++) {
      Vector3d start = points.get(index - 1);
      Vector3d end = points.get(index);
      double x = end.x - start.x;
      double y = end.y - start.y;
      double z = end.z - start.z;
      double lengthSquared = x * x + y * y + z * z;
      double offset =
          x * (position.x - start.x) + y * (position.y - start.y) + z * (position.z - start.z);
      double fraction = lengthSquared == 0 ? 0 : Mth.clamp(offset / lengthSquared, 0, 1);
      if (position.distanceToSqr(
              start.x + x * fraction, start.y + y * fraction, start.z + z * fraction)
          <= reachSquared) return true;
    }
    return false;
  }

  static void clear(ServerPlayer player) {
    Travel travel = TRAVEL.remove(player);
    if (travel == null) return;
    if (travel.handle != null) {
      travel.handle.stopGrabbingServer(player.getUUID());
      ServerHandleHoldingHandler.stopHolding(player);
    }
    if (travel.rope != null) ServerChainConveyorHandler.handleStopRidingPacket(player);
  }

  private static Travel travel(ServerPlayer player) {
    return TRAVEL.computeIfAbsent(player, key -> new Travel());
  }

  private static final class Travel {
    private HandleBlockEntity handle;
    private boolean handleReleased;
    private UUID rope;
    private ServerLevel ropeLevel;
    private int ropeHeartbeat;
    private boolean ropeReleased;
  }
}
