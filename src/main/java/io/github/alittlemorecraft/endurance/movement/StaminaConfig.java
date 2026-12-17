package io.github.alittlemorecraft.endurance.movement;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class StaminaConfig {
  public static final ModConfigSpec COMMON_SPEC;
  public static final ModConfigSpec SPEC;
  private static final ModConfigSpec.BooleanValue ENABLED;
  private static final ModConfigSpec.BooleanValue PROGRESSION;
  private static final ModConfigSpec.BooleanValue ACQUISITION;
  static final ModConfigSpec.DoubleValue SPRINT;
  static final ModConfigSpec.DoubleValue SWIM;
  static final ModConfigSpec.DoubleValue CLIMB;

  static {
    var common = new ModConfigSpec.Builder();
    ENABLED =
        common
            .comment("Enable stamina for every player on this installation's worlds or server.")
            .translation("endurance.configuration.staminaEnabled")
            .define("staminaEnabled", true);
    PROGRESSION =
        common
            .comment("Allow permanent stamina upgrades and their sources.")
            .translation("endurance.configuration.permanentProgressionEnabled")
            .worldRestart()
            .define("permanentProgressionEnabled", true);
    ACQUISITION =
        common
            .comment("Allow Vitality Elixir brewing and ingredient loot.")
            .translation("endurance.configuration.permanentProgressionAcquisitionEnabled")
            .worldRestart()
            .define("permanentProgressionAcquisitionEnabled", true);
    COMMON_SPEC = common.build();

    var builder = new ModConfigSpec.Builder();
    builder.push("movement");
    SPRINT =
        builder
            .comment("Stamina spent per tick while sprinting.")
            .defineInRange("sprintCost", 5.0, 0.0, Double.MAX_VALUE);
    SWIM =
        builder
            .comment("Stamina spent per tick while actively swimming.")
            .defineInRange("swimCost", 6.0, 0.0, Double.MAX_VALUE);
    CLIMB =
        builder
            .comment("Stamina spent per tick while ascending a climbable.")
            .defineInRange("climbCost", 3.0, 0.0, Double.MAX_VALUE);
    builder.pop();
    SPEC = builder.build();
  }

  private StaminaConfig() {}

  static boolean isEnabled() {
    return !COMMON_SPEC.isLoaded() || ENABLED.get();
  }

  static boolean progressionEnabled() {
    return !COMMON_SPEC.isLoaded() || PROGRESSION.get();
  }

  static boolean acquisitionEnabled() {
    return progressionEnabled() && (!COMMON_SPEC.isLoaded() || ACQUISITION.get());
  }
}
