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
    for (int side : new int[] {-1, 1}) {
      tracksShoulder(side);
      armSize(side);
      Vector3f previousDirection = null;
      for (int i = -45; i <= 45; i++) {
        var next = HookSocketProjection.sleeveDirection(new Vector3f(i * .01f, .15f, -1.02f), side);
        if (previousDirection != null && next.dot(previousDirection) < .99f)
          throw new AssertionError("A small shift of the palm flipped the sleeve across the view");
        previousDirection = next;
      }
      shoulderOutOfView(side, 4F / 3, .45F);
      shoulderOutOfView(side, 16F / 9, .89F);
      var grip = new Vector3f(-side * .22f, .2f, -1.02f);
      if (side * HookSocketProjection.sleeveDirection(grip, side).x >= 0)
        throw new AssertionError("The sleeve switched shoulders near the middle of the view");
      Vec3 socket = new Vec3(.4 * side, -.2, -3);
      Vec3 head = socket.add(.28 * side, 0, 0);
      Vec3 previous = HookSocketProjection.previousPoint(socket, socket, head);
      if ((socket.x - previous.x) * side <= 0)
        throw new AssertionError("Stationary link lost launch direction");
      chainEndsAtShank(socket, previous, new Quaternionf());
      var bend = socket.add(0, -.5, 0);
      if (!HookSocketProjection.previousPoint(socket, bend, head).equals(bend))
        throw new AssertionError("Visible link lost its bend");
    }
    launchFromHand(-1);
    launchFromHand(1);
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

  private static void tracksShoulder(int side) {
    var crossed = new Vector3f(-side * .42F, .27F, -1.02F);
    var direction = HookSocketProjection.sleeveDirection(crossed, side);
    // A crossed wrist can reach below the sight line without swapping shoulders.
    for (int step = 0; step <= 100; step++) {
      var point = new Vector3f(crossed).fma(-step * .01f, direction);
      if (point.x * point.x + point.y * point.y < .18f * .18f)
        throw new AssertionError("Forearm crosses the sight line");
    }
    for (int x = -6; x <= 6; x++) {
      Vector3f previous = null;
      for (int y = -70; y <= 70; y++) {
        var grip = new Vector3f(.1f * x, .01f * y, -1);
        var arm = HookSocketProjection.sleeveDirection(grip, side);
        if (side * arm.x >= 0 || previous != null && arm.dot(previous) < .999f)
          throw new AssertionError("Rotating the view turned the wrist inside out");
        var shoulder = new Vector3f(grip).fma(-.45f, arm);
        if (shoulder.y / -shoulder.z >= grip.y / -grip.z)
          throw new AssertionError("The sleeve rises above a visible grip");
        previous = arm;
      }
    }
  }

  private static void armSize(int side) {
    float depth = HookSocketProjection.GRIP_DEPTH;
    for (float aspect : new float[] {4F / 3, 16F / 9, 21F / 9}) {
      for (int i = -70; i <= 70; i++) {
        var grip = new Vector3f(-side * .1f, i * .01f, -1).mul(depth);
        var direction = HookSocketProjection.sleeveDirection(grip, side);
        var transform =
            new Matrix4f()
                .perspective((float) Math.toRadians(70), aspect, .05F, 1024)
                .translate(grip)
                .rotate(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), direction));
        // Compare the same skin at the carrying hand's depth in the same hand projection.
        float width = .65f * HookSocketProjection.sleeveScale(transform) / depth;
        if (!(width >= .75f && width <= 1.30f))
          throw new AssertionError("Sleeve width relative to the free arm: " + width);
      }
    }
  }

  private static void shoulderOutOfView(int side, float aspect, float height) {
    var grip = new Vector3f(-side * .08F, height, -.84F);
    var direction = HookSocketProjection.sleeveDirection(grip, side);
    var transform =
        new Matrix4f()
            .perspective((float) Math.toRadians(70), aspect, .05F, 1024)
            .translate(grip)
            .rotate(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), direction));
    var palm = transform.transform(new Vector4f(0, 0, 0, 1));
    transform.scale(HookSocketProjection.sleeveScale(transform));
    var after = transform.transform(new Vector4f(0, 0, 0, 1));
    expectNear(after.x / after.w, palm.x / palm.w);
    expectNear(after.y / after.w, palm.y / palm.w);
    for (float x : new float[] {-2.25F, 2.25F}) {
      for (float z : new float[] {-1.5F, 3}) {
        var cap = transform.transform(new Vector4f(x / 16, -11.65F / 16, z / 16, 1));
        if (!(cap.y < -cap.w || cap.x * side > cap.w))
          throw new AssertionError("Shoulder visible above the screen edge");
      }
    }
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

  private static void launchFromHand(int side) {
    Vec3 eye = new Vec3(100, 64, -73);
    Vec3 grip = eye.add(side * 0.3, -0.38, 0.72);
    Vec3 neck = new Vec3(0, 0, 0.28125);
    Vec3 initial = HookSocketProjection.launchHead(eye, grip, eye, neck);
    expectNear((float) initial.subtract(neck).distanceTo(grip), 0);
    double previous = initial.z;
    for (int step = 1; step <= 20; step++) {
      Vec3 physical = eye.add(0, 0, step / 10.0);
      Vec3 visible = HookSocketProjection.launchHead(eye, grip, physical, neck);
      if (visible.z <= previous) throw new AssertionError("Hook reversed toward caster");
      if (step >= 18) expectNear((float) visible.distanceTo(physical), 0);
      previous = visible.z;
    }
  }

  private static void expectNear(float actual, float expected) {
    if (!(Math.abs(actual - expected) <= 1.0E-5F)) {
      throw new AssertionError("Expected " + expected + ", got " + actual);
    }
  }
}
