package io.github.alittlemorecraft.endurance.ledge;

import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.TranslatableEnum;

final class GripControls {
  enum Mode implements TranslatableEnum {
    BOTH,
    HOLD,
    PRESS;

    @Override
    public Component getTranslatedName() {
      return Component.translatable(
          "endurance.configuration.catchMode." + name().toLowerCase(Locale.ROOT));
    }
  }

  enum Action {
    HANG,
    PULL,
    LEAP,
    DROP
  }

  static final int ASSIST_TICKS = 5;
  private static final int TAP_TICKS = 5;
  private static final int SETTLE_TICKS = 10;
  private static final int PREPARE_TICKS = 10;
  private static final int SLIP_TICKS = 100;
  private boolean jump, sneak, tap, pendingLeap, pendingDrop;
  private int age, held, slip;

  // Sample on the input side. A burst of position packets is not evidence of a held key.
  static final class Reach {
    private static final int HOLD_SAMPLES = 4;
    private int pressed;

    boolean sample(Mode mode, boolean down, boolean grounded, boolean attached) {
      if (!down) pressed = 0;
      else if (attached || mode != Mode.HOLD && pressed == 0 && !grounded) pressed = HOLD_SAMPLES;
      else if (mode == Mode.PRESS) {
        // Holding the takeoff key or landing with it held cannot arm a fresh press.
        if (grounded || pressed == 0) pressed = 1;
      } else pressed = Math.min(HOLD_SAMPLES, pressed + 1);
      return pressed == HOLD_SAMPLES;
    }
  }

  GripControls(boolean jumping, boolean sneaking) {
    jump = jumping;
    sneak = sneaking;
  }

  // Multiple edges can arrive in one tick. Only simulation ticks advance the hold.
  void recordInput(boolean jumping, boolean sneaking, boolean separate, boolean leap) {
    pendingLeap |= separate && leap;
    pendingDrop |= sneaking && !sneak;
    if (jumping && !jump) tap = !separate;
    if (!jumping && jump) {
      pendingLeap |= tap;
      held = 0;
      tap = false;
    }
    jump = jumping;
    sneak = sneaking;
  }

  Action update(boolean jumping, boolean sneaking, boolean canMove, boolean barrier) {
    recordInput(jumping, sneaking, false, false);
    boolean drop = pendingDrop;
    boolean leap = pendingLeap;
    pendingDrop = pendingLeap = false;
    age = Math.min(age + 1, SETTLE_TICKS + PREPARE_TICKS + 1);
    if (!canMove) held = 0;
    else if (jumping) held = Math.min(held + 1, PREPARE_TICKS + 1);
    if (!canMove || held >= TAP_TICKS) tap = false;
    if (drop) return Action.DROP;
    if (!canMove) return Action.HANG;
    if (leap) return Action.LEAP;
    return prepared(barrier) >= (barrier ? TAP_TICKS : PREPARE_TICKS + 1)
        ? Action.PULL
        : Action.HANG;
  }

  private int prepared(boolean barrier) {
    // Delay only the pull. A fresh tap during the pause still leaps.
    return barrier ? held : Math.min(held, Math.max(0, age - SETTLE_TICKS));
  }

  float readiness(boolean barrier) {
    return Math.min(1, prepared(barrier) / (float) (barrier ? TAP_TICKS - 1 : PREPARE_TICKS));
  }

  boolean losesGrip(boolean rested, boolean supported) {
    if (rested) slip = 0;
    else if (!supported) slip++;
    return slip >= SLIP_TICKS;
  }

  boolean slipping() {
    return slip > 0;
  }
}
