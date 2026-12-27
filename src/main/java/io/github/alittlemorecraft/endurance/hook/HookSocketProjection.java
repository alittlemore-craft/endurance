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
  static final float GRIP_DEPTH = .816F;
  static final float PALM_Y = 9.65F;
  static final float PALM_Z = -.75F;
  // From the center of the 16x16 icon to the stub where the handle fits, in Y-up coordinates.
  private static final float SHANK_X = -2.5F;
  private static final float SHANK_Y = -6.5F;

  private HookSocketProjection() {}

  static Vec3 launchHead(Vec3 eye, Vec3 grip, Vec3 head, Vec3 neck) {
    // The server launches from eye level. Fade the socket offset over the first throw tick
    // so the chain pays out from the rendered hand in either view.
    double distance = head.distanceTo(eye);
    if (distance >= Hooks.CAST_SPEED) return head;
    return head.add(grip.add(neck).subtract(eye).scale(1 - distance / Hooks.CAST_SPEED));
  }

  static Vec3 previousPoint(Vec3 socket, Vec3 previous, Vec3 head) {
    // The first link has no direction until the hook leaves the hand.
    return previous.distanceToSqr(socket) < 1.0E-10 ? socket.add(socket.subtract(head)) : previous;
  }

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

  static Vector3f sleeveDirection(Vector3f palm, int side) {
    // Aim each arm toward its own lower corner. Counter the perspective rise of a
    // high grip, but let the entire arm leave the frame when looking past it.
    float height = palm.y / Math.max(.05f, -palm.z);
    float rise = .60f + .85f * Math.clamp(height, -.72f, .38f);
    return new Vector3f(-side * (.52f + .16f * Math.clamp(1 + 3 * side * palm.x, 0, 1)), rise, -1)
        .normalize();
  }

  static float sleeveScale(Matrix4fc armToClip) {
    var plane = new Vector4f();
    float bottom = shoulderExit(armToClip.frustumPlane(Matrix4fc.PLANE_NY, plane));
    float right = shoulderExit(armToClip.frustumPlane(Matrix4fc.PLANE_PX, plane));
    float left = shoulderExit(armToClip.frustumPlane(Matrix4fc.PLANE_NX, plane));
    float scale = Math.min(bottom, Math.min(left, right));
    return Float.isFinite(scale) ? Math.max(1, scale) : 1;
  }

  private static float shoulderExit(Vector4f plane) {
    // Find the uniform size that clears the whole 4.5px sleeve at model Y = -2.
    // Scaling only its length stretches the skin and moves the cuff away from the hand.
    float radius = 2.25F * (Math.abs(plane.x) + Math.abs(plane.z));
    float reach = (PALM_Y + 2) * plane.y + PALM_Z * plane.z - radius;
    return reach > 0 ? (16 * plane.w + .05F) / reach : Float.POSITIVE_INFINITY;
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
