package io.github.alittlemorecraft.endurance.movement;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import org.jetbrains.annotations.Nullable;

public final class StaminaActivityEvent extends Event {
  private final ServerPlayer player;
  private @Nullable Claim claim;

  StaminaActivityEvent(ServerPlayer player) {
    this.player = player;
  }

  public ServerPlayer player() {
    return player;
  }

  public boolean claim(double baseCost, int recoveryDelay) {
    StaminaApi.validateCost(baseCost, recoveryDelay);
    if (claim != null) return false;
    claim = new Claim(baseCost, recoveryDelay);
    return true;
  }

  @Nullable
  Claim claim() {
    return claim;
  }

  record Claim(double cost, int recoveryDelay) {}
}
