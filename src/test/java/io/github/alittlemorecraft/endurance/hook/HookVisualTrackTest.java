package io.github.alittlemorecraft.endurance.hook;

import java.util.List;
import net.minecraft.world.phys.Vec3;

public final class HookVisualTrackTest {
  private HookVisualTrackTest() {}

  public static void main(String[] args) {
    topologyChangeKeepsTheHeadContinuous();
    packetBurstKeepsTheRenderedPoseContinuous();
    rangeTurnRotatesAlongAnArc();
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

  private static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }
}
