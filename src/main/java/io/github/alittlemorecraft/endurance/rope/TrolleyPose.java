package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

record TrolleyPose(Quaternionf rotation, Vec3 handle, boolean reinforced) {
  static final double OFFSET = -.108;

  RopeGrips grips(float yaw) {
    return grips(handle, .108f, yaw);
  }

  RopeGrips contacts(float yaw) {
    // The steel loop has two upright sides. The reinforced trolley has a straight bar.
    if (reinforced) return grips(handle, 1.4f / 16, yaw);
    var rise = new org.joml.Vector3f(0, (8.13f - 6.676f) / 16, 0).rotate(rotation);
    return grips(handle.add(new Vec3(rise)), .89f / 16, yaw);
  }

  private RopeGrips grips(Vec3 center, float radius, float yaw) {
    var along = new Vec3(new org.joml.Vector3f(radius, 0, 0).rotate(rotation));
    // Looking along the cable swaps the near and far ends in screen space.
    // Slide the grip across the last half pixel instead of flipping both wrists.
    double across = along.yRot((float) Math.toRadians(yaw)).x;
    along = along.scale(Math.clamp(across / .03125, -1, 1));
    return new RopeGrips(center.add(along), center.subtract(along));
  }

  static TrolleyPose at(Vec3 pin, Vec3 tangent, boolean reinforced) {
    // Keep the crossbar below the cable even if the line was tied in reverse.
    double horizontal = tangent.horizontalDistance();
    float yaw = horizontal < 1e-5 ? 0 : (float) -Math.atan2(tangent.z, tangent.x);
    var rotation =
        new Quaternionf().rotationY(yaw).rotateZ((float) Math.atan2(tangent.y, horizontal));
    double handleY = reinforced ? 7.66 : 6.676;
    var grip = new Vec3(0, OFFSET + (handleY - 8) / 16, 0).toVector3f().rotate(rotation);
    return new TrolleyPose(rotation, pin.add(new Vec3(grip)), reinforced);
  }
}
