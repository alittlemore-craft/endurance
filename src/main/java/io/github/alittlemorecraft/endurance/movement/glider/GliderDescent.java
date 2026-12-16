package io.github.alittlemorecraft.endurance.movement.glider;

final class GliderDescent {
  private static final int FIRST_EMERGENCY_WAIT = 24;
  private static final int EMERGENCY_OPEN_TICKS = 8;
  private static final int EMERGENCY_FOLDED_TICKS = 50;

  private Phase phase = Phase.FOLDED;
  private boolean manuallyFolded;
  private boolean emergencyWindow;
  private int exhaustedTicks;

  Phase update(boolean supported, boolean canDeploy, boolean hasStamina) {
    emergencyWindow = false;
    if (supported) {
      manuallyFolded = false;
      exhaustedTicks = 0;
      phase = Phase.FOLDED;
    } else if (hasStamina) {
      exhaustedTicks = 0;
      phase = canDeploy && !manuallyFolded ? Phase.GLIDING : Phase.FOLDED;
    } else {
      emergencyWindow =
          exhaustedTicks >= FIRST_EMERGENCY_WAIT
              && exhaustedTicks < FIRST_EMERGENCY_WAIT + EMERGENCY_OPEN_TICKS;
      exhaustedTicks++;
      if (exhaustedTicks == FIRST_EMERGENCY_WAIT + EMERGENCY_OPEN_TICKS + EMERGENCY_FOLDED_TICKS) {
        exhaustedTicks = FIRST_EMERGENCY_WAIT;
      }
      phase = emergencyWindow && canDeploy && !manuallyFolded ? Phase.EMERGENCY : Phase.FOLDED;
    }
    return phase;
  }

  boolean toggle(boolean canDeploy, boolean hasStamina) {
    if (phase != Phase.FOLDED) {
      manuallyFolded = true;
      phase = Phase.FOLDED;
      return true;
    }
    if (!canDeploy || !(hasStamina || emergencyWindow)) return false;
    manuallyFolded = false;
    phase = hasStamina ? Phase.GLIDING : Phase.EMERGENCY;
    return true;
  }

  Phase setSteep(boolean held) {
    if (phase == Phase.GLIDING || phase == Phase.STEEP) phase = held ? Phase.STEEP : Phase.GLIDING;
    return phase;
  }

  Phase phase() {
    return phase;
  }

  enum Phase {
    FOLDED,
    GLIDING,
    STEEP,
    EMERGENCY
  }
}
