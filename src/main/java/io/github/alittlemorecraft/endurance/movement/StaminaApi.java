package io.github.alittlemorecraft.endurance.movement;

import net.minecraft.server.level.ServerPlayer;

public final class StaminaApi {
  private StaminaApi() {}

  public static Snapshot read(ServerPlayer player) {
    return StaminaReserve.get(player).snapshot();
  }

  /** Restore ordinary stamina up to current capacity. Returns the amount actually restored. */
  public static double restore(ServerPlayer player, double amount) {
    validateGrant(amount);
    if (!player.isAlive() || player.isSpectator() || !StaminaConfig.isEnabled()) return 0;
    return StaminaReserve.get(player).restore(amount);
  }

  /** Keep the larger of the remaining and offered reserves. Returns only the increase. */
  public static double grantTemporary(ServerPlayer player, double amount) {
    validateGrant(amount);
    if (!player.isAlive() || player.isSpectator() || !StaminaConfig.isEnabled()) return 0;
    return StaminaReserve.get(player).grantTemporary(amount);
  }

  private static void validateGrant(double amount) {
    if (!Double.isFinite(amount) || amount <= 0) {
      throw new IllegalArgumentException("Stamina grant must be finite and positive");
    }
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
