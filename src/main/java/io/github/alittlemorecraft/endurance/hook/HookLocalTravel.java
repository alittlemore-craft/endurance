package io.github.alittlemorecraft.endurance.hook;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

public final class HookLocalTravel {
  private static final int MAX_PENDING_INPUTS = 12;
  private static final int MAX_PREDICTION_TICKS = 3;
  private static final int SNAPSHOT_TIMEOUT = 20;
  private static final Deque<ReelInput> PENDING = new ArrayDeque<>();
  private static @Nullable HookNetwork.Snapshot authoritative;
  private static @Nullable Travel ropeDuringTravel;
  private static @Nullable Integer predictedJump;
  private static double lastTravelLength = Double.NaN;
  private static int snapshotTick;
  private static int sequence;
  private static boolean winding;
  private static boolean steering;

  private HookLocalTravel() {}

  static void reset() {
    clear();
    sequence = 0;
  }

  private static void clear() {
    authoritative = null;
    predictedJump = null;
    ropeDuringTravel = null;
    lastTravelLength = Double.NaN;
    PENDING.clear();
    winding = false;
    steering = false;
  }

  static void accept(HookNetwork.Snapshot snapshot) {
    LocalPlayer player = Minecraft.getInstance().player;
    if (player == null || snapshot.owner() != player.getId()) return;
    if (!snapshot.anchored() || snapshot.points().isEmpty()) {
      clear();
      return;
    }
    authoritative = snapshot;
    snapshotTick = player.tickCount;
    int acknowledged = snapshot.acknowledgedInput();
    while (!PENDING.isEmpty() && PENDING.getFirst().sequence() - acknowledged <= 0) {
      PENDING.removeFirst();
    }
    if (predictedJump != null && predictedJump - acknowledged <= 0) predictedJump = null;
  }

  static void send(LocalPlayer player, boolean wind, boolean payOut, boolean jump, boolean move) {
    var snapshot = authoritative;
    if (!current(player, snapshot)) return;
    var held = player.getItemInHand(snapshot.hand());
    if (!(held.getItem() instanceof HookItem hook)) return;

    steering = move;
    int input = ++sequence;
    PacketDistributor.sendToServer(new HookNetwork.Controls(wind, payOut, jump, move, input));
    if (jump && canJump(player)) {
      int agility = hook.agilityLevel(held, player.level());
      player.setDeltaMovement(
          HookSwing.jump(player.getDeltaMovement(), player.getLookAngle(), agility));
      predictedJump = input;
    }
    double step =
        HookSwing.reelStep(
            wind && Hooks.canWind(player), payOut, hook.reelSpeed(held, player.level()));
    winding = step < 0;
    if (PENDING.size() == MAX_PENDING_INPUTS) PENDING.removeFirst();
    PENDING.addLast(new ReelInput(input, step));
  }

  static boolean canJump(LocalPlayer player) {
    var rope = travel(player);
    return rope != null && Hooks.canJump(player, rope.points(), rope.length());
  }

  public static void beforeTravel(Player player) {
    if (player != Minecraft.getInstance().player) return;
    ropeDuringTravel = Hooks.canSwing(player) ? travel((LocalPlayer) player) : null;
    if (ropeDuringTravel == null) {
      lastTravelLength = Double.NaN;
      return;
    }
    double length = ropeDuringTravel.length();
    double reelStep =
        Double.isNaN(lastTravelLength)
            ? 0
            : Math.clamp(
                length - lastTravelLength, -ropeDuringTravel.windingSpeed(), HookItem.REEL_OUT);
    lastTravelLength = length;
    if (winding) {
      Vec3 lift =
          Hooks.ledgeMotion(
              player,
              Hooks.eye(player),
              ropeDuringTravel.points(),
              length,
              ropeDuringTravel.maximum());
      if (lift != Vec3.ZERO) {
        // Predict the ledge lift as travel so sustained winding does not need teleport packets.
        player.setDeltaMovement(lift);
        ropeDuringTravel = null;
        return;
      }
    }
    Hooks.prepareTravel(
        player,
        ropeDuringTravel.points(),
        length,
        reelStep,
        ropeDuringTravel.pivotMotion(),
        ropeDuringTravel.stabilize());
  }

  public static void afterTravel(Player player) {
    if (player != Minecraft.getInstance().player || ropeDuringTravel == null) return;
    var rope = ropeDuringTravel;
    ropeDuringTravel = null;
    Hooks.finishTravel(player, rope.points(), rope.length(), rope.pivotMotion());
  }

  private static boolean current(LocalPlayer player, @Nullable HookNetwork.Snapshot snapshot) {
    return snapshot != null
        && snapshot.owner() == player.getId()
        && player.level().dimension().location().equals(snapshot.dimension())
        && player.tickCount - snapshotTick <= SNAPSHOT_TIMEOUT;
  }

  private static @Nullable Travel travel(LocalPlayer player) {
    var snapshot = authoritative;
    if (!current(player, snapshot) || predictedJump != null) return null;
    var held = player.getItemInHand(snapshot.hand());
    if (!(held.getItem() instanceof HookItem hook)) return null;

    double maximum = hook.range(held, player.level());
    double length = snapshot.length();
    for (var pending : PENDING) {
      length = HookSwing.lengthAfterReel(length, maximum, pending.step());
    }
    List<Vec3> points = snapshot.points();
    Vec3 pivotMotion = Vec3.ZERO;
    if (!snapshot.moving().isEmpty()) {
      // The ship's rendered pose trails the server. Predict only outstanding travel ticks.
      int ticks = Math.min(MAX_PREDICTION_TICKS, PENDING.size());
      points = new ArrayList<>(points);
      for (var contact : snapshot.moving()) {
        int index = contact.index();
        points.set(index, points.get(index).add(contact.motion().scale(ticks)));
        if (index == 0 && ticks > 0 && !player.onGround()) pivotMotion = contact.motion();
      }
    }
    return new Travel(
        points,
        length,
        maximum,
        hook.reelSpeed(held, player.level()),
        pivotMotion,
        !steering && Grip.of(held) == Grip.STABILIZING);
  }

  private record ReelInput(int sequence, double step) {}

  private record Travel(
      List<Vec3> points,
      double length,
      double maximum,
      double windingSpeed,
      Vec3 pivotMotion,
      boolean stabilize) {}
}
