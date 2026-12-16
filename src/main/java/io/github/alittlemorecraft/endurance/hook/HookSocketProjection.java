package io.github.alittlemorecraft.endurance.hook;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.joml.Vector4fc;

final class HookSocketProjection {
  static final float HEAD_SIZE = 0.44F;
  // From the center of the 16x16 icon to the stub where the handle fits, in Y-up coordinates.
  private static final float SHANK_X = -2.5F;
  private static final float SHANK_Y = -6.5F;

  private HookSocketProjection() {}

  static void placeFlatHead(PoseStack stack, Quaternionf camera, Vec3 socket, Vec3 previous) {
    stack.translate(socket.x, socket.y, socket.z);
    stack.mulPose(camera);
    // Project the last link into the billboard plane, including perspective at the near hand.
    var a = camera.transformInverse(socket.toVector3f());
    var b = camera.transformInverse(previous.toVector3f());
    float x = a.x * b.z - b.x * a.z;
    float y = a.y * b.z - b.y * a.z;
    if (x * x + y * y > 1.0E-12F) {
      float angle = (float) (Math.atan2(y, x) - Math.atan2(SHANK_Y, SHANK_X));
      stack.mulPose(new Quaternionf().rotationZ(angle));
    }
    stack.translate(-SHANK_X * HEAD_SIZE / 16, -SHANK_Y * HEAD_SIZE / 16, 0);
  }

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
