package io.github.alittlemorecraft.endurance.rope;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.alittlemorecraft.endurance.ledge.LedgePlayerPose;
import io.github.alittlemorecraft.endurance.rope.RiderState.Mode;
import java.util.Objects;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Intersectionf;
import org.joml.Vector3f;

final class SuspendedPoseTest {
  private static final Vec3 SCALE = new Vec3(.9375, .9375, .9375);

  private SuspendedPoseTest() {}

  static void verify() {
    double angle = Math.toRadians(-37);
    Vec3 descent = new Vec3(Math.cos(angle), Math.sin(angle), 0);
    for (boolean slim : new boolean[] {false, true}) {
      var root = PlayerModel.createMesh(CubeDeformation.NONE, slim).getRoot().bake(64, 64);
      var model = new PlayerModel<>(root, slim);
      for (int yaw : new int[] {-105, -75, -60, 0, 75, 90, 105}) {
        for (boolean reinforced : new boolean[] {false, true}) {
          Vec3 pin = RiderState.suspension(Mode.TROLLEY, descent, .6, 1.8, yaw);
          var grips = TrolleyPose.at(pin, descent, reinforced).contacts(yaw);
          for (double speed : new double[] {0, .22})
            check(model, Mode.TROLLEY, pin, grips, yaw, 1, descent.scale(speed));
        }
        for (int side : new int[] {-1, 1}) {
          Vec3 pin = RiderState.suspension(Mode.WRENCH, descent, .6, 1.8, yaw);
          check(
              model,
              Mode.WRENCH,
              pin,
              WrenchPose.at(pin, descent).grips(side),
              yaw,
              side,
              Vec3.ZERO);
        }
        for (Vec3 line : new Vec3[] {new Vec3(1, 0, 0), new Vec3(0, 1, 0), descent}) {
          Vec3 pin = RiderState.suspension(Mode.HAND, line, .6, 1.8, yaw);
          for (double index : new double[] {3.6, 3.96}) {
            for (double speed : new double[] {-.11, 0, .11}) {
              var grips =
                  RopeGrips.traverse(
                      i -> pin.add(line.scale((i - index) * .5)),
                      index,
                      18,
                      yaw,
                      .6,
                      speed == 0 ? 0 : 1,
                      Math.abs(line.y) > .986);
              check(model, Mode.HAND, pin, grips, yaw, 1, line.scale(speed));
            }
          }
        }
      }
    }
  }

  private static void check(
      PlayerModel<?> model,
      Mode mode,
      Vec3 pin,
      RopeGrips grips,
      int yaw,
      int side,
      Vec3 velocity) {
    var speed = velocity.yRot(yaw * Mth.DEG_TO_RAD);
    var pose = RopeAnimation.hanging(mode, pin, grips, yaw, side, 1, 1, speed, 0, 0, 0);
    for (int pitch : new int[] {0, -89, 35, 89}) {
      model.head.xRot = pitch * Mth.DEG_TO_RAD;
      Runnable restore = LedgePlayerPose.apply(model, pose, SCALE, true, true);
      try {
        var head = bounds(model.head);
        var torso = bounds(model.body);
        for (var arm : new Box[] {bounds(model.leftArm), bounds(model.rightArm)}) {
          if (head.intersects(arm))
            throw new AssertionError(
                mode + " arm entered head at yaw " + yaw + ", pitch " + pitch + ", grips " + grips);
          if (!torso.intersects(arm.shoulder()))
            throw new AssertionError(
                mode + " detached shoulder at yaw " + yaw + ", grips " + grips);
        }
      } finally {
        restore.run();
      }
    }
  }

  // The enclosing axis-aligned boxes overlap even when the rotated arms clear the face.
  private record Box(Vector3f center, Vector3f x, Vector3f y, Vector3f z, Vector3f half) {
    Box shoulder() {
      var joint = new Vector3f(center).fma(-2 * half.y / 3, y);
      return new Box(joint, x, y, z, new Vector3f(half.x, half.y / 3, half.z));
    }

    boolean intersects(Box b) {
      return Intersectionf.testObOb(center, x, y, z, half, b.center, b.x, b.y, b.z, b.half);
    }
  }

  private static Box bounds(ModelPart part) {
    Box[] result = new Box[1];
    part.visit(
        new PoseStack(),
        (pose, path, index, cube) -> {
          if (result[0] != null) throw new AssertionError("Expected a single skin cuboid");
          var m = pose.pose();
          var min = new Vector3f(cube.minX, cube.minY, cube.minZ);
          var max = new Vector3f(cube.maxX, cube.maxY, cube.maxZ);
          var center = m.transformPosition(new Vector3f(min).add(max).div(32));
          var x = m.transformDirection(new Vector3f(1, 0, 0));
          var y = m.transformDirection(new Vector3f(0, 1, 0));
          var z = m.transformDirection(new Vector3f(0, 0, 1));
          var half = max.sub(min).div(32).mul(x.length(), y.length(), z.length());
          result[0] = new Box(center, x.normalize(), y.normalize(), z.normalize(), half);
        });
    return Objects.requireNonNull(result[0]);
  }
}
