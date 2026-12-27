package io.github.alittlemorecraft.endurance.rope;

import io.github.alittlemorecraft.endurance.ledge.LedgeAnimation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Samples the server's displacement. Rendering never advances a climbing cycle. */
final class RopeAnimation {
  record Swing(double speed, double angle, double rate) {
    static final Swing STILL = new Swing(0, 0, 0);

    Swing advance(double nextSpeed) {
      double v = .72 * (rate - .17 * angle + .32 * (nextSpeed - speed));
      double next = Math.clamp(angle + v, -.115, .115);
      return new Swing(nextSpeed, next, next - angle);
    }

    float sample(double elapsed) {
      return (float) (angle - rate * (1 - Math.clamp(elapsed, 0, 1)));
    }
  }

  record Motion(
      double distance,
      double step,
      Vec3 velocity,
      double effort,
      int start,
      double previousEffort,
      Swing swing) {
    static Motion begin(int now) {
      return new Motion(0, 0, Vec3.ZERO, 0, now, 0, Swing.STILL);
    }

    Motion next(RopeNetwork.Hold prev, RopeNetwork.Hold current, int now) {
      if (prev.mode() != current.mode() || !prev.line().equals(current.line())) return begin(now);
      Vec3 travel = current.feet().subtract(prev.feet());
      if (travel.lengthSqr() > 4) return begin(now);
      double stride =
          switch (current.mode()) {
            case PICKS -> travel.length();
            case HAND -> Math.abs(current.index() - prev.index()) * .5;
            default -> 0;
          };
      stride = Math.min(.16, stride);
      return new Motion(
          distance + stride,
          stride,
          velocity.lerp(travel, .43),
          Mth.clamp(effort + (stride > .002 ? .34 : -.23), 0, 1),
          start,
          effort,
          current.mode() == RiderState.Mode.WRENCH
              ? swing.advance(Math.min(.6, Math.abs(current.index() - prev.index()) * .5))
              : Swing.STILL);
    }

    double exertion(double elapsed) {
      return Mth.lerp(Math.clamp(elapsed, 0, 1), previousEffort, effort);
    }

    double phase(float partial) {
      return (distance - step * (1 - partial)) * Math.PI * 2 / .92;
    }
  }

  private RopeAnimation() {}

  record Frame(Vec3 feet, double index, Vec3 left, Vec3 right, double beat) {
    static Frame of(RopeNetwork.Hold state) {
      var picks = state.picks();
      return new Frame(
          state.feet(),
          state.index(),
          picks == null ? null : picks.left(),
          picks == null ? null : picks.right(),
          picks == null ? 0 : picks.beat());
    }

    Frame blend(Frame next, double delta) {
      if (delta >= 1 || (left == null) != (next.left == null)) return next;
      if (delta <= 0) return this;
      double span = next.beat - beat;
      return new Frame(
          feet.lerp(next.feet, delta),
          Mth.lerp(delta, index, next.index),
          left == null ? null : left.lerp(next.left, delta),
          right == null ? null : right.lerp(next.right, delta),
          (beat + delta * (span < 0 ? span + 10 : span)) % 10);
    }
  }

  static final class Turn {
    private double last = -1;
    private float angle;

    float sample(float desired, double time) {
      desired = Mth.wrapDegrees(desired);
      if (last < 0) angle = desired;
      if (Math.abs(desired) > 135 && Math.abs(angle) > 45 && desired * angle < 0)
        desired = Math.copySign(180, angle);
      float speed = Math.abs(desired) >= 65 ? 28 : 54;
      angle = Mth.approach(angle, desired, speed * (float) Math.max(time - last, 0));
      last = time;
      return angle;
    }
  }

  static float opening(float angle) {
    float t = Math.clamp((Math.abs(angle) - 30) / 30, 0, 1);
    return t * t * (3 - 2 * t);
  }

  static Vec3 pickView(
      Vec3 hand,
      double eye,
      float look,
      float pitch,
      float angle,
      float cameraTurn,
      int side,
      boolean loose) {
    // When the player turns past the rear seam, tuck one pick before bringing
    // the other into view. The planted wrist never follows the camera.
    if (Math.abs(cameraTurn) >= 65) {
      if (!loose) return null;
      float lift = Math.min(1, Math.abs(angle) / Math.min(100, Math.abs(cameraTurn)));
      float tuck = 1 - lift * lift * (3 - 2 * lift);
      return new Vec3(side * (.39 + .44 * tuck), -.24 - .92 * tuck, .28);
    }
    Vec3 view = hand.subtract(0, eye, 0).yRot(look * Mth.DEG_TO_RAD).xRot(pitch * Mth.DEG_TO_RAD);
    // The hand pass adds depth in front of the eye. Crossing the eye plane
    // in world space can still leave an entire pick visible in that pass.
    view = new Vec3(view.x, view.y, Math.hypot(.10, Math.max(0, view.z)));
    if (loose) return view.lerp(new Vec3(side * .39, -.24, .28), opening(angle));
    float turn = Math.max(Math.abs(cameraTurn), Math.abs(angle));
    if (turn >= 65) return null;
    float exit = Math.clamp((turn - 35) / 30, 0, 1);
    return view.lerp(new Vec3(side * 1.68, -.35, .28), exit * exit * (3 - 2 * exit));
  }

  static LedgeAnimation climb(
      Frame frame,
      Motion motion,
      float facing,
      float angle,
      int offhand,
      boolean single,
      double width,
      double height) {
    float effort = (float) motion.effort;
    float opening = opening(angle);
    float twist = Mth.clamp(angle * (.15f + (single ? .17f : .33f) * opening), -48, 48);
    float yaw = facing + twist;
    float head = Mth.clamp(angle - twist, -76, 76);
    Vec3 left = frame.left, right = frame.right;
    int loose = single ? -offhand : angle > 0 ? -1 : 1;
    Vec3 open =
        frame.feet.add(
            new Vec3(
                    loose * .39 * width,
                    (single ? .88 : 1.35) * height,
                    (single ? -.06 : .24) * width)
                .yRot(-(facing + angle) * Mth.DEG_TO_RAD));
    if (loose > 0) left = left.lerp(open, single ? 1 : opening);
    else right = right.lerp(open, single ? 1 : opening);
    double phase = frame.beat * Math.PI / 5;
    float weight =
        (float) Math.sin(phase) * effort + (single ? offhand * .82f : -loose * opening * .65f);
    float drive = (float) Math.cos(phase) * effort;
    var local = motion.velocity.yRot(facing * Mth.DEG_TO_RAD);
    float traverse = (float) Math.clamp(local.x * 9, -1, 1);
    float rise = (float) Math.clamp(local.y * 9, -1, 1);
    float bend = -.31f - .14f * Math.abs(weight) + .1f * rise;
    float kick = drive * (.16f + .27f * rise) - .1f * weight;
    return new LedgeAnimation(
        0,
        frame.feet,
        yaw,
        head,
        -.1f + .17f * Math.abs(weight) * rise - .06f * opening,
        -.075f * weight - .09f * traverse,
        .04f + .061f * Math.abs(drive) - .035f * rise,
        1.32f * weight + 1.76f * traverse,
        bend - kick,
        bend + kick,
        .16f * traverse * drive,
        left,
        right,
        false,
        false);
  }

  static LedgeAnimation hanging(
      RiderState.Mode mode,
      Vec3 pin,
      RopeGrips grips,
      float yaw,
      int side,
      double width,
      double scale,
      Vec3 speed,
      float push,
      float breath,
      float shock) {
    boolean tool = mode == RiderState.Mode.WRENCH;
    boolean rope = mode == RiderState.Mode.HAND;
    Vec3 center =
        rope
            ? pin.lerp(grips.left().lerp(grips.right(), .5), .64)
            : tool
                ? (side > 0 ? grips.right() : grips.left())
                : grips.left().lerp(grips.right(), .5);
    yaw += grips.turn();
    if (!tool && !rope) {
      // When looking along the cable take the near side of the loop with both hands.
      var delta = grips.left().subtract(center).yRot(yaw * Mth.DEG_TO_RAD);
      double across = Math.clamp(delta.x / .092, 0, 1);
      var palm = delta.scale(across).yRot(-yaw * Mth.DEG_TO_RAD);
      grips = new RopeGrips(center.add(palm), center.subtract(palm));
    }
    float sway = (float) Math.clamp(speed.x, -.3, .3);
    float lean =
        (float) Math.clamp(speed.z * .13, -.036, .036) + .008f * breath - (tool ? 0 : .084f);
    float roll = push * .027f - sway * .068f;
    // Only the visible rider moves under the load. The eye and collisions follow the server.
    Vec3 offset =
        new Vec3(
            tool ? -.38 * side : 0,
            tool ? 1.65 : rope ? 1.48 : 1.595,
            tool ? .40 : rope ? .465 : .438);
    Vec3 feet = center.subtract(offset.multiply(width, scale, width).yRot(-yaw * Mth.DEG_TO_RAD));
    Vec3 free =
        feet.add(
            new Vec3(side * .415, .84 + .025 * breath, .095 - speed.z * .48)
                .multiply(width, scale, width)
                .yRot(-yaw * Mth.DEG_TO_RAD));
    float bend = .23f + .12f * shock + lean;
    return new LedgeAnimation(
        0,
        feet,
        yaw,
        0,
        lean,
        roll,
        0,
        push * .32f - sway * .94f,
        -bend - .29f * push + .045f * breath,
        -bend + .29f * push - .045f * breath,
        .09f * sway,
        grips.left() == null ? free : grips.left(),
        grips.right() == null ? free : grips.right(),
        false,
        false);
  }

  static LedgeAnimation sample(
      Player player,
      RopeNetwork.Hold state,
      Motion motion,
      Frame frame,
      Turn turn,
      Vec3 pin,
      RopeGrips grips,
      double now,
      float partial,
      float load) {
    if (state.carry() != null) return null;
    var feet = state.mode() == RiderState.Mode.TETHER ? player.getPosition(partial) : frame.feet;
    float yaw = player.getViewYRot(partial);
    double scale = player.getBbHeight() / 1.8;
    double width = player.getBbWidth() / .6;
    int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
    if (state.mode() == RiderState.Mode.PICKS && state.picks() != null) {
      float facing = state.picks().facing();
      float look =
          player.isLocalPlayer() ? yaw : Mth.rotLerp(partial, player.yHeadRotO, player.yHeadRot);
      return climb(
          frame,
          motion,
          facing,
          turn.sample(look - facing, now),
          side,
          !RopeItems.pick(player.getMainHandItem()),
          width,
          scale);
    }
    float support = load * load * (3 - 2 * load);
    Vec3 speed = motion.velocity.yRot(yaw * Mth.DEG_TO_RAD);
    float reach = (float) Mth.clamp((now - motion.start) / 3, 0, 1);
    float shock = (float) Math.sin(Math.PI * reach);
    float breath = (float) Math.sin(now * Math.PI / 32);
    float push = (float) (Math.sin(motion.phase(partial)) * motion.effort);
    var hanging =
        grips == null
            ? null
            : hanging(
                state.mode(), pin, grips, yaw, side, width, scale, speed, push, breath, shock);
    if (hanging != null && support == 0) return hanging;
    if (hanging != null) feet = hanging.feet().lerp(feet, support);
    float sway = (float) Math.clamp(speed.x, -.3, .3);
    float roll =
        Mth.lerp(support, hanging == null ? 0 : hanging.roll(), -sway * .24f + side * .02f);
    float lean =
        Mth.lerp(
            support,
            hanging == null ? 0 : hanging.lean(),
            -.21f + (float) Math.clamp(speed.z * .57, -.29, .29) + .012f * breath);
    float hips =
        Mth.lerp(support, hanging == null ? 0 : hanging.hipShift(), -sway * 4 + side * .24f);
    float bend = Mth.lerp(support, .23f, .6f) + .12f * shock;
    Vec3[] hands = new Vec3[2];
    for (int arm : new int[] {1, -1}) {
      Vec3 rest = new Vec3(arm * .42, .83 + .04 * breath, .13);
      Vec3 point = rest;
      if (side != arm) point = rest.add(-arm * .07, .15 * push, .07);
      Vec3 hand =
          feet.add(
              rest.lerp(point, reach * (1 - support))
                  .multiply(width, scale, width)
                  .yRot(-yaw * Mth.DEG_TO_RAD));
      Vec3 grip = grips == null ? null : arm > 0 ? grips.left() : grips.right();
      if (support < 1 && grip != null) {
        double arc = 4 * support * (1 - support);
        Vec3 outward = new Vec3(arm * .18, 0, .24).yRot(-yaw * Mth.DEG_TO_RAD);
        hand = grip.lerp(hand, support).add(outward.scale(arc * width));
      }
      hands[arm > 0 ? 0 : 1] = hand;
    }
    return new LedgeAnimation(
        0,
        feet,
        yaw,
        0,
        lean,
        roll,
        support * (.04f + .075f * shock - .009f * breath),
        hips,
        -bend - .29f * push + .08f * breath,
        -bend + .29f * push - .08f * breath,
        .09f * sway,
        hands[0],
        hands[1],
        false,
        false);
  }
}
