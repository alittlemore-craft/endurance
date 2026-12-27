package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

record TetherBelt(Vec3 waist, Vec3 left, Vec3 up, Vec3 front, double width, double extension) {
  TetherBelt(Vec3 waist, Vec3 left, Vec3 up, Vec3 front, double width) {
    this(waist, left, up, front, width, 0);
  }

  static TetherBelt posed(Matrix4fc torso, Vec3 camera) {
    Vec3 waist = camera.add(new Vec3(torso.transformPosition(new Vector3f(0, 10.7f / 16, 0))));
    Vec3 left = new Vec3(torso.transformDirection(new Vector3f(1, 0, 0)));
    Vec3 up = new Vec3(torso.transformDirection(new Vector3f(0, -1, 0)));
    Vec3 front = new Vec3(torso.transformDirection(new Vector3f(0, 0, -1)));
    return new TetherBelt(
        waist, left.normalize(), up.normalize(), front.normalize(), left.length() * .6);
  }

  // Keep the belt at the hem. On lowered torsos let the front rail clear
  // the thighs in depth instead of lifting the buckle onto the chest.
  TetherBelt clearHips(Vec3 leftHip, Vec3 rightHip) {
    var a = leftHip.subtract(waist);
    var b = rightHip.subtract(waist);
    double height = Math.max(a.dot(up), b.dot(up));
    double rise = Math.clamp(height + width * .16, 0, width * .15);
    if (rise == 0) return this;
    double depth = Math.max(a.dot(front), b.dot(front));
    double extension = Math.clamp(depth + width * .08 - width * .31, 0, width * .4);
    return new TetherBelt(waist.add(up.scale(rise)), left, up, front, width, extension);
  }

  static Vec3 leg(Matrix4fc thigh, Vec3 camera, float x, float y, float z) {
    return camera.add(new Vec3(thigh.transformPosition(new Vector3f(x / 16, y / 16, z / 16))));
  }

  Vec3 frontEdge() {
    return waist.add(front.scale(width * .31 + extension));
  }

  Vec3 outsideArm(Vec3 point, Vec3 pin, int side) {
    Vec3 out = left.scale(side);
    double outerEdge = Math.max(width, pin.subtract(waist).dot(out) + width * .42);
    double gap = outerEdge - point.subtract(waist).dot(out);
    return point.add(out.scale(Math.max(0, gap)));
  }

  Vec3 clip(int side) {
    return frontEdge().add(left.scale(width * .38 * side));
  }
}
