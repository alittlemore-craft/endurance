package io.github.alittlemorecraft.endurance.ledge;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class LedgeTest {
  private LedgeTest() {}

  public static void main(String[] args) throws java.io.IOException {
    helperReach();
    climbReach();
    narrowHands();
    batchedInput();
    hintLimit();
    deliberateReach();
    lowSteps();
    ladderCorners();
    catchModes();
    routeTiming();
    narrowSupport();
    alternatingGrip();
    hangingBalance();
    scaledContact();
    continuousPress();
    contactAndRelease();
    rescueBeforeFall();
    relativeVelocity();
    for (double radius : new double[] {.22, .325, .36, .45}) {
      corners(radius);
      rail(radius);
    }
  }

  private static void narrowHands() {
    var north = new Vec3(.5, 1, .375);
    var inward = new Vec3(0, 0, 1);
    var post =
        new RailGrip(
            LedgeFrame.TERRAIN,
            north,
            inward,
            BlockPos.ZERO,
            List.of(new AABB(.375, 0, .375, .625, 1, .625)),
            true);
    var bar =
        new RailGrip(
            LedgeFrame.TERRAIN,
            north,
            inward,
            BlockPos.ZERO,
            List.of(new AABB(0, 0, .375, 1, 1, .625)),
            true);
    var wall =
        new RailGrip(
            LedgeFrame.TERRAIN,
            north,
            inward,
            BlockPos.ZERO,
            List.of(new AABB(0, 0, .3125, 1, .875, .6875)),
            false);
    for (int side : new int[] {-1, 1}) {
      var palm = post.palm(side * .30, 0, .04, 1);
      expect(palm.x == .5 + side * .125 && palm.y == 1);
      palm = bar.palm(side * .30, 0, .04, 1);
      expect(palm.y == .9375 && palm.z == .4375);
      expect(wall.palm(side * .30, 0, .04, 1).y == .875);
    }
  }

  private static void climbReach() {
    for (int side : new int[] {-1, 1}) {
      for (double pitch : new double[] {-20, 0, 30, 65}) {
        for (int frame = 0; frame <= 104; frame++) {
          float tick = frame / 8F;
          Vec3 contact =
              new Vec3(side * .3, .14 - Math.min(8, tick) * .215, -.4)
                  .xRot((float) Math.toRadians(-pitch));
          if (contact.z >= -.025) continue;
          var arm = LedgePlayerPose.climb(contact, side, LedgeAnimation.handPress(tick, 8));
          expect(Math.abs(arm.reach().length() - LedgePlayerPose.CLIMB_SCALE * 11 / 16) < 1.e-6);
          expect(arm.shoulder().y < arm.shoulder().z * Math.tan(Math.toRadians(35)));
        }
      }
    }
  }

  private static void catchModes() {
    var hold = new GripControls.Reach();
    for (int sample = 1; sample <= 4; sample++)
      expect(hold.sample(GripControls.Mode.HOLD, true, false, false) == (sample == 4));
    var press = new GripControls.Reach();
    for (int sample = 0; sample < 12; sample++)
      expect(!press.sample(GripControls.Mode.PRESS, true, sample == 0, false));
    expect(!press.sample(GripControls.Mode.PRESS, false, false, false));
    expect(press.sample(GripControls.Mode.PRESS, true, false, false));
    expect(press.sample(GripControls.Mode.PRESS, true, false, true));
    expect(!press.sample(GripControls.Mode.PRESS, true, true, false));
    expect(!press.sample(GripControls.Mode.PRESS, true, false, false));
    var split = new GripControls(false, false);
    split.recordInput(true, false, true, false);
    split.recordInput(false, false, true, false);
    expect(split.update(false, false, true, false) == GripControls.Action.HANG);
    split.recordInput(true, false, true, false);
    for (int tick = 2; tick <= 20; tick++)
      expect(split.update(true, false, true, false) == GripControls.Action.HANG);
    expect(split.update(true, false, true, false) == GripControls.Action.PULL);
    split.recordInput(false, false, true, true);
    expect(split.update(false, false, true, false) == GripControls.Action.LEAP);
    expect(split.update(false, false, true, false) == GripControls.Action.HANG);
  }

  private static void routeTiming() {
    var broad = LedgeSpace.Timing.forRoute(false, 0, .025);
    var tall = LedgeSpace.Timing.forRoute(false, 0, 2.525);
    var single = LedgeSpace.Timing.forRoute(false, 1, 1.525);
    var eased = broad.solo(0, false);
    expect(broad.duration() == 13 && eased.duration() == 28);
    expect(eased.progress(18) == .5 && eased.progress(28) == 1);
    expect(eased.phase(1) > 0 && eased.phase(9) < 5);
    for (int tick = 1; tick <= 28; tick++) {
      double speed = eased.phase(tick) - eased.phase(tick - 1);
      expect(speed > 0 && speed <= 1);
      if (tick > 18) expect(speed == 1);
    }
    expect(Math.abs(broad.cost(5) * 18 - 91) < 1.e-6);
    expect(tall.duration() == 22 && tall.solo(0, true).duration() == 33);
    expect(LedgeSpace.Timing.forRoute(true, 0, 1.525).duration() == 15);
    expect(single.solo(1, true).rise() == single.rise() + 4);
    expect(
        single.solo(1, true).cross() == single.cross()
            && single.solo(1, true).descent() == single.descent());
    for (var timing : List.of(broad, tall, single)) {
      var solo = timing.solo(timing == single ? 1 : 0, timing != broad);
      expect(Math.abs(solo.cost(0) * solo.duration() - 7 * timing.duration()) < 1.e-6);
      expect(solo.animationTick(solo.rise() + solo.windup(), false) == 8);
      expect(solo.animationTick(solo.rise() + solo.windup() + solo.cross(), false) == 13);
    }
  }

  private static void narrowSupport() {
    var base = new AABB(0, -1, 0, 1, 0, 1);
    var lower = base.move(0, -1, -1);
    for (double width : new double[] {.6, .648, .498, .564}) {
      double half = width / 2;
      for (double face : new double[] {.25, .3125, .375}) {
        var wall = new AABB(0, 0, face, 1, 1.5, 1 - face);
        var edge = new LedgePath(wall, Direction.NORTH, new Vec3(.5, 0, face - half - .025));
        expect(edge.lowRail(List.of(wall, base), half));
        expect(edge.lowRail(List.of(wall, base, lower), half));
        expect(!edge.lowRail(List.of(wall, lower), half));
        expect(!edge.lowRail(List.of(wall, base.move(0, 0, 1)), half));
      }
    }
  }

  private static void batchedInput() {
    var grip = new GripControls(true, false);
    grip.recordInput(false, false, false, false);
    expect(grip.update(false, false, true, false) == GripControls.Action.HANG);
    grip.recordInput(true, false, false, false);
    grip.recordInput(false, false, false, false);
    expect(grip.update(false, false, true, false) == GripControls.Action.LEAP);
    expect(grip.update(false, false, true, false) == GripControls.Action.HANG);
    for (int i = 0; i < 12; i++) grip.recordInput(true, false, false, false);
    expect(grip.update(true, false, true, false) == GripControls.Action.HANG);
    grip.recordInput(false, true, false, false);
    expect(grip.update(false, false, true, false) == GripControls.Action.DROP);
  }

  private static void helperReach() {
    for (int side : new int[] {-1, 1}) {
      for (double y : new double[] {-.32, 0, .12, .45}) {
        var target = new Vec3(-.15 * side, y, -.7);
        var arm = LedgePlayerPose.offer(target, side);
        expect(Math.abs(arm.reach().length() - .86 * 11 / 16) < 1e-6);
        expect(arm.shoulder().y + .20 < arm.shoulder().z * Math.tan(Math.toRadians(35)));
        var tip = new org.joml.Vector3f(arm.shoulder()).add(arm.reach());
        expect(Math.abs(tip.y / tip.z - target.y / target.z) < 1e-5);
        var far = LedgePlayerPose.offer(target.scale(3), side);
        expect(arm.reach().distance(far.reach()) < 1e-5);
      }
    }
  }

  private static void hintLimit() throws java.io.IOException {
    var dir = java.nio.file.Files.createTempDirectory("endurance-hints");
    var first = java.util.UUID.randomUUID();
    var other = java.util.UUID.randomUUID();
    try {
      var hints = new GripHints(dir);
      for (int i = 0; i < 3; i++) expect(hints.show(first));
      hints = new GripHints(dir);
      expect(hints.show(first) && hints.show(first) && !hints.show(first));
      expect(hints.show(other) && !hints.show(first));
    } finally {
      java.nio.file.Files.deleteIfExists(dir.resolve(first + ".txt"));
      java.nio.file.Files.deleteIfExists(dir.resolve(other + ".txt"));
      java.nio.file.Files.delete(dir);
    }
  }

  private static void scaledContact() {
    for (boolean slim : new boolean[] {false, true}) {
      var root =
          LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64)
              .bakeRoot();
      var model = new PlayerModel<>(root, slim);
      for (float[] size : new float[][] {{1, 1}, {.83F, .65F}, {1.08F, .83F}, {.94F, 1.06F}}) {
        float width = size[0], height = size[1];
        var scale = new Vec3(width, height, width).scale(.9375);
        double lip = height * 1.8 * .96;
        var left = new Vec3(.30, lip + .036, width * .30 + .065);
        var right = new Vec3(-left.x, left.y, left.z);
        for (double travel : new double[] {-.19, 0, .19}) {
          var balance = LedgeAnimation.balance(0, travel, 1, 1);
          var pose =
              new LedgeAnimation(
                  0,
                  Vec3.ZERO,
                  0,
                  0,
                  .09F,
                  balance.roll(),
                  0,
                  balance.hips(),
                  balance.legs(),
                  -balance.legs(),
                  0,
                  left,
                  right,
                  false,
                  false);
          var restore = LedgePlayerPose.apply(model, pose, scale);
          expect(Math.abs((model.leftLeg.x + model.rightLeg.x) / 2 - balance.hips()) < .001);
          expect(model.leftLeg.xRot == -model.rightLeg.xRot);
          expect(model.leftPants.x == model.leftLeg.x && model.jacket.x == model.body.x);
          for (var arm : List.of(model.leftArm, model.rightArm)) {
            var matrices = new PoseStack();
            matrices.scale((float) scale.x, (float) -scale.y, (float) -scale.z);
            matrices.translate(0, -1.501, 0);
            arm.translateAndRotate(matrices);
            var palm =
                new Vec3(
                    matrices
                        .last()
                        .pose()
                        .transformPosition(0, 10F / 16, 0, new org.joml.Vector3f()));
            expect(palm.distanceTo(arm == model.leftArm ? left : right) < .02);
          }
          restore.run();
          expect(model.leftArm.yScale == 1 && model.rightArm.yScale == 1);
        }
      }
    }
  }

  private static void continuousPress() {
    for (int high : new int[] {5, 8}) {
      float last = 0;
      for (int frame = 0; frame <= (high + 5) * 8; frame++) {
        float tick = frame / 8F;
        float push = LedgeAnimation.handPress(tick, high);
        expect(tick <= high ? push >= last : push <= last);
        last = push;
      }
      expect(last == 0 && LedgeAnimation.handPress(high, high) == 1);
    }
  }

  private static void hangingBalance() {
    var rest = LedgeAnimation.balance(0, 0, 0, 1);
    var reverse = LedgeAnimation.balance(28, 0, 0, 1);
    expect(rest.legs() > 0 && reverse.legs() < 0);
    expect(Math.abs(reverse.breath() - rest.breath()) > .5);
    for (double distance : new double[] {-.57, -.19, .19, .57}) {
      int planted = LedgeAnimation.step(distance, 1).rise() == 0 ? 1 : -1;
      var moving = LedgeAnimation.balance(0, distance, 1, 1);
      expect(planted * moving.hips() > 1);
      expect(planted * (moving.hips() + 12 * Math.sin(moving.roll())) > 0);
      expect(moving.equals(LedgeAnimation.balance(28, distance, 1, 1)));
      expect(LedgeAnimation.balance(28, distance, 1, 0).hips() == 0);
    }
  }

  private static void alternatingGrip() {
    for (int side : new int[] {1, -1}) {
      for (double start : new double[] {-.76, 0, .76}) {
        double planted = start + (side > 0 ? 0 : .38);
        var hand = LedgeAnimation.step(planted, side);
        var next = LedgeAnimation.step(planted + .19, side);
        expect(Math.abs(hand.shift() - next.shift() - .19) < 1.e-6);
        expect(Math.abs(next.rise()) < 1.e-6);
        expect(LedgeAnimation.step(planted + .19, -side).rise() > .15);
      }
    }
  }

  private static void ladderCorners() {
    var rock = new AABB(0, 0, 0, 1, 1, 1);
    for (var out : Direction.Plane.HORIZONTAL) {
      var along = LedgePath.vector(out.getClockWise());
      var normal = LedgePath.vector(out);
      var center = rock.getCenter().add(along).add(normal.scale(.40625));
      var half = new Vec3(.5 - Math.abs(normal.x) * .40625, .5, .5 - Math.abs(normal.z) * .40625);
      var rung = new AABB(center.subtract(half), center.add(half));
      var feet = new Vec3(.5, -.7, .5).add(normal.scale(.825)).add(along.scale(.55));
      var space =
          new LedgeSpace(
              null,
              LedgeFrame.TERRAIN,
              List.of(rock, rung, rung.move(0, 1, 0)),
              List.of(rock),
              .325,
              1.8);
      var edge = new LedgePath(rock, out, feet.subtract(along.scale(.1)));
      expect(space.exposed(edge));
      expect(!space.exposed(new LedgePath(rung, out, feet)));
      expect(edge.step(space.shapes(), 1, space.radius()).block().equals(rung));
      expect(edge.step(space.supports(), 1, space.radius()).block().equals(rock));
    }
  }

  private static void lowSteps() {
    double reach = 1.17 * .96;
    var floor = new AABB(0, -1, 0, 1, 0, 1);
    var rim = new AABB(1, 0, 0, 2, 1, 1);
    var start = new Vec3(.8, .42, .5);
    expect(!LedgePath.canCatch(List.of(floor, rim), start, .19, 1, reach, true, false, false));
    var falling = new Vec3(.8, .1, .5);
    expect(!LedgePath.canCatch(List.of(floor, rim), falling, .19, 1, reach, false, false, false));
    expect(
        !LedgePath.canCatch(
            List.of(floor.move(0, .5, 0)),
            start.add(0, .5, 0),
            .19,
            1.5,
            reach,
            true,
            false,
            false));
    expect(LedgePath.canCatch(List.of(rim), start, .19, 1, reach, true, false, false));
    expect(
        LedgePath.canCatch(List.of(floor.move(0, 0, 1)), start, .19, 1, reach, true, false, false));
    expect(LedgePath.canCatch(List.of(floor), falling, .19, 1, reach, false, false, true));
    expect(LedgePath.canCatch(List.of(floor), start, .19, 1.5, reach, true, true, false));
    expect(
        LedgePath.canCatch(List.of(floor), start.add(0, .4, 0), .19, 2, reach, true, false, false));
  }

  private static void deliberateReach() {
    var input = new GripControls.Reach();
    expect(!input.sample(GripControls.Mode.BOTH, true, true, false));
    expect(!input.sample(GripControls.Mode.BOTH, true, false, false));
    expect(!input.sample(GripControls.Mode.BOTH, false, false, false));
    expect(input.sample(GripControls.Mode.BOTH, true, false, false));
    expect(!input.sample(GripControls.Mode.BOTH, false, false, true));
    expect(input.sample(GripControls.Mode.BOTH, true, false, true));
    expect(!input.sample(GripControls.Mode.BOTH, false, true, false));
    expect(input.sample(GripControls.Mode.BOTH, true, false, false));
    expect(!input.sample(GripControls.Mode.BOTH, false, true, false));
    expect(!input.sample(GripControls.Mode.BOTH, true, true, false));
    expect(!input.sample(GripControls.Mode.BOTH, true, false, false));
    expect(!input.sample(GripControls.Mode.BOTH, true, false, false));
    expect(input.sample(GripControls.Mode.BOTH, true, false, false));
    double reach = 1.8 * .96;
    expect(LedgePath.reachable(2 - 1.001, reach, true, false));
    expect(!LedgePath.reachable(2 - 1.001, reach, false, false));
    expect(!LedgePath.reachable(3.5 - 1.001, reach, true, false));
    expect(!LedgePath.reachable(1.5 - 1.001, reach, true, false));
    expect(LedgePath.reachable(1.5 - 1.001, reach, true, true));
  }

  private static void contactAndRelease() {
    var buttons = new GripControls(true, true);
    expect(buttons.update(true, true, true, true) == GripControls.Action.HANG);
    expect(buttons.update(false, false, true, true) == GripControls.Action.HANG);
    expect(buttons.update(true, false, true, true) == GripControls.Action.HANG);
    expect(buttons.update(false, false, true, true) == GripControls.Action.LEAP);
    for (int tick = 0; tick < 4; tick++)
      expect(buttons.update(true, false, true, true) == GripControls.Action.HANG);
    expect(buttons.update(true, false, true, true) == GripControls.Action.PULL);
    expect(buttons.update(false, false, true, true) == GripControls.Action.HANG);
    expect(buttons.update(false, true, true, true) == GripControls.Action.DROP);
    var held = new GripControls(true, false);
    for (int tick = 0; tick < 10; tick++) {
      expect(held.update(true, false, true, false) == GripControls.Action.HANG);
      expect(held.readiness(false) == 0);
    }
    for (int tick = 0; tick < 10; tick++) {
      expect(held.update(true, false, true, false) == GripControls.Action.HANG);
      expect(held.readiness(false) == (tick + 1) / 10F);
    }
    expect(held.update(true, false, true, false) == GripControls.Action.PULL);
    var interrupted = new GripControls(false, false);
    for (int tick = 0; tick < 10; tick++)
      expect(interrupted.update(false, false, true, false) == GripControls.Action.HANG);
    for (int tick = 0; tick < 7; tick++)
      expect(interrupted.update(true, false, true, false) == GripControls.Action.HANG);
    expect(interrupted.readiness(false) == .7F);
    expect(interrupted.update(false, false, true, false) == GripControls.Action.HANG);
    expect(interrupted.readiness(false) == 0);
    var released = new GripControls(false, false);
    for (int tick = 0; tick < 7; tick++)
      expect(released.update(true, false, true, false) == GripControls.Action.HANG);
    expect(released.update(false, false, true, false) == GripControls.Action.HANG);
    expect(released.update(false, true, true, false) == GripControls.Action.DROP);
  }

  private static void rescueBeforeFall() {
    var buttons = new GripControls(false, false);
    for (int tick = 0; tick < 99; tick++) {
      expect(!buttons.losesGrip(false, false));
      expect(buttons.update(tick % 2 == 0, false, false, false) == GripControls.Action.HANG);
    }
    for (int tick = 0; tick < 12; tick++) expect(!buttons.losesGrip(false, true));
    expect(buttons.losesGrip(false, false));
  }

  private static void relativeVelocity() {
    Vec3 bow = new Vec3(1.1, 0, -.6);
    expect(LedgePath.safeApproach(bow.add(.2, -.35, 0), bow));
    expect(!LedgePath.safeApproach(bow, Vec3.ZERO));
    expect(!LedgePath.safeApproach(Vec3.ZERO, bow));
    expect(!LedgePath.safeApproach(new Vec3(0, -1.2, 0), Vec3.ZERO));
  }

  private static void corners(double r) {
    var wall = new AABB(0, 0, 0, 1, 1, 1);
    var start = new LedgePath(wall, Direction.NORTH, new Vec3(.5, -.7, -r));
    var outside = start;
    for (int i = 0; i < 15; i++) outside = outside.step(List.of(wall), 1, r);
    expect(outside.out() == Direction.EAST && Math.abs(outside.feet().x - 1 - r) < 1.e-6);
    var turn = new AABB(1, 0, -1, 2, 1, 0);
    var inside = start;
    for (int i = 0; i < 7; i++) inside = inside.step(List.of(wall, turn), 1, r);
    expect(inside.out() == Direction.WEST && Math.abs(inside.feet().x - 1 + r) < 1.e-6);
    var straight = start;
    var next = wall.move(1, 0, 0);
    for (int i = 0; i < 12; i++) straight = straight.step(List.of(wall, next), 1, r);
    expect(straight.block().equals(next) && straight.out() == Direction.NORTH);
  }

  private static void rail(double r) {
    var bar = new AABB(0, 0, 0, 1, 1.5, .25);
    var path = new LedgePath(bar, Direction.NORTH, new Vec3(.5, -.2, -r));
    expect(path.landing(List.of(bar), r, false) == null);
    var floor = new AABB(0, -1, 0, 1, 0, 1);
    var landing = path.landing(List.of(bar, floor), r, false);
    expect(landing != null && landing.z - r > .25 && landing.y == 0);
    var approach = floor.move(0, 0, -1);
    expect(!path.lowRail(List.of(bar, floor), r - .025));
    expect(path.lowRail(List.of(bar, floor, approach), r - .025));
    var jump = new LedgePath(bar, Direction.NORTH, new Vec3(.5, .76, -r));
    expect(jump.fit(List.of(bar, floor), r, 1.8, true).feet().y == .76);
    var upper = bar.move(0, 1, 0);
    var tall = new LedgePath(upper, Direction.NORTH, jump.feet());
    expect(!tall.lowRail(List.of(bar, upper, floor, approach), r - .025));
    var far = tall.landing(List.of(bar, upper, floor, approach), r, false);
    expect(far != null && far.y == 0);
    expect(tall.landing(List.of(bar, upper, approach), r, false) == null);
    var pathFloor = floor.move(0, -1. / 16, 0);
    expect(path.lowRail(List.of(bar, pathFloor.move(0, 0, -1)), r - .025));
    var lowered = tall.landing(List.of(bar, upper, pathFloor, pathFloor.move(0, 0, 1)), r, false);
    expect(lowered != null && lowered.y == pathFloor.maxY);
    expect(tall.landing(List.of(bar, upper, floor.move(0, -.5, 0)), r, false) == null);
    var high = new Vec3(.5, 2.525, -r);
    var route =
        new LedgeSpace.Route(
                high,
                new Vec3(.5, high.y, far.z),
                far,
                null,
                0,
                LedgeSpace.Timing.forRoute(false, 0, high.y - far.y))
            .solo(true);
    var last = tall.feet();
    for (int tick = 1; tick <= route.duration(); tick++) {
      var next = route.position(tall.feet(), tick);
      expect(last.distanceTo(next) <= .31);
      last = next;
    }
    expect(last.distanceTo(far) < 1.e-6);
    var wall = new AABB(0, 1, .3125, 1, 2.5, .6875);
    var post = new AABB(.25, 0, .25, .75, 1.5, .75);
    var stack = List.of(wall, post, floor, floor.move(0, 0, 1));
    var grip = new LedgePath(wall, Direction.NORTH, jump.feet()).fit(stack, r, 1.8, false);
    expect(grip.feet().z + r <= post.minZ + 1.e-6);
    var exit = grip.landing(stack, r, false);
    expect(exit != null && exit.z - r > post.maxZ && exit.y == 0);
    expect(grip.landing(List.of(wall, post, floor), r, true) == null);
    var pathExit = grip.landing(List.of(wall, post, floor, pathFloor.move(0, 0, 1)), r, true);
    expect(pathExit != null && pathExit.z >= 1 + r - 1.e-6 && pathExit.y == pathFloor.maxY);
  }

  private static void expect(boolean value) {
    if (!value) throw new AssertionError();
  }
}
