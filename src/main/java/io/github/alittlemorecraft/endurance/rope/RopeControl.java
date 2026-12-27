package io.github.alittlemorecraft.endurance.rope;

import io.github.alittlemorecraft.endurance.movement.StaminaApi;
import net.minecraft.server.level.ServerPlayer;

final class RopeControl {
  private RopeControl() {}

  static boolean release(RiderState rider, int keys) {
    int input = keys & (RopeNetwork.HOLD_JUMP | RopeNetwork.HOLD_USE);
    if (input != rider.releaseKey) rider.releasing = 0;
    rider.releaseKey = input;
    if (!rider.clipped() || Integer.bitCount(input) != 1) return false;
    rider.crossing = 0;
    return ++rider.releasing >= RiderState.HOLD;
  }

  static void receive(RiderState rider, int keys, boolean ready) {
    if ((keys & (RopeNetwork.IN | RopeNetwork.OUT)) == 0 && ready) rider.waitForNeutral = false;
  }

  static int passage(RiderState rider, int keys, boolean ready) {
    int direction = RiderState.axis(keys, RopeNetwork.IN, RopeNetwork.OUT);
    if (!ready
        || rider.waitForNeutral
        || rider.releasing > 0
        || Math.signum(rider.crossing) != direction) rider.crossing = 0;
    if (!ready || rider.waitForNeutral || rider.releasing > 0 || direction == 0) return 0;
    rider.crossing += direction;
    if (Math.abs(rider.crossing) < RiderState.CROSS) return 0;
    rider.crossing = 0;
    return direction;
  }

  static double pass(ServerPlayer p, RiderState state, RopeLine line, int index, int sign) {
    int next = index + sign;
    if (next < 0 || next > line.end() || !StaminaApi.trySpend(p, 20, 10)) {
      state.waitForNeutral = true;
      return index;
    }
    state.speed = sign * .12;
    state.crossing = 0;
    state.stopped = false;
    return index + sign * .4;
  }
}
