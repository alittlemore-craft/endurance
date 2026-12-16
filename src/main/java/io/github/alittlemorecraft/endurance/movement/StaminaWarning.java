package io.github.alittlemorecraft.endurance.movement;

final class StaminaWarning {
  private static final int LEAD_TICKS = 60;
  private boolean played;
  private double previous = Double.NaN;
  private double previousExtraCost;

  boolean due(double usable, double actionCost) {
    double loss = previous - usable;
    previous = usable;
    // Include sustained payments by other mods, without projecting a single purchase over three
    // seconds.
    double extraCost = Math.max(0, loss - actionCost);
    double drain = Math.min(loss, actionCost + Math.min(extraCost, previousExtraCost));
    previousExtraCost = Double.isFinite(extraCost) ? extraCost : 0;
    if (played || !(drain > 0) || usable <= 0 || usable > LEAD_TICKS * drain + 1.0e-8) return false;
    played = true;
    return true;
  }

  void pause() {
    previous = Double.NaN;
    previousExtraCost = 0;
  }

  void reset() {
    pause();
    played = false;
  }
}
