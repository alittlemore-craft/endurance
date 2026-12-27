package io.github.alittlemorecraft.endurance.rope;

import static io.github.alittlemorecraft.endurance.rope.RiderState.Mode.*;

import java.util.List;
import java.util.function.DoubleFunction;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

final class RiderStateTest {
  private RiderStateTest() {}

  static void verify() {
    var rider = new RiderState();
    if (Trolley.wear(5, 5) != 0
        || Trolley.wear(2, 18) != 1
        || Trolley.wear(10, 3) + Trolley.wear(3, 12) != 1)
      throw new AssertionError("Distance wear");
    pickStrokes();
    pickTurns();
    riderFrames();
    handOverHand();
    verticalCadence();
    verticalStopContact();
    lateralReach();
    lateralStops();
    knotStop();
    posedTether();
    trolleyClearance();
    wrenchClearance();
    wrenchSwing();
    for (int order : new int[] {-1, 1}) {
      shallowSlope(rider, order);
      var line = new RopeLine(new java.util.UUID(0, 71));
      for (int i = 0; i <= 24; i++) {
        Vec3 point = new Vec3(0, -.5 * i * order, 0);
        line.add(point, point);
      }
      line.stoppers.put(12, RopeLine.Stopper.COPPER);
      rider.reset(TROLLEY);
      double index = order == 1 ? 0 : 24;
      for (int i = 0; i < 50 && !rider.stopped; i++)
        index = Trolley.advance(rider, line, index, 0, Vec3.ZERO, 0);
      if (index != 12 || !rider.stopped || Trolley.sign(line, 12, -1) != order)
        throw new AssertionError("Missed stopper on steep descent");
      line.stoppers.clear();
      rider.resolve(true, true, false, false);
      for (int i = 0; i < 50; i++) index = Trolley.advance(rider, line, index, 0, Vec3.ZERO, 0);
      if (index != (order == 1 ? 24 : 0)) throw new AssertionError("Missed intact end");
      rider.resolve(false, true, false, false);
      if (rider.mode != FALL) throw new AssertionError("Retained free end without stamina");
    }
    for (var mode : new RiderState.Mode[] {HAND, TROLLEY, WRENCH, PICKS}) {
      for (boolean tether : new boolean[] {true, false}) {
        rider.reset(mode);
        rider.speed = .3;
        rider.resolve(false, true, tether, false);
        if (rider.mode != (tether ? TETHER : FALL) || rider.exhaustionHang != tether)
          throw new AssertionError("Exhaustion retained a grip " + mode);
        if (tether) {
          rider.resolve(true, true, true, false);
          if (rider.mode != TETHER || !rider.exhaustionHang)
            throw new AssertionError("Recovery unloaded the tether");
          rider.resolve(true, true, false, false);
          if (rider.mode != FALL) throw new AssertionError("Broken tether held rider");
        }
        rider.reset(mode);
        rider.resolve(true, false, tether, false);
        if (rider.mode != (tether ? TETHER : FALL) || rider.exhaustionHang)
          throw new AssertionError("Tool break forced regrip or exhaustion wear");
      }
    }
    rider.reset(TROLLEY);
    rider.resolve(false, true, false, true);
    if (!rider.stopped || !rider.waitForNeutral || rider.mode != TROLLEY)
      throw new AssertionError("Stopper lost its supporting role");
    rider.resolve(false, true, false, false);
    if (rider.mode != FALL) throw new AssertionError("Removed stopper held rider");
    rider.reset(TROLLEY);
    rider.resolve(false, true, false, true);
    RopeControl.receive(rider, 0, false);
    RopeControl.passage(rider, 0, true);
    RopeControl.receive(rider, RopeNetwork.OUT, true);
    if (RopeControl.passage(rider, RopeNetwork.OUT, true) != 0 || rider.crossing != 0)
      throw new AssertionError("Stale crossing");
    RopeControl.receive(rider, 0, true);
    RopeControl.passage(rider, 0, true);
    for (int i = 1; i < RiderState.CROSS; i++)
      if (RopeControl.passage(rider, RopeNetwork.IN, true) != 0)
        throw new AssertionError("Early crossing");
    if (RopeControl.passage(rider, RopeNetwork.IN, true) != 1)
      throw new AssertionError("Missing crossing");
    rider.reset(TROLLEY);
    for (int key : new int[] {RopeNetwork.HOLD_USE, RopeNetwork.HOLD_JUMP}) {
      for (int i = 1; i < RiderState.HOLD; i++)
        if (RopeControl.release(rider, key)) throw new AssertionError("Early release");
      if (RopeControl.release(rider, 0) || rider.releasing != 0)
        throw new AssertionError("Cancelled release");
    }
    for (int i = 1; i <= RiderState.HOLD; i++)
      if (RopeControl.release(rider, RopeNetwork.HOLD_JUMP) != (i == RiderState.HOLD))
        throw new AssertionError("Timed jump release");
    rider.reset(WRENCH);
    rider.resolve(false, true, false, true);
    if (rider.mode != FALL) throw new AssertionError("Wrench arrested fall");
    Vec3 up = new Vec3(0, 1, 0);
    if (RiderState.direction(RopeNetwork.FORWARD, up, up, 0) != 1
        || RiderState.direction(RopeNetwork.BACK, up, up.reverse(), 0) != 1
        || RiderState.direction(RopeNetwork.LEFT, up, up, 60) != 0
        || RiderState.direction(RopeNetwork.FORWARD, up, new Vec3(0, 0, 1), 0) != 0)
      throw new AssertionError("Vertical controls");
    rider.reset(TROLLEY);
    rider.speed = .2;
    for (int i = 0; i < 12; i++) rider.accelerate(.5, 1);
    if (rider.speed != 0 || !rider.braking) throw new AssertionError("Rollback brake");
    rider.accelerate(.5, 0);
    if (rider.speed >= 0 || rider.braking) throw new AssertionError("Automatic brake");
  }

  private static void shallowSlope(RiderState rider, int order) {
    rider.reset(TROLLEY);
    rider.speed = .2 * order;
    for (int i = 0; i < 20; i++) {
      double before = rider.speed * order;
      rider.accelerate(-.03 * order, 0);
      if (rider.speed * order <= before) throw new AssertionError("Slowing on a shallow descent");
    }
    double downhill = rider.speed * order;
    rider.accelerate(0, 0);
    double bottom = rider.speed * order;
    rider.accelerate(.03 * order, 0);
    double uphill = rider.speed * order;
    if (!(downhill > bottom && bottom > uphill && uphill > 0))
      throw new AssertionError("Coasting through a low point");
    for (int i = 0; i < 120; i++) rider.accelerate(.03 * order, 0);
    if (rider.speed * order >= 0 || rider.braking) throw new AssertionError("Shallow rollback");
  }

  private static void pickStrokes() {
    var start = new Vec3(0, 1.33, .28);
    for (Vec3 direction :
        new Vec3[] {
          new Vec3(0, 1, 0), new Vec3(0, -1, 0), new Vec3(1, 0, 0), new Vec3(-1, 1, 0).normalize()
        }) {
      var stroke = PickStroke.mount(Direction.NORTH, start, .6);
      Vec3 at = start;
      double peak = 0;
      for (int i = 0; i < 10; ++i) {
        peak = Math.max(peak, stroke.pace());
        var step = direction.scale(stroke.pace());
        at = at.add(step);
        var next = stroke.advance(at, .6, step);
        boolean loadLeft = i < 5;
        if (!(loadLeft ? next.left().equals(stroke.left()) : next.right().equals(stroke.right())))
          throw new AssertionError("The loaded pick slipped on " + direction);
        if (next.strike() != ((i + 1) % 5 == 0)
            || next.strike() && Math.abs(next.left().z - next.right().z) > 1e-8)
          throw new AssertionError("A pick struck before reaching the rock");
        if (next.left().x - next.right().x < .20)
          throw new AssertionError("Hands crossed during traverse at beat " + i);
        var idle = next.advance(at, .6, Vec3.ZERO);
        if (idle.left().x - idle.right().x < .20)
          throw new AssertionError("Hands crossed when stopping during traverse");
        if (idle.beat() != next.beat()) throw new AssertionError("Blocked stroke consumed a step");
        stroke = next;
      }
      if (peak < .14 || at.distanceTo(start.add(direction.scale(1.05))) > 1e-7)
        throw new AssertionError("Climbing lost its pulse or average speed");
    }
    var stroke = PickStroke.mount(Direction.NORTH, start, .6);
    var frame = new RopeAnimation.Frame(Vec3.ZERO, 0, stroke.left(), stroke.right(), 0);
    for (int side : new int[] {-1, 1}) {
      var pose =
          RopeAnimation.climb(
              frame, RopeAnimation.Motion.begin(0), 0, side * 120, side, false, 1, 1);
      if (side > 0
          ? !pose.left().equals(frame.left()) || pose.right().equals(frame.right())
          : !pose.right().equals(frame.right()) || pose.left().equals(frame.left()))
        throw new AssertionError("Look away released the supporting arm");
      var single =
          RopeAnimation.climb(
              frame, RopeAnimation.Motion.begin(0), 0, -side * 120, side, true, 1, 1);
      if (side > 0 ? !single.left().equals(frame.left()) : !single.right().equals(frame.right()))
        throw new AssertionError("Swapping to a piton released the offhand");
    }
    for (int side : new int[] {-1, 1}) {
      var arc = new RopeAnimation.Turn();
      arc.sample(90 * side, 0);
      if (arc.sample(180, 3) * side < 90)
        throw new AssertionError("A quarter turn to look back swapped the planted pick");
    }
    for (int side : new int[] {-1, 1}) {
      var arc = new RopeAnimation.Turn();
      arc.sample(175 * side, 0);
      double lastHeight = -.24;
      boolean tucked = false;
      for (int i = 1; i <= 120; ++i) {
        float angle = arc.sample(-110 * side, i / 10.);
        int arm = angle > 0 ? -1 : 1;
        var hand = RopeAnimation.pickView(Vec3.ZERO, 1.62, 0, 80, angle, -110 * side, arm, true);
        if (Math.abs(hand.y - lastHeight) > .06
            || RopeAnimation.pickView(Vec3.ZERO, 1.62, 0, 80, angle, -110 * side, -arm, false)
                != null)
          throw new AssertionError(
              "Looking past the wall exposed the support or snapped a free pick");
        if (hand.y < -1) tucked = true;
        lastHeight = hand.y;
      }
      if (!tucked || Math.abs(lastHeight + .24) > .01)
        throw new AssertionError("The pick never returned after changing hands");
    }
    var turn = new RopeAnimation.Turn();
    turn.sample(175, 0);
    if (turn.sample(-179, 1) < 170) throw new AssertionError("Turn flipped at the rear seam");
  }

  private static void pickTurns() {
    for (int side : new int[] {-1, 1}) {
      for (int pitch : new int[] {-75, -30, 0, 40, 85}) {
        var contact = new Vec3(.252 * side, 1.332, .282);
        Vec3 previous = null;
        for (int yaw = 0; yaw < 65; yaw++) {
          int look = yaw * side;
          var grip = RopeAnimation.pickView(contact, 1.62, look, pitch, look, look, side, false);
          if (grip == null || grip.z <= -.15)
            throw new AssertionError("Planted wrist disappeared at " + look + ", " + pitch);
          if (previous != null && grip.distanceTo(previous) > .14)
            throw new AssertionError("Planted wrist jumped at " + look + ", " + pitch);
          previous = grip;
        }
        // The hand pass adds .54 blocks to the wrist depth. The entire pick
        // must clear a widescreen view before the rear-facing pose takes over.
        if (previous.x * side < 1.25 * (.54 + previous.z) + .45)
          throw new AssertionError("The supporting pick vanished inside the viewport");
        var other = contact.multiply(-1, 1, 1);
        previous = null;
        for (int yaw = 90; yaw >= 0; yaw--) {
          int look = yaw * side;
          var grip = RopeAnimation.pickView(other, 1.62, look, pitch, look, look, -side, true);
          if (grip == null || previous != null && grip.distanceTo(previous) > .14)
            throw new AssertionError("The free hand snapped on return at " + look + ", " + pitch);
          previous = grip;
        }
      }
    }
  }

  private static void riderFrames() {
    var start = new RopeAnimation.Frame(Vec3.ZERO, 2, Vec3.ZERO, Vec3.ZERO, 9);
    Vec3 end = new Vec3(.6, 0, 0);
    var next = new RopeAnimation.Frame(end, 3.2, end, Vec3.ZERO, 0);
    var half = start.blend(next, .5);
    if (half.index() != 2.6
        || half.beat() != 9.5
        || !half.feet().equals(half.left())
        || !half.feet().equals(end.scale(.5))
        || !half.blend(start, 0).equals(half))
      throw new AssertionError("The rider, pick and rolling device were out of step");
    for (boolean reinforced : new boolean[] {true, false}) {
      var along = new Vec3(1, .3, .5).normalize();
      var a = TrolleyPose.at(end, along, reinforced);
      var b = TrolleyPose.at(end, along.reverse(), reinforced);
      if (a.handle().distanceTo(b.handle()) > 1e-6
          || a.handle().y >= end.y
          || Math.abs(a.handle().subtract(end).dot(along)) > 1e-6)
        throw new AssertionError("The hand moved off the crossbar on a reversed line");
      var contact = a.contacts(0);
      for (var palm : new Vec3[] {contact.left(), contact.right()}) {
        var local =
            palm.subtract(end)
                .toVector3f()
                .rotate(a.rotation().conjugate(new org.joml.Quaternionf()));
        float x = 16 * Math.abs(local.x);
        double y = 8 + 16 * (local.y - TrolleyPose.OFFSET);
        if (reinforced
            ? x < 1 || x > 1.57 || y < 7.42 || y > 7.9
            : x < .70 || x > 1.08 || y < 7.44 || y > 8.62)
          throw new AssertionError("Projected grip misses trolley metal");
      }
      for (int direction : new int[] {-1, 1}) {
        var trolley = TrolleyPose.at(end, new Vec3(direction, -.75, 0).normalize(), reinforced);
        for (int yaw : new int[] {-90, 90}) {
          var before = trolley.contacts(yaw - .1f);
          var after = trolley.contacts(yaw + .1f);
          if (before.left().distanceTo(after.left()) > .002
              || before.right().distanceTo(after.right()) > .002)
            throw new AssertionError("The wrists exchanged places when looking along the trolley");
        }
      }
      var hands = a.grips(0);
      if (hands.left().lerp(hands.right(), .5).distanceTo(a.handle()) > 1e-6
          || hands.left().x <= hands.right().x
          || hands.left().distanceTo(hands.right()) < .17
          || b.grips(0).left().distanceTo(hands.left()) > 1e-6)
        throw new AssertionError("The rider did not grip both ends of the crossbar");
    }
    for (int side : new int[] {-1, 1}) {
      for (var cable :
          new Vec3[] {new Vec3(0, 1, 0), new Vec3(1, -.4, .3).normalize(), new Vec3(0, 0, -1)}) {
        var tool = WrenchPose.at(end, cable);
        var shaft = new Vec3(new org.joml.Vector3f(0, 1, 0).rotate(tool.rotation()));
        if (shaft.distanceTo(new Vec3(0, 1, 0)) > 1e-6)
          throw new AssertionError("The wrench tilted away from vertical on " + cable);
        var handle =
            new Vec3(new org.joml.Vector3f(-1.65f / 16, -8.5f / 16, 0).rotate(tool.rotation()));
        var palm = side > 0 ? tool.grips(side).right() : tool.grips(side).left();
        if (palm.distanceTo(end.add(handle)) > 1e-6)
          throw new AssertionError("The wrench slipped out of the rider's main hand");
      }
    }
  }

  private static void lateralReach() {
    for (int sign : new int[] {-1, 1}) {
      double lastLeft = 0, lastRight = 0;
      for (int i = 0; i <= 720; i++) {
        var hands = RopeGrips.traverse(at -> new Vec3(sign * at * .5, 0, 0), i / 40., 18, 0, .6, 1);
        double left = hands.left().x;
        double right = hands.right().x;
        if (left - right < .12) throw new AssertionError("Wrists crossed on a horizontal span");
        if (i > 0
            && (Math.max(Math.abs(left - lastLeft), Math.abs(right - lastRight)) > .06
                || Math.min(Math.abs(left - lastLeft), Math.abs(right - lastRight)) > .002)) {
          throw new AssertionError("Side reach jumped or both hands slid");
        }
        lastLeft = left;
        lastRight = right;
      }
    }
  }

  private static void lateralStops() {
    for (int sign : new int[] {-1, 1}) {
      DoubleFunction<Vec3> line = at -> new Vec3(sign * .5 * at, 0, 0);
      DoubleFunction<Vec3> sag =
          at -> new Vec3(sign * .25 * at, .025 * (at - 9) * (at - 9), .35 * at);
      for (double index : new double[] {3.6, 4.32, 3.24, 3.96}) {
        for (double effort : new double[] {0, .001, .08, .34, .77, 1}) {
          for (var span : List.of(line, sag)) {
            for (int yaw : new int[] {0, 90}) {
              var before = RopeGrips.traverse(span, index - .001, 18, yaw, .6, effort);
              var after = RopeGrips.traverse(span, index + .001, 18, yaw, .6, effort);
              double left = before.left().distanceTo(after.left());
              double right = before.right().distanceTo(after.right());
              if (Math.max(left, right) > .01)
                throw new AssertionError(
                    "Wrist jumped " + Math.max(left, right) + " at " + index + " effort " + effort);
            }
          }
        }
        for (int direction : new int[] {-1, 1}) {
          double stop = index + direction * .01;
          var previous = RopeGrips.traverse(line, index, 18, 0, .6, 1);
          for (double effort : new double[] {1, .77, .54, .31, .08, 0, .34, .68, 1}) {
            var hands = RopeGrips.traverse(line, stop, 18, 0, .6, effort);
            double left = hands.left().distanceTo(previous.left());
            double right = hands.right().distanceTo(previous.right());
            if (Math.min(left, right) > 1e-6 || Math.max(left, right) > .07)
              throw new AssertionError("Loaded hand slid or free hand jumped during a stop");
            if (effort == 0
                && (hands.left().x - hands.right().x < .15
                    || hands.left().x - hands.right().x > .9
                    || hands.left().y != 0
                    || hands.right().y != 0
                    || hands.left().z != 0
                    || hands.right().z != 0))
              throw new AssertionError("Idle wrists did not settle apart on the strand");
            previous = hands;
          }
          var reverse = RopeGrips.traverse(line, index, 18, 0, .6, 1);
          if (reverse.left().distanceTo(previous.left()) > .03
              || reverse.right().distanceTo(previous.right()) > .03)
            throw new AssertionError("A hand jumped on reversing the traverse");
        }
      }
    }
  }

  private static void knotStop() {
    for (var mode : List.of(TROLLEY, WRENCH)) {
      for (int sign : new int[] {-1, 1}) {
        var line = new RopeLine(new java.util.UUID(0, 91));
        for (int i = 0; i <= 20; i++) {
          Vec3 point = new Vec3(.4 * i, -.3 * i * sign, -.075);
          line.add(point, point);
        }
        int end = sign > 0 ? 20 : 0;
        Vec3 pin = line.at(end);
        line.supports.put(
            end,
            new RopeLine.Support(
                net.minecraft.core.BlockPos.containing(pin.x, pin.y, 0),
                Direction.NORTH,
                RopeLine.Kind.KNOT,
                pin));
        var rider = new RiderState();
        rider.reset(mode);
        double index = 10;
        for (int i = 0; i < 50; i++) index = Trolley.advance(rider, line, index, 0, Vec3.ZERO, 0);
        double gap = pin.distanceTo(line.at(index));
        if (!rider.atFitting || rider.speed != 0 || gap < .7 || gap > 1)
          throw new AssertionError("Riding tool overlaps the knot or stops away from it");
      }
    }
  }

  private static void verticalStopContact() {
    for (int direction : new int[] {-1, 1}) {
      DoubleFunction<Vec3> line = at -> new Vec3(0, direction * at * .5, 0);
      for (int frame = 0; frame < 48; frame++) {
        double index = 24 + frame / 16.;
        for (int yaw : new int[] {-92, 0, 68, 180}) {
          for (int step = 0; step <= 20; step++) {
            var grips = RopeGrips.traverse(line, index, 60, yaw, .6, step / 20., true);
            double offset =
                Math.min(grips.left().horizontalDistance(), grips.right().horizontalDistance());
            if (offset > .04)
              throw new AssertionError(
                  "Both grip targets left the vertical strand during a stop: " + offset);
          }
        }
      }
    }
  }

  private static void verticalCadence() {
    DoubleFunction<Vec3> line = at -> new Vec3(0, at * .5, 0);
    for (int sign : new int[] {-1, 1}) {
      int changes = 0;
      var previous = RopeGrips.traverse(line, 24, 60, 0, .6, 1, true);
      double height = previous.left().y - previous.right().y;
      for (int frame = 1; frame <= 60; frame++) {
        double at = 24 + sign * .26 * frame / 3;
        var grips = RopeGrips.traverse(line, at, 60, 0, .6, 1, true);
        double next = grips.left().y - grips.right().y;
        if ((next > 0) != (height > 0)) changes++;
        if (Math.min(
                grips.left().distanceTo(previous.left()),
                grips.right().distanceTo(previous.right()))
            > .025)
          throw new AssertionError("Both wrists moved off the load during a vertical pull");
        height = next;
        previous = grips;
      }
      if (changes < 3 || changes > 5)
        throw new AssertionError("Unexpected number of hand changes in one second: " + changes);
    }
  }

  private static void handOverHand() {
    for (var axis : new Vec3[] {new Vec3(0, 1, 0), new Vec3(1, 0, 0), new Vec3(0, 0, -1)}) {
      DoubleFunction<Vec3> line = at -> axis.scale(.5 * at);
      for (int direction : new int[] {1, -1}) {
        var first = RopeGrips.traverse(line, 3.24 - .72 * direction, 18, 0, .6, 1);
        var next = RopeGrips.traverse(line, 3.24, 18, 0, .6, 1);
        var last = RopeGrips.traverse(line, 3.24 + .72 * direction, 18, 0, .6, 1);
        var lower = direction > 0 ? first : last;
        var upper = direction > 0 ? last : first;
        if (lower.left().distanceTo(next.left()) > 1e-6
            || next.right().distanceTo(upper.right()) > 1e-6
            || next.right().subtract(lower.right()).dot(axis) < .65
            || upper.left().subtract(next.left()).dot(axis) < .65)
          throw new AssertionError("Loaded hand slipped or the other wrist failed to pass it");
      }
      for (double effort : new double[] {.34, .68, .96}) {
        var before = RopeGrips.traverse(line, 3.6 - .001, 18, 0, .6, effort);
        var after = RopeGrips.traverse(line, 3.6 + .001, 18, 0, .6, effort);
        if (before.left().distanceTo(after.left()) + before.right().distanceTo(after.right()) > .03)
          throw new AssertionError("Wrist jumped across a half stroke while accelerating");
      }
      for (double i : new double[] {0, 3.6, 4.32, 7.3, 18}) {
        var idle = RopeGrips.traverse(line, i, 18, 0, .6, 0);
        if (idle.left().distanceTo(idle.right()) < .3
            || idle.left().cross(axis).length() > 1e-6
            || idle.right().cross(axis).length() > 1e-6)
          throw new AssertionError("An idle hand left the strand");
      }
    }
  }

  private static void wrenchSwing() {
    var swing = RopeAnimation.Swing.STILL;
    for (int i = 0; i <= 84; i++) {
      var before = swing;
      swing = swing.advance(i < 30 ? .21 : 0);
      if (Math.abs(swing.sample(0) - before.sample(1)) > 1e-6
          || Math.abs(swing.angle()) > .115
          || i == 2 && swing.angle() < .04
          || i == 32 && swing.angle() > -.04
          || i == 84 && Math.abs(swing.angle()) > .0001)
        throw new AssertionError("Wrench response to load at tick " + i);
      for (int side : new int[] {-1, 1}) {
        Vec3 axis = new Vec3(.75, -.2, -.64);
        var pose = WrenchPose.at(Vec3.ZERO, axis, side * swing.sample(.5));
        Vec3 jaw = new Vec3(new org.joml.Vector3f(0, 0, 1).rotate(pose.rotation()));
        if (jaw.distanceTo(WrenchPose.through(axis)) > 1e-6)
          throw new AssertionError("Jaws rolled off the strand");
      }
    }
  }

  private static void wrenchClearance() {
    for (var tangent :
        List.of(
            new Vec3(.8, -.6, 0), new Vec3(.28, -.96, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1))) {
      for (int yaw = 0; yaw < 360; yaw += 5) {
        var pin = RiderState.suspension(WRENCH, tangent, .6, 1.8, yaw);
        var wrench = WrenchPose.at(pin, tangent);
        if (pin.y < 2.2 || wrench.handle().y < 1.68)
          throw new AssertionError("The wrench dropped in front of the rider's face on " + tangent);
        for (int side : new int[] {1, -1}) {
          var pose =
              RopeAnimation.hanging(
                  WRENCH, pin, wrench.grips(side), yaw, side, 1, 1, Vec3.ZERO, 0, 0, 0);
          var hand = wrench.handle().subtract(pose.feet()).yRot((float) Math.toRadians(yaw));
          if (hand.x * side > -.24 || hand.z < .32)
            throw new AssertionError("The rider did not move under the loaded shoulder");
          // Vanilla shoulder and sleeve, including the player's render scale.
          var shoulder = new Vec3(-side * 5 / 16., 22 / 16. - .04, -1 / 16.).scale(.9375);
          double reach = hand.distanceTo(shoulder);
          if (reach < .44 || reach > .64)
            throw new AssertionError(
                "Unreachable wrench at yaw " + yaw + " on " + tangent + ": " + reach);
        }
      }
    }
  }

  private static void trolleyClearance() {
    for (int side : new int[] {-1, 1}) {
      for (int yaw = 0; yaw < 360; yaw += 5) {
        for (var mode : new RiderState.Mode[] {HAND, TROLLEY, WRENCH}) {
          for (var axis : new Vec3[] {new Vec3(0, 1, 0), new Vec3(0, 0, 1), new Vec3(1, 0, 0)}) {
            var cable = RiderState.suspension(mode, axis, .6, 1.8, yaw);
            double angle = Math.toRadians(yaw);
            var local =
                new Vec3(
                    cable.x * Math.cos(angle) + cable.z * Math.sin(angle),
                    cable.y,
                    cable.z * Math.cos(angle) - cable.x * Math.sin(angle));
            if (Math.abs(local.x) > 1.e-5 || local.z <= 0)
              throw new AssertionError("Suspended body is offset to one side");
            if (axis.y == 0 && cable.y < 1.85 || axis.y != 0 && cable.horizontalDistance() < .45)
              throw new AssertionError("Cable crosses head during turn");
            if (cable.horizontalDistance() > .75) throw new AssertionError("Unreachable line");
          }
        }
        for (int pitch = -90; pitch <= 90; pitch += 5) {
          for (int angle : new int[] {70, 90, 135, 179, 180}) {
            var hand = new Vec3(.22 * side, 1.33, .3);
            if (RopeAnimation.pickView(
                    hand, 1.62, angle * side, pitch, angle * side, angle * side, side, false)
                != null) throw new AssertionError("Supporting wrist travelled through the view");
            var loose =
                RopeAnimation.pickView(
                    hand, 1.62, angle * side, pitch, angle * side, angle * side, -side, true);
            if (loose.z < .2 || loose.x * side > -.2)
              throw new AssertionError("Free wrist inverted");
          }
        }
      }
    }
  }

  private static void waistClearance(TetherBelt rest, Vec3 hip, TetherBelt fitted) {
    double width = rest.width();
    if (fitted.waist().distanceTo(rest.waist()) > width * .16
        || fitted.frontEdge().distanceTo(rest.frontEdge()) > width * .2)
      throw new AssertionError("The buckle or the back of the belt climbed above the waist");
    double height = fitted.waist().subtract(hip).dot(fitted.up());
    double depth = fitted.frontEdge().subtract(hip).dot(fitted.front());
    if (height < width * .11 * 1.22 && depth < width * .065)
      throw new AssertionError("The buckle rim or waistband entered the thighs");
  }

  private static void posedTether() {
    var camera = new Vec3(12, 8, -2);
    var upright = TetherBelt.posed(new Matrix4f(), camera);
    var crouch = TetherBelt.posed(new Matrix4f().translate(0, 3.2f / 16, 0).rotateX(.5f), camera);
    var leg = new Matrix4f().translate(1.9f / 16, 12.2f / 16, 4f / 16);
    var hip = TetherBelt.leg(leg, camera, 0, 0, -2.25f);
    var clear = crouch.clearHips(hip, hip);
    waistClearance(crouch, hip, clear);
    // Crouch with a lowered animated torso, measured from the rendered waist.
    var low =
        new TetherBelt(
            new Vec3(0, .537, -.146),
            new Vec3(1, 0, 0),
            new Vec3(0, .945, .327).normalize(),
            new Vec3(0, -.327, .945).normalize(),
            .5625);
    var thigh = new Vec3(.11, .72, .12);
    var raised = low.clearHips(thigh, thigh.multiply(-1, 1, 1));
    waistClearance(low, thigh, raised);
    for (int side : new int[] {-1, 1}) {
      var pin = upright.waist().add(.36 * side, -1, -.38);
      for (double offset : new double[] {-.21, 0, .21}) {
        var path = upright.clip(side).lerp(pin.add(offset, 0, 0), .7);
        var wrist = upright.outsideArm(path, pin, side);
        if ((wrist.x - pin.x) * side < .22) throw new AssertionError("Rider strap entered forearm");
      }
    }
    for (float angle : new float[] {.5f, 1.57f, -1.4f}) {
      var matrix = new Matrix4f().translate(1, -.36f, 3).rotateY(.9f).rotateX(angle).scale(.83f);
      var posed = TetherBelt.posed(matrix, camera);
      for (int side : new int[] {-1, 1}) {
        var expected = matrix.transformPosition(upright.clip(side).subtract(camera).toVector3f());
        if (posed.clip(side).distanceTo(camera.add(new Vec3(expected))) > 1e-6)
          throw new AssertionError("Clip left the torso at " + angle);
      }
    }
  }
}
