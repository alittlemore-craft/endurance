package io.github.alittlemorecraft.endurance.ledge;

import io.github.alittlemorecraft.endurance.compat.CarryHands;
import io.github.alittlemorecraft.endurance.hook.HookGeometry;
import io.github.alittlemorecraft.endurance.hook.Hooks;
import io.github.alittlemorecraft.endurance.movement.StaminaReserve;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** The surface can turn and deform independently of any block grid during the lift. */
public final class HookClimb {
  public interface Surface extends HookGeometry.Attachment {
    @Nullable
    Vec3 local(Vec3 point);

    @Nullable
    Vec3 resolve(Vec3 local);

    @Nullable
    Vec3 landing(Player player, Vec3 anchor, Vec3 start);

    Vec3 brace(Player player, Vec3 anchor, Vec3 start);

    boolean transfer(Player player, Vec3 from, Vec3 to);
  }

  private static final int RISE = 8;
  private static final int DURATION = RISE + 5;
  private final Surface surface;
  private final Vec3 localStart;
  private int tick;

  private HookClimb(Surface surface, Vec3 localStart) {
    this.surface = surface;
    this.localStart = localStart;
  }

  public static @Nullable HookClimb start(ServerPlayer player, Surface surface, Vec3 anchor) {
    if (player.onGround() || !available(player)) return null;
    Vec3 feet = Hooks.geometry().toWorld(player, player.position());
    if (feet.subtract(anchor).horizontalDistanceSqr() < 1e-6) return null;
    Vec3 start = surface.brace(player, anchor, feet);
    Vec3 landing = surface.landing(player, anchor, start);
    if (landing == null && start != feet) {
      start = feet;
      landing = surface.landing(player, anchor, start);
    }
    if (landing == null || landing.y <= start.y) return null;
    Vec3 local = surface.local(start);
    if (local == null) return null;
    player.stopUsingItem();
    player.setSprinting(false);
    var climb = new HookClimb(surface, local);
    climb.move(player, start, anchor, landing);
    return climb;
  }

  private static boolean available(ServerPlayer player) {
    return Ledges.available(player)
        && StaminaReserve.get(player).hasAvailableStamina()
        && !CarryHands.occupied(player);
  }

  public boolean advance(ServerPlayer player, Vec3 anchor) {
    if (!available(player)) return false;
    Vec3 start = surface.resolve(localStart);
    if (start == null) return false;
    Vec3 landing = surface.landing(player, anchor, start);
    if (landing == null) return false;
    Vec3 next = position(start, landing, tick + 1);
    // A rising back may already overlap the previous tick's absolute position.
    Vec3 carried = position(start, landing, tick);
    if (!surface.transfer(player, carried, next)) return false;
    ++tick;
    move(player, start, anchor, landing);
    return true;
  }

  static Vec3 position(Vec3 start, Vec3 landing, int tick) {
    Vec3 high = new Vec3(start.x, landing.y, start.z);
    return tick <= RISE
        ? start.lerp(high, tick / (double) RISE)
        : high.lerp(landing, (tick - RISE) / (double) (DURATION - RISE));
  }

  public boolean landed() {
    return tick >= DURATION;
  }

  private void move(ServerPlayer player, Vec3 start, Vec3 anchor, Vec3 landing) {
    Vec3 feet = position(start, landing, tick);
    player.setPos(Hooks.geometry().toPlayerCoordinates(player, feet));
    player.connection.resetPosition();
    player.serverLevel().getChunkSource().move(player);
    player.setDeltaMovement(Vec3.ZERO);
    player.setOnGround(landed());
    player.resetFallDistance();
    player.connection.aboveGroundTickCount = 0;
    if (landed()) return;
    Vec3 hand = new Vec3(anchor.x, landing.y, anchor.z);
    Vec3 out = start.subtract(landing).multiply(1, 0, 1).normalize();
    Vec3 reach = hand.subtract(start).subtract(0, player.getBbHeight() * .78, 0).normalize();
    send(player, feet, reach, hand, out);
  }

  public void release(ServerPlayer player) {
    if (player.isAlive() && !player.isPassenger()) {
      player.connection.teleport(
          player.getX(),
          player.getY(),
          player.getZ(),
          player.getYRot(),
          player.getXRot(),
          Set.of(RelativeMovement.Y_ROT, RelativeMovement.X_ROT));
    }
    send(
        player,
        Hooks.geometry().toWorld(player, player.position()),
        Vec3.ZERO,
        Vec3.ZERO,
        Vec3.ZERO);
  }

  private void send(ServerPlayer player, Vec3 feet, Vec3 reach, Vec3 hand, Vec3 out) {
    PacketDistributor.sendToPlayersTrackingEntityAndSelf(
        player,
        new LedgeNetwork.State(
            player.getId(),
            player.level().dimension().location(),
            feet,
            reach,
            null,
            0,
            0,
            false,
            false,
            hand,
            out,
            0,
            LedgeNetwork.Motion.HOOK,
            0,
            false,
            tick / (float) DURATION,
            DURATION,
            tick));
  }
}
