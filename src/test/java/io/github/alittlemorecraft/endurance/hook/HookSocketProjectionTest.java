package io.github.alittlemorecraft.endurance.hook;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

public final class HookSocketProjectionTest {
  private HookSocketProjectionTest() {}

  public static void main(String[] args) {
    preservesScreenPositionAndDepth(1);
    preservesScreenPositionAndDepth(0.125F);
    for (var previous :
        new Vec3[] {
          new Vec3(0.4, -0.2, -0.6),
          new Vec3(-0.4, -0.2, -0.6),
          new Vec3(0, 2, -4),
          new Vec3(1, -1, -1),
          new Vec3(0, 0, -3)
        }) {
      chainEndsAtShank(new Vec3(0, 0, -3), previous, new Quaternionf());
    }
    var camera = new Quaternionf().rotationXYZ(0.8F, 1.2F, -0.2F);
    chainEndsAtShank(
        new Vec3(camera.transform(new Vector3f(0.75F, 1, -4))),
        new Vec3(camera.transform(new Vector3f(0.4F, -0.3F, -1))),
        camera);
    chainEndsAtShank(new Vec3(0.75, 1, -4), new Vec3(0.4, -0.3, -1), camera);
  }

  private static void preservesScreenPositionAndDepth(float handClipDepthScale) {
    var projection = new Matrix4f().perspective((float) Math.toRadians(70), 16F / 9, 0.05F, 1024);
    var handProjection =
        new Matrix4f()
            .scale(1, 1, handClipDepthScale)
            .perspective((float) Math.toRadians(60), 16F / 9, 0.05F, 1024);
    var view = new Matrix4f().rotateXYZ(0.3F, -0.4F, 0.6F);
    for (float handX : new float[] {-0.16F, 0.16F}) {
      float depth = 0.6F;
      Vector4f handClip = handProjection.transform(new Vector4f(handX, 0.1F, -depth, 1));
      var offset = HookSocketProjection.worldOffset(projection, view, handClip, depth);
      if (offset == null) throw new AssertionError("Expected a socket in front of the camera");
      Vector4f socket = view.transform(new Vector4f(offset, 1));
      expectNear(-socket.z, depth);
      Vector4f worldClip = projection.transform(socket);
      expectNear(worldClip.x / worldClip.w, handClip.x / handClip.w);
      expectNear(worldClip.y / worldClip.w, handClip.y / handClip.w);
    }
  }

  private static void chainEndsAtShank(Vec3 socket, Vec3 previous, Quaternionf camera) {
    var pose = new PoseStack();
    HookSocketProjection.placeFlatHead(pose, camera, socket, previous);
    var transform = pose.last().pose();
    // The last opaque rows of the 16 by 16 head end at the lower left.
    var shank = transform.transformPosition(new Vector3f(-2.5F, -6.5F, 0).mul(0.44F / 16));
    expectNear(shank.x, (float) socket.x);
    expectNear(shank.y, (float) socket.y);
    expectNear(shank.z, (float) socket.z);

    var center = camera.transformInverse(transform.transformPosition(new Vector3f()));
    var end = camera.transformInverse(shank);
    var start = camera.transformInverse(previous.toVector3f());
    // A link crossing the camera plane is visible only up to the near clip plane.
    if (start.z > -0.05F) start.lerp(end, (-0.05F - start.z) / (end.z - start.z));
    var link = start.div(-start.z).sub(end.div(-end.z));
    if (link.lengthSquared() < 1.0E-10F) return;
    var claw = center.div(-center.z).sub(end);
    expectNear(claw.normalize().dot(link.normalize()), -1);
  }

  private static void expectNear(float actual, float expected) {
    if (!(Math.abs(actual - expected) <= 1.0E-5F)) {
      throw new AssertionError("Expected " + expected + ", got " + actual);
    }
  }
}
