package io.github.alittlemorecraft.endurance.hook;

import io.github.alittlemorecraft.sky_fauna.WhaleScene;
import io.github.alittlemorecraft.sky_fauna.WhaleVariant;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.joml.Quaternionf;

public final class WhaleRouteTest {
  private WhaleRouteTest() {}

  private static final HookGeometry AIR =
      new HookGeometry() {
        @Override
        public Hit trace(Level level, Vec3 from, Vec3 to, CollisionContext context) {
          return null;
        }

        @Override
        public boolean sweepBlocked(
            Level level, Vec3 from, Vec3 bend, Vec3 to, CollisionContext context) {
          return false;
        }
      };

  private record Contact(WhaleScene scene, int part, Vec3 local)
      implements HookGeometry.Attachment {
    @Override
    public Vec3 world() {
      return scene.world(part, local);
    }

    @Override
    public boolean valid(Level level) {
      return true;
    }

    @Override
    public HookGeometry.MovingPoint movingPoint(int index) {
      return new HookGeometry.MovingPoint(index, new UUID(1, 2), local, Vec3.ZERO, 1, part);
    }
  }

  private static WhaleRoute geometry(WhaleScene scene) {
    var body =
        new WhaleRoute.Body(
            scene.pose(), (part, world) -> new Contact(scene, part, scene.local(part, world)));
    return new WhaleRoute(AIR, bounds -> List.of(body));
  }

  private static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  public static void main(String[] args) {
    mixedObstructions();
    returnToTheStruckFlank();
    var failures = new ArrayList<String>();
    for (var form : WhaleVariant.values()) {
      try {
        passUnderneath(form);
      } catch (AssertionError failure) {
        failures.add(failure.getMessage());
      }
      try {
        wrap(form);
      } catch (AssertionError failure) {
        failures.add(failure.getMessage());
      }
    }
    if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
  }

  private static void mixedObstructions() {
    var scene = new WhaleScene(WhaleVariant.STONE);
    var whale = geometry(scene);
    var eye = new Vec3(10, 4, 0);
    var head = new Vec3(-10, 4, 0);
    var before = new RopePathTest.TestGeometry(new AABB(7, 3, -1, 8, 5, 1));
    var after = new RopePathTest.TestGeometry(new AABB(-8, 3, -1, -7, 5, 1));
    var near = new WhaleRoute(before, whale.nearby());
    var far = new WhaleRoute(after, whale.nearby());
    require(
        near.trace(null, eye, head, null).contact().world().x == 8, "A block before the hull wins");
    require(
        far.trace(null, eye, head, null).contact() instanceof Contact,
        "A block behind the hull cannot take its contact");
    var below = new Vec3(10, -5, 0);
    var opposite = new Vec3(-10, -5, 0);
    require(!whale.blocked(null, below, opposite, null), "The line below the animal is clear");
    require(
        whale.sweepBlocked(null, below, new Vec3(0, 16, 0), opposite, null),
        "The line cannot move from above to below through the animal");
    require(
        near.sweepBlocked(null, below, new Vec3(7.5, 7, 0), eye, null),
        "A clear flank cannot release through another obstacle");
  }

  private static void returnToTheStruckFlank() {
    var scene = new WhaleScene(WhaleVariant.STONE);
    var geometry = geometry(scene);
    var side = new Vec3(9, .9, -.5);
    var eye = scene.world(0, side);
    var hit = geometry.trace(null, eye, scene.world(0, new Vec3(-9, .9, -.5)), null);
    require(hit != null, "Expected a flank impact");
    var anchor = hit.contact();
    var path = new RopePath();
    require(path.trace(geometry, null, null, eye, anchor.world()), "Lost the initial catch");
    require(path.points(anchor.world()).size() == 1, "An exposed flank needs no bend");
    for (int tick = 1; tick <= 12; ++tick) {
      scene.move(tick);
      geometry = geometry(scene);
      var below = scene.world(0, new Vec3(-6, -4, -.5));
      var head = anchor.world();
      require(path.trace(geometry, null, null, below, head), "Lost the moving flank at " + tick);
      var points = path.points(head);
      require(points.size() > 1, "The chain crossed the underside at " + tick);
      var moving = path.movingPoints(anchor);
      require(
          moving.size() == points.size() && moving.getLast().index() == points.size() - 1,
          "The original catch must follow the bend in the snapshot");
      if (tick == 1) {
        roundTrip(points, moving, true);
        var ship = new HookGeometry.MovingPoint(1, UUID.randomUUID(), head, Vec3.ZERO);
        roundTrip(List.of(points.getFirst(), head, eye), List.of(moving.getFirst(), ship), false);
      }
      checkSegments(geometry, below, points, "Swing at " + tick);
    }
    eye = scene.world(0, side);
    require(
        path.trace(geometry, null, null, eye, anchor.world())
            && path.points(anchor.world()).size() == 1,
        "Returning to the flank must expose the anchor for boarding");
  }

  private static void roundTrip(
      List<Vec3> points, List<HookGeometry.MovingPoint> moving, boolean anchored) {
    var snapshot =
        new HookNetwork.Snapshot(
            57,
            ResourceLocation.withDefaultNamespace("overworld"),
            InteractionHand.MAIN_HAND,
            ResourceLocation.parse("endurance:netherite_hook_head"),
            points,
            moving,
            anchored ? new Quaternionf() : null,
            anchored,
            18,
            anchored ? Vec3.ZERO : new Vec3(1, -.2, 0),
            anchored ? new Vec3(0, 1, 0) : null,
            175);
    var buffer =
        new RegistryFriendlyByteBuf(
            Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
    try {
      HookNetwork.Snapshot.CODEC.encode(buffer, snapshot);
      var decoded = HookNetwork.Snapshot.CODEC.decode(buffer);
      require(
          snapshot.equals(decoded) && !buffer.isReadable(),
          "Moving path snapshot changed in transit");
    } finally {
      buffer.release();
    }
  }

  private static void passUnderneath(WhaleVariant form) {
    var scene = new WhaleScene(form);
    var geometry = geometry(scene);
    var path = new RopePath();
    boolean caught = false;
    // Raise the line until the lowest animated feature reaches it, then reverse that movement.
    for (int step = 0; step <= 160; ++step) {
      double y = -6 + step * .0625;
      var eye = scene.world(0, new Vec3(12, y, -.5));
      var head = scene.world(0, new Vec3(-12, y, -.5));
      require(
          path.trace(geometry, null, null, eye, head),
          form + " failed approach at " + y + " " + localPath(scene, path, head));
      if (path.points(head).size() == 1) continue;
      caught = true;
      checkSegments(geometry, eye, path.points(head), form + " approaching from below");
      var clearEye = scene.world(0, new Vec3(12, y - .0625, -.5));
      var clearHead = scene.world(0, new Vec3(-12, y - .0625, -.5));
      require(
          path.trace(geometry, null, null, clearEye, clearHead)
              && path.points(clearHead).size() == 1,
          form + " did not release at " + y + " " + localPath(scene, path, clearHead));
      break;
    }
    require(caught, form + " missed belly while passing beneath");
  }

  private static void wrap(WhaleVariant form) {
    var scene = new WhaleScene(form);
    var from = scene.world(0, new Vec3(.1, -8, -.5));
    var to = scene.world(0, new Vec3(.1, 14, -.5));
    var underside = scene.pose().clip(from, to);
    require(underside != null, form + " missing belly");
    double y = scene.local(0, underside.position()).y + .15;
    var path = new RopePath();
    double reach = 9;
    for (int tick = 0; tick <= 8; tick++) {
      scene.move(tick);
      var geometry = geometry(scene);
      var eye = scene.world(0, new Vec3(reach, y, -.5));
      var head = scene.world(0, new Vec3(-reach, y, -.5));
      // Some animated flippers extend beyond nine blocks. An embedded endpoint must
      // be rejected. Exercise the same pass with both endpoints outside the flippers.
      if (geometry.covered(null, eye) || geometry.covered(null, head)) {
        require(
            !path.copy().trace(geometry, null, null, eye, head),
            form + " accepted an embedded endpoint");
        reach = 12;
        eye = scene.world(0, new Vec3(reach, y, -.5));
        head = scene.world(0, new Vec3(-reach, y, -.5));
      }
      String label =
          form
              + " at "
              + tick
              + " y="
              + y
              + " eyeInside="
              + geometry.covered(null, eye)
              + " headInside="
              + geometry.covered(null, head);
      require(geometry.blocked(null, eye, head, null), label + " direct line crossed a solid");
      require(
          path.trace(geometry, null, null, eye, head),
          label + " lost the chain " + localPath(scene, path, head));
      var points = path.points(head);
      require(
          points.size() >= 2 && path.movingPoints(null).size() == points.size() - 1,
          label + " missing moving contact");
      require(
          !path.canReachFrom(geometry, null, null, eye, head, eye.distanceTo(head)),
          label + " bend did not count against range");
      checkSegments(geometry, eye, points, label);
      var grip = eye.add(0, -.02, 0);
      var visible = RopePath.visualRoute(geometry, null, null, eye, grip, points, head, true);
      require(visible.getLast().equals(head), label + " visual chain stopped before the socket");
      checkSegments(geometry, grip, visible.subList(1, visible.size()), label);
    }
    var eye = scene.world(0, new Vec3(reach, -4, -.5));
    var head = scene.world(0, new Vec3(-reach, -4, -.5));
    var geometry = geometry(scene);
    var before = localPath(scene, path, head);
    boolean routed = path.trace(geometry, null, null, eye, head);
    require(
        routed && path.points(head).size() == 1,
        form
            + " failed to unwind from y="
            + y
            + ", routed="
            + routed
            + ", blocked="
            + geometry.blocked(null, eye, head, null)
            + ", before="
            + before
            + ", after="
            + localPath(scene, path, head));
  }

  private static List<Vec3> localPath(WhaleScene scene, RopePath path, Vec3 head) {
    return path.points(head).stream().map(point -> scene.local(0, point)).toList();
  }

  private static void checkSegments(
      WhaleRoute geometry, Vec3 origin, List<Vec3> points, String label) {
    for (var point : points) {
      require(
          !geometry.blocked(null, origin, point, null) && !geometry.covered(null, point),
          label + " crossed the body from " + origin + " to " + point);
      origin = point;
    }
  }
}
