package io.github.alittlemorecraft.endurance.hook;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

public final class RopePathTest {
  private RopePathTest() {}

  public static void main(String[] args) {
    plateauKeepsBothEdgesUntilPathOpens();
    lateContactCanReachFromBeforeTheFallStep();
    floatingBlocksKeepTheOverheadRouteAsTheHeadDrops(0);
    floatingBlocksKeepTheOverheadRouteAsTheHeadDrops(0.6);
    straighteningMustClearTheOtherBlock();
    movingContactUpdatesItsWorldPoint();
    newObstructionCoversAnExistingContact();
    renderedGripClearsTheMovingEdgeBeforeTheEye();
    fullReachKeepsTangentialMomentum();
    backOverCanopyAfterCastingDown();
    obstructedTraceDoesNotPublishPartialBends();
    approachObscuredEdgeFromTheHead();
  }

  private static void approachObscuredEdgeFromTheHead() {
    var blocks = new TestGeometry(new AABB(1, -1, -1, 2, .2, 1));
    var obscured =
        new HookGeometry() {
          @Override
          public Hit trace(Level level, Vec3 from, Vec3 to, CollisionContext context) {
            var hit = blocks.trace(level, from, to, context);
            if (hit == null || hit.contact().world().x > 1.01) return hit;
            return new Hit(hit.block(), hit.contact(), hit.normal(), List.of());
          }

          @Override
          public boolean sweepBlocked(
              Level level, Vec3 from, Vec3 bend, Vec3 to, CollisionContext context) {
            return blocks.sweepBlocked(level, from, bend, to, context);
          }
        };
    var eye = Vec3.ZERO;
    var head = new Vec3(4, 0, 0);
    var path = new RopePath();
    require(
        path.trace(obscured, null, null, eye, head), "Lost a route visible from the other side");
    var points = path.points(head);
    require(
        points.size() == 3 && points.getFirst().x < 1 && points.get(1).x > 2,
        "Retain both edges in order from the player's side");
    Vec3 from = eye;
    for (Vec3 point : points) {
      require(!blocks.blocked(null, from, point, null), "Recovered route cuts through a block");
      from = point;
    }
  }

  private static void backOverCanopyAfterCastingDown() {
    var canopy =
        new TestGeometry(
            new AABB(-1, 0, -1, 0, 1, 1),
            new AABB(-2, 0, -1, -1, 1, 1),
            new AABB(-3, 0, -1, -2, 1, 1),
            new AABB(-4, 0, -1, -3, 1, 1));
    for (boolean falling : new boolean[] {false, true}) {
      var path = new RopePath();
      for (int tick = 0; tick <= 40; ++tick) {
        double retreat = Math.min(tick, 40 - tick) * .19;
        var eye = new Vec3(.15 - retreat, 2.62, .5);
        var head = new Vec3(.5, -4 - (falling ? tick * .1 : 0), .5);
        require(path.trace(canopy, null, null, eye, head), "Lost the head under a leaf canopy");
        var points = path.points(head);
        if (tick == 20) {
          require(points.size() == 2, "Expected one bend on the outer rim");
          require(points.getFirst().x > 0 && points.getFirst().y > 1, "Cut the leaf corner");
        }
        Vec3 from = eye;
        for (var point : points) {
          require(
              !canopy.covered(null, point) && !canopy.blocked(null, from, point, null),
              "Chain entered leaves");
          from = point;
        }
        if (tick == 40) require(points.size() == 1, "Canopy kept an obsolete bend");
      }
    }
  }

  private static void obstructedTraceDoesNotPublishPartialBends() {
    var blocks = new TestGeometry(new AABB(1, -1, -1, 2, .2, 1), new AABB(4, -1, -1, 5, .2, 1));
    var partial =
        new HookGeometry() {
          @Override
          public Hit trace(Level level, Vec3 from, Vec3 to, CollisionContext context) {
            var hit = blocks.trace(level, from, to, context);
            if (hit == null || hit.contact().world().x < 3) return hit;
            return new Hit(hit.block(), hit.contact(), hit.normal(), List.of());
          }
        };
    var eye = Vec3.ZERO;
    var head = new Vec3(6, 0, 0);
    var path = new RopePath();
    require(!path.trace(partial, null, null, eye, head), "An unknown contact has no visible edge");
    require(path.points(head).equals(List.of(head)), "A failed attempt retained provisional bends");
    require(path.trace(blocks, null, null, eye, head), "Cannot recover the same head");
  }

  private static void plateauKeepsBothEdgesUntilPathOpens() {
    var path = new RopePath();
    var plateau = new TestGeometry(new AABB(2, -4, -2, 5, 0, 2), new AABB(5, -4, -2, 8, 0, 2));
    Vec3 first = new Vec3(0, 0.8, 0);
    Vec3 far = new Vec3(10, 0.5, 0);
    require(path.trace(plateau, null, null, first, far), "Shot can clear the top of the plateau");
    require(path.points(far).size() == 1, "An open segment needs no bend");

    far = far.add(0, -1, 0);
    require(path.trace(plateau, null, null, first, far), "Head can fall along the far side");
    Vec3 near = first.add(0, -1.7, 0);
    require(path.trace(plateau, null, null, near, far), "Player can fall along the near side");
    List<Vec3> points = path.points(far);
    require(points.size() == 3, "Only the two exterior edges deflect the chain");
    require(points.get(0).x < 2 && points.get(1).x > 8, "Bends straddle the plateau");
    require(points.get(0).y > 0 && points.get(1).y > 0, "Chain stays on the side the shot crossed");
    require(
        Math.abs(points.get(0).z) < 0.05 && Math.abs(points.get(1).z) < 0.05,
        "Chain follows the side edges without veering towards a block corner");

    Vec3 last = path.fromHead(near);
    double prefix = RopePath.length(near, path.points(last));
    double radius = near.distanceTo(far) + 0.1 - prefix;
    Vec3 next = RopePath.constrain(far.add(0, -0.1, 0), last, radius);
    require(next.x < far.x, "Tension draws the head back toward its last bend");
    require(next.y < far.y, "Gravity still moves the head down while tension draws it back");

    require(
        path.trace(plateau, null, null, first, far.add(0, 1, 0)),
        "Chain remains valid after both ends rise");
    require(path.points(far.add(0, 1, 0)).size() == 1, "Bends leave the chain as it clears");
  }

  private static void lateContactCanReachFromBeforeTheFallStep() {
    var path = new RopePath();
    var plateau = new TestGeometry(new AABB(0, -4, -3, 5, 0, 4));
    Vec3 launch = new Vec3(-10.5, 3.5, 0.5);
    Vec3 beyond = new Vec3(5.227, 1, 0.5);
    Vec3 before = new Vec3(-10.5, -17.672, 0.5);
    Vec3 after = new Vec3(-10.5, -18.096, 0.5);
    Vec3 contact = new Vec3(5.025, -0.190, 0.5);
    double limit = 26.13;
    require(path.trace(plateau, null, null, launch, beyond), "Head clears the plateau");
    require(path.trace(plateau, null, null, after, contact), "Contact has a route over the edges");
    var points = path.points(contact);
    require(points.size() == 3, "Both plateau edges carry the chain");
    require(
        path.distance(after, contact) > limit, "The end-of-step fall puts contact out of reach");
    require(
        path.canReachFrom(plateau, null, null, before, contact, limit),
        "The catch was within reach earlier in the fall step");
    require(
        !path.canReachFrom(plateau, null, null, after, contact, limit),
        "An out-of-range throw still cannot catch");
    require(
        points.equals(path.points(contact)),
        "Checking the earlier position preserves the live route");
  }

  private static void floatingBlocksKeepTheOverheadRouteAsTheHeadDrops(double lateralOffset) {
    var path = new RopePath();
    var near = new AABB(2, -1, -0.5, 3, 0, 0.5);
    var far = new AABB(4, -1, -0.5, 5, 0, 0.5);
    var geometry = new TestGeometry(near, far);
    Vec3 eye = Vec3.ZERO;
    Vec3 head = new Vec3(6, 0.8, lateralOffset);
    require(path.trace(geometry, null, null, eye, head), "The throw clears both floating blocks");
    for (int step = 1; step <= 44; step++) {
      head = new Vec3(6, 0.8 - step * 0.1, lateralOffset);
      require(
          path.trace(geometry, null, null, eye, head), "The falling head retains a valid route");
    }
    var points = path.points(head);
    require(points.size() >= 2, "Chain cannot jump to the clear shortcut underneath the blocks");
    require(points.getFirst().y > 0, "Tension remains on the top edges crossed by the shot");
    Vec3 previous = eye;
    for (Vec3 point : points) {
      require(
          geometry.trace(null, previous, point, null) == null,
          "Each routed segment clears the blocks");
      previous = point;
    }
    for (int step = 43; step >= 0; step--) {
      head = new Vec3(6, 0.8 - step * 0.1, lateralOffset);
      require(
          path.trace(geometry, null, null, eye, head), "Retracing the flight unwraps the chain");
    }
    require(path.points(head).size() == 1, "Contacts release above the blocks");
  }

  private static void straighteningMustClearTheOtherBlock() {
    var path = new RopePath();
    var geometry =
        new TestGeometry(new AABB(3, 3, -0.5, 4, 4, 0.5), new AABB(6, 5, -0.5, 7, 6, 0.5));
    Vec3 eye = new Vec3(0, 3.0646, 0);
    Vec3 head = new Vec3(10.8998, 6.2597, 0);
    for (int step = 0; step <= 35; step++) {
      head = new Vec3(head.x, 6.2597 - 0.1 * step, 0);
      require(path.trace(geometry, null, null, eye, head), "The chain still has a route");
    }
    require(
        geometry.trace(null, eye, head, null) == null,
        "The shortcut below the near block is clear");
    require(
        path.points(head).size() > 1,
        "Straightening at the far bend sweeps through the near block");
  }

  private static void movingContactUpdatesItsWorldPoint() {
    var geometry = new TestGeometry(new AABB(2, -4, -2, 5, 0, 2));
    var path = new RopePath();
    Vec3 near = new Vec3(0, -0.5, 0);
    Vec3 far = new Vec3(7, -0.5, 0);
    require(path.trace(geometry, null, null, near, far), "Body supports chain bends");
    Vec3 previous = path.fromHead(near);
    geometry.offset = new Vec3(0, 0.2, 0);
    Vec3 changed = path.fromHead(near);
    require(
        changed.distanceTo(previous.add(0, 0.2, 0)) < 0.000001,
        "Stored bend follows the body's current pose");
  }

  private static void renderedGripClearsTheMovingEdgeBeforeTheEye() {
    var beam = new TestGeometry(new AABB(1.5, -2, -0.5, 2.5, 0, 0.5));
    Vec3 eye = new Vec3(3.3, -4.2, 0);
    Vec3 grip = new Vec3(3, -4.7, 0);
    Vec3 tip = new Vec3(0, -0.025, 0);
    Vec3 socket = tip.add(0, -0.28125, 0);
    var path = new RopePath();
    require(path.trace(beam, null, null, eye, tip), "The eye path goes under the beam");
    var points = path.points(tip);
    require(points.size() == 2, "The server still needs the corner");
    var clear = RopePath.visualRoute(beam, null, null, eye, grip, points, socket, true);
    require(clear.equals(List.of(grip, socket)), "The grip has a direct path to the socket");
    beam.offset = new Vec3(-0.5, 0, 0);
    var bent = RopePath.visualRoute(beam, null, null, eye, grip, path.points(tip), socket, true);
    require(bent.size() == 3, "An obstructed grip keeps its bend");
    require(bent.get(1).equals(path.fromPlayer(tip)), "The bend stays on the moving edge");
  }

  private static void newObstructionCoversAnExistingContact() {
    var path = new RopePath();
    var lower = new AABB(2, -4, -2, 5, 0, 2);
    var first = new TestGeometry(lower);
    var eye = new Vec3(0, -.5, 0);
    var head = new Vec3(7, -.5, 0);
    require(path.trace(first, null, null, eye, head), "The exposed edge takes the chain");
    var pivot = path.fromPlayer(head);
    var higher = new TestGeometry(lower, new AABB(1.8, -.7, -2, 2.6, .4, 2));
    require(higher.covered(null, pivot), "The joint moved over the bend");
    require(path.trace(higher, null, null, eye, head), "Keep the anchor as the bend is replaced");
    Vec3 previous = eye;
    for (var point : path.points(head)) {
      require(!higher.covered(null, point), "A buried contact must release");
      require(
          higher.trace(null, previous, point, null) == null, "The new edge blocks every shortcut");
      previous = point;
    }
  }

  private static void fullReachKeepsTangentialMomentum() {
    Vec3 target = new Vec3(4, -3, 0);
    Vec3 corrected = RopePath.constrain(target, Vec3.ZERO, 4);
    require(Math.abs(corrected.length() - 4) < 0.000001, "Head cannot extend outside the radius");
    Vec3 velocity = RopePath.tangent(new Vec3(1, -0.4, 0), new Vec3(1, 0, 0));
    require(velocity.equals(new Vec3(0, -0.4, 0)), "Constraint keeps motion allowed by the chain");
  }

  private static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  static final class TestGeometry implements HookGeometry {
    private final List<AABB> boxes;
    private Vec3 offset = Vec3.ZERO;

    TestGeometry(AABB... boxes) {
      this.boxes = List.of(boxes);
    }

    @Override
    public boolean covered(Level level, Vec3 point) {
      for (var box : boxes) if (box.contains(point.subtract(offset))) return true;
      return false;
    }

    @Override
    public Hit trace(Level level, Vec3 from, Vec3 to, CollisionContext context) {
      Vec3 localFrom = from.subtract(offset);
      Vec3 localTo = to.subtract(offset);
      AABB closest = null;
      Vec3 impact = null;
      for (AABB box : boxes) {
        var point = box.clip(localFrom, localTo);
        if (point.isPresent()
            && (impact == null
                || localFrom.distanceToSqr(point.get()) < localFrom.distanceToSqr(impact))) {
          impact = point.get();
          closest = box;
        }
      }
      if (closest == null) return null;
      var corners = new ArrayList<Attachment>();
      HookGeometry.addCorners(closest, localFrom, localTo, this::attachment, corners);
      return new Hit(BlockPos.ZERO, attachment(impact), Vec3.ZERO, corners);
    }

    @Override
    public boolean sweepBlocked(
        Level level, Vec3 from, Vec3 bend, Vec3 to, CollisionContext context) {
      for (AABB box : boxes) {
        if (HookGeometry.triangleIntersects(
            box, from.subtract(offset), bend.subtract(offset), to.subtract(offset))) {
          return true;
        }
      }
      return false;
    }

    private Attachment attachment(Vec3 point) {
      return new Attachment() {
        @Override
        public Vec3 world() {
          return point.add(offset);
        }

        @Override
        public boolean valid(Level level) {
          return true;
        }
      };
    }
  }
}
