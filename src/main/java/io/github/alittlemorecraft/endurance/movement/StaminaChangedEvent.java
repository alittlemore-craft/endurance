package io.github.alittlemorecraft.endurance.movement;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;

/**
 * Observes a completed server-side change. External attribute changes are sampled on the next
 * reserve update. Changes made by listeners to this player do not post nested events.
 */
public final class StaminaChangedEvent extends Event {
  private final ServerPlayer player;
  private final StaminaApi.Snapshot previous;
  private final StaminaApi.Snapshot current;

  StaminaChangedEvent(
      ServerPlayer player, StaminaApi.Snapshot previous, StaminaApi.Snapshot current) {
    this.player = player;
    this.previous = previous;
    this.current = current;
  }

  public ServerPlayer player() {
    return player;
  }

  public StaminaApi.Snapshot previous() {
    return previous;
  }

  public StaminaApi.Snapshot current() {
    return current;
  }
}
