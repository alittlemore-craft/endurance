package io.github.alittlemorecraft.endurance.hook;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

final class HookVisualTrack {
  private static final long TICK_NANOS = 50_000_000;
  private static final long MAX_BLEND_NANOS = 2 * TICK_NANOS;
  private static final double MIN_DIRECTION_SQUARED = 1.0E-6;
  private final List<Vec3> bends;
  private final Pose from;
  private final Pose target;
  private final long receivedNanos;
  private final long blendNanos;

  private HookVisualTrack(
      List<Vec3> bends, Pose from, Pose target, long receivedNanos, long blendNanos) {
    this.bends = bends;
    this.from = from;
    this.target = target;
    this.receivedNanos = receivedNanos;
    this.blendNanos = blendNanos;
  }

  static HookVisualTrack start(List<Vec3> path, Vec3 velocity, long now) {
    Vec3 head = path.getLast();
    Vec3 up = new Vec3(0, 1, 0);
    Vec3 heading = path.size() > 1 ? head.subtract(path.get(path.size() - 2)) : up;
    var pose = new Pose(path, rotationBetween(up, direction(velocity, direction(heading, up))));
    return new HookVisualTrack(path.subList(0, path.size() - 1), pose, pose, now, TICK_NANOS);
  }

  HookVisualTrack receive(List<Vec3> path, Vec3 velocity, long now) {
    Pose visible = sample(now);
    Vec3 displacement = path.getLast().subtract(target.path().getLast());
    Vec3 heading = direction(velocity, direction(displacement, target.heading()));
    int bendCount = path.size() - 1;
    // A route can add or remove contact points without teleporting the visible hook head.
    List<Vec3> initialBends =
        visible.path().size() == path.size()
            ? visible.path().subList(0, bendCount)
            : path.subList(0, bendCount);
    return new HookVisualTrack(
        initialBends,
        visible,
        new Pose(path, rotationBetween(visible.heading(), heading).mul(visible.rotation())),
        now,
        Math.clamp(now - receivedNanos, TICK_NANOS, MAX_BLEND_NANOS));
  }

  Pose sample(long now) {
    double alpha = Math.clamp((double) (now - receivedNanos) / blendNanos, 0, 1);
    if (alpha >= 1) return target;
    var path = new ArrayList<Vec3>(target.path().size());
    for (int index = 0; index < bends.size(); index++) {
      path.add(bends.get(index).lerp(target.path().get(index), alpha));
    }
    path.add(from.path().getLast().lerp(target.path().getLast(), alpha));
    return new Pose(path, new Quaternionf(from.rotation()).slerp(target.rotation(), (float) alpha));
  }

  Pose sample(
      long now,
      Level level,
      HookGeometry geometry,
      List<HookGeometry.MovingPoint> moving,
      @Nullable Quaternionfc localRotation,
      float partialTick) {
    Pose pose = sample(now);
    if (moving.isEmpty()) return pose;
    // Interpolate the free tip only. The hull already has its own render clock.
    var path = new ArrayList<>(target.path());
    if (localRotation == null) path.set(path.size() - 1, pose.path().getLast());
    Quaternionfc rotation = pose.rotation();
    for (var contact : moving) {
      var rendered =
          contact.part() < 0
              ? geometry.renderPoint(level, contact)
              : WhaleHook.render(level, contact, partialTick);
      if (rendered == null) continue;
      path.set(contact.index(), rendered.position());
      if (contact.index() == path.size() - 1 && localRotation != null) {
        rotation = new Quaternionf(rendered.orientation()).mul(localRotation);
      }
    }
    return new Pose(path, rotation);
  }

  private static Vec3 direction(Vec3 vector, Vec3 fallback) {
    return vector.lengthSqr() > MIN_DIRECTION_SQUARED ? vector.normalize() : fallback;
  }

  private static Quaternionf rotationBetween(Vec3 from, Vec3 to) {
    return new Quaternionf()
        .rotationTo(
            (float) from.x,
            (float) from.y,
            (float) from.z,
            (float) to.x,
            (float) to.y,
            (float) to.z);
  }

  record Pose(List<Vec3> path, Quaternionfc rotation) {
    Vec3 heading() {
      var vector = rotation.transform(new Vector3f(0, 1, 0));
      return new Vec3(vector.x, vector.y, vector.z);
    }
  }
}
