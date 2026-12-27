package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Server-side rate adjustment for a single piece of equipment in use. Each pick contributes
 * equally. Listeners should treat the live stack as read-only.
 */
public final class ClimbingGearEvent extends Event {
  public enum Action {
    PICK_CLIMB,
    TETHER_RECOVERY,
    TROLLEY_BRAKE
  }

  private final ServerPlayer player;
  private final Action action;
  private final ItemStack equipment;
  private double multiplier = 1;

  private ClimbingGearEvent(ServerPlayer player, Action action, ItemStack equipment) {
    this.player = player;
    this.action = action;
    this.equipment = equipment;
  }

  public ServerPlayer player() {
    return player;
  }

  public Action action() {
    return action;
  }

  public ItemStack equipment() {
    return equipment;
  }

  public double multiplier() {
    return multiplier;
  }

  public void multiply(double factor) {
    if (!Double.isFinite(factor * multiplier) || factor < 0)
      throw new IllegalArgumentException("Invalid equipment multiplier");
    multiplier *= factor;
  }

  static double rate(ServerPlayer player, Action action, ItemStack equipment) {
    return NeoForge.EVENT_BUS.post(new ClimbingGearEvent(player, action, equipment)).multiplier();
  }
}
