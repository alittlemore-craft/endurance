package io.github.alittlemorecraft.endurance.hook;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

public final class HookVisualTrackTest {
  private HookVisualTrackTest() {}

  public static void main(String[] args) {
    keepGripAcrossMovementBursts();
    topologyChangeKeepsTheHeadContinuous();
    packetBurstKeepsTheRenderedPoseContinuous();
    rangeTurnRotatesAlongAnArc();
    attachedHeadAndCornerFollowTheHullBetweenPackets();
    whaleTipDoesNotUseTheMovingShipTransform();
    firstSurfaceWinsEvenWithDifferentContactNormals();
  }

  private static void whaleTipDoesNotUseTheMovingShipTransform() {
    var bend = new Vec3(4, 1, 2);
    var tip = new Vec3(8, 1, 3);
    var ship = new HookGeometry.MovingPoint(0, UUID.randomUUID(), bend, Vec3.ZERO);
    var whale = new HookGeometry.MovingPoint(1, UUID.randomUUID(), Vec3.ZERO, Vec3.ZERO, 103, 7);
    var geometry =
        new HookGeometry() {
          @Override
          public RenderPoint renderPoint(Level level, MovingPoint point) {
            require(point.equals(ship), "Only a ship attachment belongs to the ship renderer");
            return new RenderPoint(bend.add(1, 0, 0), new Quaternionf());
          }
        };
    var track = HookVisualTrack.start(List.of(bend, tip), Vec3.ZERO, 0);
    var pose = track.sample(0, null, geometry, List.of(ship, whale), new Quaternionf(), .3f);
    require(pose.path().getFirst().equals(bend.add(1, 0, 0)), "Ship bend still moves");
    require(pose.path().getLast().equals(tip), "Missing whale keeps the server contact");
  }

  private static void firstSurfaceWinsEvenWithDifferentContactNormals() {
    var origin = new Vec3(-1, 2, 0);
    var motion = new Vec3(.45, 0, 0);
    var block = contact(origin.add(.21, 0, 0), new Vec3(-1, 0, 0));
    var whale = contact(origin.add(.20, 0, 0), new Vec3(-.28, .96, 0));
    var wall = contact(origin.add(.19, 0, 0), new Vec3(-1, 0, 0));
    require(
        HookGeometry.Hit.first(origin, motion, block, whale) == whale,
        "A glancing hit stops the hook before the block behind it");
    require(
        HookGeometry.Hit.first(origin, motion, wall, whale) == wall,
        "The nearer wall protects the whale");
    require(
        HookGeometry.Hit.first(origin, motion, block, null) == block,
        "Ordinary block hit without Sky Fauna");
  }

  private static HookGeometry.Hit contact(Vec3 surface, Vec3 normal) {
    var attachment =
        new HookGeometry.Attachment() {
          public Vec3 world() {
            return surface.add(normal.scale(HookGeometry.SURFACE_CLEARANCE));
          }

          public boolean valid(Level level) {
            return true;
          }
        };
    return new HookGeometry.Hit(BlockPos.containing(surface), attachment, normal, List.of());
  }

  private static void topologyChangeKeepsTheHeadContinuous() {
    Vec3 first = new Vec3(6, 8, 0);
    Vec3 second = new Vec3(8, 7, 0);
    Vec3 third = new Vec3(9, 5, 0);
    var flight = HookVisualTrack.start(List.of(first), second.subtract(first), 0);
    flight = flight.receive(List.of(second), second.subtract(first), 50_000_000);
    long next = 82_000_000;
    var before = flight.sample(next);
    Vec3 corner = new Vec3(7, 6, 0);
    var wrapped = flight.receive(List.of(corner, third), third.subtract(second), next);
    var after = wrapped.sample(next);
    require(after.path().getFirst().equals(corner), "New terrain contact");
    require(after.path().getLast().distanceTo(before.path().getLast()) < 1.0E-6, "Head continuity");
    var mid = wrapped.sample(next + 25_000_000).path().getLast();
    require(mid.y < after.path().getLast().y && mid.y > third.y, "Sub-tick downward movement");
    require(wrapped.sample(next + 50_000_000).path().getLast().equals(third), "Arrives at target");
  }

  private static void packetBurstKeepsTheRenderedPoseContinuous() {
    Vec3 initial = new Vec3(2, 8, 1);
    Vec3 next = new Vec3(3, 8, 1);
    Vec3 latest = new Vec3(4, 8, 1);
    Vec3 velocity = next.subtract(initial);
    var travel = HookVisualTrack.start(List.of(initial), velocity, 0);
    travel = travel.receive(List.of(next), velocity, 50_000_000);
    var before = travel.sample(51_000_000);
    var burst = travel.receive(List.of(latest), velocity, 51_000_000);
    var after = burst.sample(51_000_000);
    require(
        before.path().equals(after.path()),
        "The next packet starts at the currently visible position");
    require(
        burst.sample(71_000_000).path().getLast().x < latest.x,
        "Packets arriving back to back still blend over a render interval");
  }

  private static void rangeTurnRotatesAlongAnArc() {
    Vec3 outgoing = new Vec3(1, 0, 0);
    var flight = HookVisualTrack.start(List.of(new Vec3(10, 4, 0)), outgoing, 0);
    var returnFlight = flight.receive(List.of(new Vec3(9, 4, 0)), outgoing.reverse(), 50_000_000);
    Vec3 start = returnFlight.sample(50_000_000).heading();
    Vec3 half = returnFlight.sample(75_000_000).heading();
    Vec3 end = returnFlight.sample(100_000_000).heading();
    require(start.dot(outgoing) > 0.999, "No instant flip on a new snapshot");
    require(Math.abs(half.dot(outgoing)) < 1.0E-6, "Halfway through the visible turn");
    require(Math.abs(half.length() - 1) < 1.0E-6, "No degenerate direction");
    require(end.dot(outgoing) < -0.999, "Faces the return trajectory");
  }

  private static void attachedHeadAndCornerFollowTheHullBetweenPackets() {
    var hull = UUID.randomUUID();
    Vec3 tip = new Vec3(8, 1, 0);
    Vec3 bend = new Vec3(6, 0, 0);
    Vec3 terrain = new Vec3(2, 2, 0);
    var contacts =
        List.of(
            new HookGeometry.MovingPoint(1, hull, bend, Vec3.ZERO),
            new HookGeometry.MovingPoint(2, hull, tip, Vec3.ZERO));
    var track = HookVisualTrack.start(List.of(bend, tip), new Vec3(0, 1, 0), 0);
    track =
        track.receive(List.of(terrain, bend.add(1, 0, 0), tip.add(1, 0, 0)), Vec3.ZERO, 50_000_000);
    var moving =
        new HookGeometry() {
          @Override
          public RenderPoint renderPoint(Level level, MovingPoint point) {
            require(point.ship().equals(hull), "Contact belongs to its ship");
            return new RenderPoint(
                new Vec3(-point.local().y, point.local().x, point.local().z).add(0.5, 0, 0),
                new Quaternionf().rotationZ((float) Math.PI / 2));
          }
        };
    var pose = track.sample(75_000_000, null, moving, contacts, new Quaternionf(), .5f);
    require(pose.path().getFirst().equals(terrain), "Terrain stays fixed");
    require(
        pose.path().get(1).distanceTo(new Vec3(.5, 6, 0)) < 1.0E-5,
        "Corner follows the rendered hull");
    require(
        pose.path().getLast().distanceTo(new Vec3(-.5, 8, 0)) < 1.0E-5,
        "Tip follows the same hull");
    require(pose.heading().x < -.999, "Impact orientation turns with the ship");
  }

  private static void keepGripAcrossMovementBursts() {
    float weight = 1;
    for (int gap : new int[] {1, 2, 0, 1, 2, 3, 0, 1, 2, 3, 4, 0}) {
      weight = HookHangingPose.blend(weight, 1, true, gap);
      require(weight == 1, "A brief movement burst must not lower the supporting hand");
    }
    require(HookHangingPose.blend(weight, 1, false, 1) < weight, "Release starts immediately");
    for (int gap = 1; gap <= 12; gap++) {
      weight = HookHangingPose.blend(weight, 1, true, gap);
    }
    require(weight == 0, "Sustained slack lowers the hand");
    require(HookHangingPose.blend(weight, 1, true, 0) > 0, "Tension raises the hand again");
  }

  private static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }
}
