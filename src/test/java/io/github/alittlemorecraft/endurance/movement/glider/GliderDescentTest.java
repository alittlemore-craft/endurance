package io.github.alittlemorecraft.endurance.movement.glider;

public final class GliderDescentTest {
  private GliderDescentTest() {}

  public static void main(String[] args) {
    manualFoldingSurvivesItemSwitches();
    emergencyCadenceSurvivesItemSwitchesAndUse();
    manualReopeningUsesOnlyTheRemainingEmergencyWindow();
  }

  private static void manualFoldingSurvivesItemSwitches() {
    var descent = new GliderDescent();
    require(descent.update(false, true, true) == GliderDescent.Phase.GLIDING, "Auto deployment");
    require(descent.setSteep(true) == GliderDescent.Phase.STEEP, "Hold to descend");
    require(descent.setSteep(false) == GliderDescent.Phase.GLIDING, "Release to glide");
    descent.setSteep(true);
    require(descent.toggle(true, true), "Manual fold accepted");
    require(
        descent.setSteep(true) == GliderDescent.Phase.FOLDED,
        "Descent cannot reopen a folded canopy");
    require(descent.phase() == GliderDescent.Phase.FOLDED, "Fold takes effect immediately");
    descent.update(false, false, true);
    require(
        descent.update(false, true, true) == GliderDescent.Phase.FOLDED,
        "Re-equipping during the descent cannot override manual fold");
    require(descent.toggle(true, true), "Manual reopen accepted");
    require(descent.phase() == GliderDescent.Phase.GLIDING, "Reopening takes effect immediately");
    require(descent.toggle(true, true), "Second fold accepted");
    descent.update(true, false, true);
    require(
        descent.update(false, true, true) == GliderDescent.Phase.GLIDING,
        "Landing restores auto deployment for the next descent");
  }

  private static void emergencyCadenceSurvivesItemSwitchesAndUse() {
    var descent = new GliderDescent();
    descent.update(false, true, true);
    int openings = 0;
    var previous = GliderDescent.Phase.FOLDED;
    for (int tick = 0; tick < 82; tick++) {
      var phase = descent.update(false, tick != 12 && tick != 60, false);
      require(descent.setSteep(true) == phase, "Descent cannot change the emergency cycle");
      if (phase == GliderDescent.Phase.EMERGENCY && previous != GliderDescent.Phase.EMERGENCY) {
        require(tick == 24, "The first emergency opening waits a full 24 ticks");
        openings++;
      }
      if (phase != GliderDescent.Phase.EMERGENCY) {
        require(!descent.toggle(true, false), "Click cannot override exhaustion");
      }
      require(phase != GliderDescent.Phase.GLIDING, "Exhaustion never allows normal glide");
      previous = phase;
    }
    require(openings == 1, "The folded gap outlasts the former native 30 ticks");
    require(
        descent.update(false, true, false) == GliderDescent.Phase.EMERGENCY,
        "A second emergency opening occurs after the full gap");
    require(descent.toggle(true, false), "The player can fold an emergency opening");
    require(descent.phase() == GliderDescent.Phase.FOLDED, "Manual emergency fold is immediate");
  }

  private static void manualReopeningUsesOnlyTheRemainingEmergencyWindow() {
    var descent = new GliderDescent();
    descent.update(false, true, true);
    for (int tick = 0; tick < 24; tick++) {
      require(descent.update(false, true, false) == GliderDescent.Phase.FOLDED, "Initial delay");
      require(!descent.toggle(true, false), "Cannot manually open before the first burst");
    }
    require(
        descent.update(false, true, false) == GliderDescent.Phase.EMERGENCY,
        "Emergency burst begins on schedule");
    require(descent.toggle(true, false), "Emergency folding is permitted");
    for (int tick = 25; tick < 28; tick++) {
      require(
          descent.update(false, true, false) == GliderDescent.Phase.FOLDED,
          "Manual folding suppresses automatic deployment during the burst");
      require(!descent.toggle(false, false), "An unavailable glider cannot open");
    }
    require(descent.toggle(true, false), "Can reopen during the active emergency burst");
    require(descent.phase() == GliderDescent.Phase.EMERGENCY, "Reopening stays exhausted");
    for (int tick = 28; tick < 32; tick++) {
      require(
          descent.update(false, true, false) == GliderDescent.Phase.EMERGENCY,
          "Reopening keeps only the original burst's remaining ticks");
    }
    for (int tick = 32; tick < 82; tick++) {
      require(descent.update(false, true, false) == GliderDescent.Phase.FOLDED, "Full folded gap");
      require(!descent.toggle(true, false), "Click cannot reopen during the folded gap");
    }
    require(
        descent.update(false, true, false) == GliderDescent.Phase.EMERGENCY,
        "Clicking did not change the next burst's schedule");
    require(descent.toggle(true, false), "Can fold the second burst");
    for (int tick = 83; tick < 140; tick++) {
      require(
          descent.update(false, true, false) == GliderDescent.Phase.FOLDED,
          "Manual fold remains active into the folded gap");
      if (tick >= 90) {
        require(!descent.toggle(true, false), "A failed click must leave the glider folded");
      }
    }
    require(
        descent.update(false, true, false) == GliderDescent.Phase.FOLDED,
        "Failed clicks left automatic deployment disabled at the next burst");
    require(
        descent.toggle(true, false), "The scheduled window still permits an explicit reopening");
  }

  private static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }
}
