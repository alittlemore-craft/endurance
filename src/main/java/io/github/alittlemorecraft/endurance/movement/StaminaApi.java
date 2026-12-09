package io.github.alittlemorecraft.endurance.movement;

import net.minecraft.server.level.ServerPlayer;

public final class StaminaApi {
  private StaminaApi() {}

  public static Snapshot read(ServerPlayer player) {
    var reserve = StaminaReserve.get(player);
    return new Snapshot(
        reserve.stamina(), reserve.extraStamina(), reserve.maxStamina(), reserve.isDepleted());
  }

  public static boolean trySpend(ServerPlayer player, double baseCost, int recoveryDelay) {
    validateCost(baseCost, recoveryDelay);
    if (!player.isAlive() || player.isSpectator()) return false;
    if (player.isCreative()) return true;
    return StaminaReserve.get(player)
        .trySpend(SharedStamina.exertionCost(player, baseCost, null), recoveryDelay);
  }

  static void validateCost(double baseCost, int recoveryDelay) {
    if (!Double.isFinite(baseCost) || baseCost <= 0 || recoveryDelay < 0) {
      throw new IllegalArgumentException(
          "Stamina cost must be finite and positive and delay nonnegative");
    }
  }

  public record Snapshot(double regular, double temporary, double capacity, boolean depleted) {}
}
