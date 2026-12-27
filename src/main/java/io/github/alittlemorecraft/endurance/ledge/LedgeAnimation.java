package io.github.alittlemorecraft.endurance.ledge;

import io.github.alittlemorecraft.endurance.ledge.LedgeNetwork.Motion;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Hands share world-space contacts across the camera, player skin and observer views. */
public record LedgeAnimation(
    float tuck,
    Vec3 feet,
    float yaw,
    float head,
    float lean,
    float roll,
    float crouch,
    float hipShift,
    float leftLeg,
    float rightLeg,
    float swing,
    Vec3 left,
    Vec3 right,
    boolean helper,
    boolean hooking) {
  private static final double CYCLE = .76;

  private static float smooth(double x) {
    double t = Mth.clamp(x, 0, 1);
    return (float) (t * t * (3 - 2 * t));
  }

  private static float pulse(float t, float center, float halfWidth) {
    return smooth(1 - Math.abs(t - center) / halfWidth);
  }

  static float handPress(float tick, float high) {
    // Keep the hands in view between the initial pull and the push over the lip.
    return smooth(tick / (high * .55F)) * (1 - smooth((tick - high - 1) / 4));
  }

  record Balance(float hips, float roll, float breath, float legs) {}

  static Balance balance(double age, double travel, float transfer, float hanging) {
    float idle = (1 - transfer) * hanging;
    float breath = idle * (float) Math.sin(age * (2 * Math.PI / 74));
    float drift = idle * (float) Math.sin(age * (2 * Math.PI / 56));
    // The positive half of the hand cycle loads the left palm, in either direction.
    float weight = hanging * transfer * (float) Math.sin(travel * (2 * Math.PI / CYCLE));
    return new Balance(
        .32F * drift + 1.4F * weight,
        -.017F * drift - .055F * weight,
        breath,
        .068F * idle * (float) Math.cos(age * (2 * Math.PI / 56)) - .075F * weight);
  }

  record Step(double shift, double rise) {}

  static Step step(double travel, int side) {
    double phase = travel / CYCLE + (side > 0 ? 0 : .5);
    phase -= Math.floor(phase);
    // Subtract body travel throughout the planted half. The free hand overtakes it.
    double lift = Math.max(0, 2 * phase - 1);
    return new Step(CYCLE * (.25 - phase + smooth(lift)), .16 * Math.sin(lift * Math.PI));
  }

  public static @Nullable LedgeAnimation sample(AbstractClientPlayer player, float partial) {
    var pose = LedgeClient.pose(player, partial);
    boolean helper = pose == null;
    if (helper) pose = LedgeClient.helping(player, partial);
    if (pose == null) return null;
    float look = Mth.rotLerp(partial, player.yHeadRotO, player.yHeadRot);
    var game = Minecraft.getInstance();
    var camera = game.gameRenderer.getMainCamera();
    if (camera.getEntity() == player) {
      look = camera.getYRot() - (game.options.getCameraType().isMirrored() ? 180 : 0);
    }
    Vec3 wall = pose.out().scale(-1);
    float facing = (float) Math.toDegrees(Math.atan2(-wall.x, wall.z));
    float tick = pose.motion() == Motion.HANG ? 0 : pose.animationTick();
    float lift = smooth(tick / 8);
    float finish = smooth((tick - 10) / 3);
    // Clear the climber's head as both shoulders come level with the lip.
    float rockBack = smooth((tick - 2) / 4) * (1 - smooth((tick - 10) / 3));
    Vec3 anchor = pose.hand();
    Vec3 tangent = new Vec3(wall.z, 0, -wall.x).normalize();
    var partner = pose.helper() == 0 ? null : player.level().getEntity(pose.helper());
    int helpingSide =
        partner != null && partner.getPosition(partial).subtract(anchor).dot(tangent) < -.15
            ? -1
            : 1;
    // Meet beside the climber's head, on the side nearest the helper.
    Vec3 handoff =
        anchor
            .add(tangent.scale(helpingSide * .44))
            .add(pose.out().scale(.08 - .31 * lift))
            .add(0, .28 + .72 * lift, 0);
    if (helper) {
      Vec3 feet = player.getPosition(partial);
      Vec3 aim = anchor.add(pose.out().scale(.32)).subtract(feet);
      float yaw = (float) Math.toDegrees(Math.atan2(-aim.x, aim.z));
      float bend = smooth(pose.bend());
      float effort = bend * (1 - finish);
      Vec3 brace = feet.add(new Vec3(helpingSide * .38, 1.13, -.24).yRot(-yaw * Mth.DEG_TO_RAD));
      Vec3 pulling =
          handoff.lerp(
              feet.add(new Vec3(-helpingSide * .38, .91, .18).yRot(-yaw * Mth.DEG_TO_RAD)), finish);
      Vec3 rest = new Vec3(helpingSide * .34, .79, .06).yRot(-yaw * Mth.DEG_TO_RAD);
      brace = feet.add(rest).lerp(brace, bend);
      pulling = feet.add(-rest.x, rest.y, -rest.z).lerp(pulling, bend);
      return new LedgeAnimation(
          0,
          feet,
          yaw,
          Mth.wrapDegrees(look - yaw),
          (.94F - .90F * smooth((tick - 2) / 4)) * effort,
          -.10F * helpingSide * effort,
          // Lean from the hips. A rigid leg can only lower its pivot by the rise of the sole.
          .025F * effort * effort,
          0,
          -.45F * effort,
          .49F * effort,
          0,
          helpingSide > 0 ? brace : pulling,
          helpingSide > 0 ? pulling : brace,
          true,
          false);
    }
    boolean vault = pose.motion() == Motion.VAULT;
    boolean barrier = pose.motion() == Motion.BARRIER;
    boolean pulling = pose.motion() != Motion.HANG;
    float high = vault ? 5 : 8;
    float land = pulling ? smooth((tick - high - 1) / 4) : 0;
    float drive = pulling ? pulse(tick, high * .55F, high * .55F) : 0;
    float catchLoad = pulling ? 0 : pulse(LedgeClient.catchAge(player, partial), 2.5F, 2.5F);
    float stride = pose.stride() * (1 - smooth(tick / 2));
    var balance =
        balance(
            player.tickCount + (double) partial,
            pose.travel(),
            pose.transfer(),
            1 - smooth(tick / 2));
    float angle = LedgeClient.turn(player, look - facing, partial);
    float opening = smooth((Math.abs(angle) - 35) / 70) * (1 - stride) * (1 - smooth(tick / 3));
    float twist = angle * (.15F + .48F * opening) * (1 - smooth(tick / 4));
    float over = pulling ? pulse(tick, high + 1, 5) : 0;
    float turn = twist + (vault ? 55 : barrier ? 38 : 0) * over;
    float yaw = facing + turn;
    float head = Mth.clamp(angle - turn, -76, 76);
    float lean = (.09F + .47F * drive + .64F * over) * (1 - land);
    float roll = balance.roll() + .12F * twist / 110 + (vault ? .36F : barrier ? .2F : 0) * over;
    // Straighten before crossing the lip. Lowering the hips here sinks the straight boot.
    float crouch =
        pulling ? .06F * (1 - smooth((tick - high + 3) / 3)) : pose.slipping() ? .19F : .06F;
    // Absorb the catch below planted palms. The server still owns both contact points.
    lean += .017F * balance.breath() - .11F * catchLoad;
    crouch += .067F * catchLoad;
    crouch -= .016F * balance.breath();
    float knee = pulling ? pulse(tick, high + .5F, 2.5F) : 0;
    float kick = pulling ? pulse(tick, high + 2, 3) : 0;
    float leftLeg =
        -.28F * (1 - land) + balance.legs() - .84F * knee + (barrier || vault ? -.54F : 0) * over;
    float rightLeg = -.11F * (1 - land) - balance.legs() + .4F * drive - .96F * kick;
    leftLeg -= .32F * catchLoad;
    rightLeg -= .21F * catchLoad;
    float swing = over * (vault ? .89F : barrier ? .66F : .33F);
    if (pose.motion() == Motion.ASSIST) {
      lean *= 1 - .86F * rockBack;
      roll -= .21F * helpingSide * rockBack;
    }
    // The visible rail is below the collision top. Fold over it before the legs clear.
    float plant = vault ? 1 - smooth((tick - 3) / 3) : 0;
    lean = Mth.lerp(plant, lean, 1.27F);
    crouch = Mth.lerp(plant, crouch, .51F);
    leftLeg -= .85F * plant;
    rightLeg += .78F * plant;
    swing += .57F * plant;
    var rail = LedgeClient.rail(player, partial);
    Vec3[] hands = new Vec3[2];
    for (int side : new int[] {1, -1}) {
      Step phase = step(pose.travel(), side);
      float change = pulling ? pulse(tick, side > 0 ? 2.7F : 4.5F, 2) : 0;
      float push = pulling ? smooth((tick - (side > 0 ? 2 : 4)) / 2) : 0;
      double lateral = side * .30 + phase.shift * stride;
      double height = .036 + phase.rise * stride + change * .10;
      double depth = .04 + .12 * push - change * .11;
      if (vault && side < 0) {
        lateral = -.26;
        height = 0;
        depth = .09;
      }
      Vec3 contact =
          rail == null
              ? anchor.add(tangent.scale(lateral)).add(0, height, 0).add(wall.scale(depth))
              : rail.palm(lateral, height, depth, partial);
      boolean joined = pose.motion() == Motion.ASSIST && side == helpingSide;
      if (joined) contact = contact.lerp(handoff, smooth(tick / 2));
      if (pose.motion() == Motion.HOOK && side < 0)
        contact = contact.add(0, .34 * (1 - smooth(tick / 3)), 0);
      float release = side * angle < 0 ? opening : 0;
      if (vault && side > 0) release = 1;
      Vec3 free =
          pose.feet()
              .add(
                  new Vec3(side * (.58 + .08 * over), .86 + .1 * over, -.09 + .23 * over)
                      .yRot(-yaw * Mth.DEG_TO_RAD));
      contact = contact.lerp(free, release);
      float recovery = pulling ? smooth((tick - (side > 0 ? high - 3 : high - 2)) / 4) : 0;
      if (vault && side < 0) recovery = smooth((tick - 3) / 2.5);
      Vec3 settle =
          pose.feet()
              .add(
                  new Vec3(side * (.36 + .09 * over), .68 - .18 * over, .14 + .34 * over)
                      .yRot(-yaw * Mth.DEG_TO_RAD));
      hands[side > 0 ? 0 : 1] = contact.lerp(settle, joined ? finish : recovery);
    }
    return new LedgeAnimation(
        pulling ? handPress(tick, high) : 0,
        pose.feet(),
        yaw,
        head,
        lean,
        roll,
        crouch,
        balance.hips(),
        leftLeg,
        rightLeg,
        swing,
        hands[0],
        hands[1],
        false,
        pose.motion() == Motion.HOOK);
  }
}
