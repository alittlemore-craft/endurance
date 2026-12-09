package io.github.alittlemorecraft.endurance.hook;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.joml.Vector4fc;

final class HookSocketProjection {
  private HookSocketProjection() {}

  static @Nullable Vector3f worldOffset(
      Matrix4fc projection, Matrix4fc view, Vector4fc handClip, float depth) {
    // Iris compresses the hand pass's clip depth; the chain belongs to the world pass.
    Vector4f worldClip = projection.transform(new Vector4f(0, 0, -depth, 1));
    float scale = worldClip.w / handClip.w();
    worldClip.x = handClip.x() * scale;
    worldClip.y = handClip.y() * scale;
    Vector4f point = new Matrix4f(projection).mul(view).invert().transform(worldClip);
    if (!point.isFinite() || Math.abs(point.w) <= 1.0E-5F) return null;
    return new Vector3f(point.x / point.w, point.y / point.w, point.z / point.w);
  }
}
