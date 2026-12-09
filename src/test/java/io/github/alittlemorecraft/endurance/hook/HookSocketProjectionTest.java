package io.github.alittlemorecraft.endurance.hook;

import org.joml.Matrix4f;
import org.joml.Vector4f;

public final class HookSocketProjectionTest {
  private HookSocketProjectionTest() {}

  public static void main(String[] args) {
    preservesScreenPositionAndDepth(1);
    preservesScreenPositionAndDepth(0.125F);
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

  private static void expectNear(float actual, float expected) {
    if (!(Math.abs(actual - expected) <= 1.0E-5F)) {
      throw new AssertionError("Expected " + expected + ", got " + actual);
    }
  }
}
