package io.github.alittlemorecraft.endurance.rope;

import io.github.alittlemorecraft.endurance.movement.StaminaReserve;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

final class RopeThrow {
  static final int FULL = 20;

  private RopeThrow() {}

  static int cost(int ticks) {
    return 5 + 2 * ticks;
  }

  static int affordable(Player player, int held) {
    var reserve = StaminaReserve.get(player);
    int ticks = Math.min(held, FULL);
    while (ticks >= 0 && !reserve.canAfford(cost(ticks))) ticks--;
    return ticks;
  }

  static Vec3 impulse(Vec3 aim, int ticks) {
    double force = (double) ticks / FULL;
    return aim.scale(.26 + 1.38 * force * (.66 + .34 * force)).add(0, .065 + .165 * force, 0);
  }
}
