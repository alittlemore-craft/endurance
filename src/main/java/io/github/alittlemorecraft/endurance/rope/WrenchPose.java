package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Create's wrench has its jaw at (9.75, 13.5, 8) and handle at (8.1, 5, 8). */
record WrenchPose(Quaternionf rotation, Vec3 handle) {
  static final double X = 1.75 / 16;
  static final double Y = 5.5 / 16;
  static final double HANDLE_DROP = 8.5 / 16;

  RopeGrips grips(int side) {
    return side > 0 ? new RopeGrips(null, handle) : new RopeGrips(handle, null);
  }

  static Vec3 through(Vec3 along) {
    if (along.horizontalDistance() < .01) return new Vec3(0, 0, 1);
    return new Vec3(along.x, 0, along.z).normalize();
  }

  static WrenchPose at(Vec3 pin, Vec3 along) {
    return at(pin, along, 0);
  }

  // Roll around the strand through the jaws. The grip and the rendered tool share this pivot.
  static WrenchPose at(Vec3 pin, Vec3 along, float swing) {
    var axis = through(along);
    var rotation = new Quaternionf().rotationY((float) Math.atan2(axis.x, axis.z)).rotateZ(swing);
    var grip = new Vec3(-1.65 / 16, -HANDLE_DROP, 0).toVector3f().rotate(rotation);
    return new WrenchPose(rotation, pin.add(new Vec3(grip)));
  }
}
