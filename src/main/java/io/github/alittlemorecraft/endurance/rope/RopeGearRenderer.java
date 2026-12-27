package io.github.alittlemorecraft.endurance.rope;

import io.github.alittlemorecraft.endurance.hook.HookClient;
import io.github.alittlemorecraft.endurance.hook.RopeHand;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;

final class RopeGearRenderer {
  static void register(ModelEvent.RegisterAdditional event) {
    for (var item :
        List.of(
            RopeItems.TROLLEY,
            RopeItems.REINFORCED_TROLLEY,
            RopeItems.STOPPER,
            RopeItems.COPPER_STOPPER)) event.register(model(item.get()));
  }

  private static ModelResourceLocation model(Item item) {
    return ModelResourceLocation.standalone(
        BuiltInRegistries.ITEM.getKey(item).withPrefix("rope/"));
  }

  private static final Vec3 UP = new Vec3(0, 1, 0);
  private static final Vec3 EAST = new Vec3(1, 0, 0);
  private final RopeMesh mesh;
  private final RenderLevelStageEvent frame;

  private record Device(Item item, Vec3 at, Vec3 tangent, boolean pulley) {}

  private final List<Device> devices = new ArrayList<>();

  private record Wrench(Player owner, ItemStack item, Vec3 pin, WrenchPose pose) {}

  private final List<Wrench> wrenches = new ArrayList<>();
  private RopeGrips gripped;

  RopeGearRenderer(RopeMesh mesh, RenderLevelStageEvent frame) {
    this.frame = frame;
    this.mesh = mesh;
  }

  private static Vec3 point(List<Vec3> points, double index) {
    int a = (int) index;
    return points.get(a).lerp(points.get((int) Math.ceil(index)), index - a);
  }

  private static Vec3 tangent(List<Vec3> points, double index) {
    Vec3 along =
        point(points, Math.min(points.size() - 1, index + .65))
            .subtract(point(points, Math.max(0, index - .65)))
            .normalize();
    return along.lengthSqr() < .01 ? UP : along;
  }

  void stopper(List<Vec3> points, int index, RopeLine.Stopper kind) {
    devices.add(
        new Device(RopeItems.stopper(kind), points.get(index), tangent(points, index), false));
  }

  void rider(
      Player player,
      float partial,
      RopeNetwork.Hold state,
      List<Vec3> points,
      float load,
      double index) {
    if (index < 0 || index > points.size() - 1 || player.isInvisible()) return;
    Vec3 pin = state.anchor() == null ? point(points, index) : state.anchor();
    Vec3 along = tangent(points, index);
    var game = Minecraft.getInstance();
    boolean local =
        player == game.player && game.options.getCameraType().isFirstPerson() && !state.resting();
    int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
    if (state.mode() == RiderState.Mode.TROLLEY) {
      var trolley =
          new Device(
              (state.reinforcedTrolley() ? RopeItems.REINFORCED_TROLLEY : RopeItems.TROLLEY).get(),
              pin,
              along,
              true);
      devices.add(trolley);
      if (local)
        gripped =
            TrolleyPose.at(pin, along, state.reinforcedTrolley())
                .contacts(player.getViewYRot(partial));
    } else if (state.mode() == RiderState.Mode.WRENCH) {
      mesh.wrench(index, (center, axis) -> wrench(player, side, local, center, axis, partial));
    }
    if (!state.tether() || RopeClient.insideRider(player, partial)) return;
    boolean reinforced = state.reinforcedTether();
    int metal = reinforced ? 0xff2d9595 : 0xffdce2df;
    var belt = belt(player, partial, reinforced);
    double width = belt.width();
    Vec3 left = belt.left();
    Vec3 front = belt.front();
    Vec3 start = belt.clip(side);
    if (state.anchor() != null) {
      Vec3 axis = along.cross(Math.abs(along.y) > .9 ? EAST : UP).normalize();
      mesh.eye(pin, axis, axis.cross(along), .112, metal);
      Vec3 toward = start.subtract(pin);
      Vec3 onEye = pin.add(toward.subtract(along.scale(toward.dot(along))).normalize().scale(.11));
      Vec3 clearance =
          RopeMesh.tetherExit(belt.waist(), left, side, width)
              .add(belt.up().scale(-.04 * width))
              .add(0, left.y * side * width * .55, 0);
      mesh.strand(
          state.mode() == RiderState.Mode.TETHER
              ? List.of(start, clearance, onEye)
              : slack(start, clearance, onEye));
      return;
    }
    mesh.tether(
        strand -> {
          var eye = TetherEye.on(strand, index, along, state.mode());
          var onEye = eye.draw(mesh, start, metal);
          Vec3 clearance = start.add(left.scale(side * width * .21)).add(front.scale(width * .13));
          if (state.mode() == RiderState.Mode.TETHER) mesh.strap(List.of(start, clearance, onEye));
          else if (state.mode() == RiderState.Mode.TROLLEY && load < 1) {
            var elbow = belt.outsideArm(clearance.lerp(onEye, .38).add(0, -.16, 0), pin, side);
            var wrist = belt.outsideArm(clearance.lerp(onEye, .84), pin, side);
            var rest = clearance.lerp(onEye, .38).add(0, -.21, 0);
            elbow = elbow.lerp(rest, load);
            wrist = wrist.lerp(rest.lerp(onEye, .74), load);
            mesh.strap(List.of(start, clearance.add(0, -.09, 0), elbow, wrist, onEye));
          } else mesh.strap(slack(start, clearance, onEye));
        });
  }

  private static List<Vec3> slack(Vec3 start, Vec3 clearance, Vec3 onEye) {
    return List.of(
        start, clearance.add(0, -.09, 0), clearance.lerp(onEye, .38).add(0, -.21, 0), onEye);
  }

  private void wrench(Player player, int side, boolean local, Vec3 pin, Vec3 along, float partial) {
    var item = player.getMainHandItem();
    if (!ClimbingGear.wrench(item)) item = player.getOffhandItem();
    // The mounted tool stays on the line even after the rider switches slots.
    if (!ClimbingGear.wrench(item))
      item = new ItemStack(BuiltInRegistries.ITEM.get(ClimbingGear.WRENCH));
    var pose = RopeClient.wrenchPose(player, pin, along, partial);
    wrenches.add(new Wrench(player, item, pin, pose));
    if (local) gripped = pose.grips(side);
  }

  void equipped(Player p, float partial) {
    if (p.isInvisible() || p.isSpectator() || p.isSleeping() || RopeClient.insideRider(p, partial))
      return;
    var worn = ClimbingGear.worn(p);
    if (worn.isEmpty()) return;
    belt(p, partial, worn.is(RopeItems.REINFORCED_TETHER.get()));
  }

  private TetherBelt belt(Player player, float partial, boolean reinforced) {
    int metal = reinforced ? 0xff2d9595 : 0xffdce2df;
    boolean local = player == frame.getCamera().getEntity() && !frame.getCamera().isDetached();
    var body = local ? RopeClient.firstPersonBody() : HookClient.torso(player.getId());
    var camera = frame.getCamera().getPosition();
    TetherBelt belt;
    boolean legs = body != null && body.leftLeg() != null && body.rightLeg() != null;
    if (body == null) {
      // Vanilla first person has no body pass. Keep the clip on the actual player.
      var feet = RopeClient.visualFeet(player, partial);
      var at = Ropes.waist(player, feet == null ? player.getPosition(partial) : feet);
      var across = EAST.yRot((float) -Math.toRadians(player.getViewYRot(partial)));
      belt = new TetherBelt(at, across, UP, across.cross(UP), player.getBbWidth());
    } else {
      belt = TetherBelt.posed(body.torso(), camera);
      if (legs)
        belt =
            belt.clearHips(
                TetherBelt.leg(body.leftLeg(), camera, 0, 0, -2.25f),
                TetherBelt.leg(body.rightLeg(), camera, 0, 0, -2.25f));
    }
    var waist = belt.waist();
    var left = belt.left();
    var front = belt.front();
    var up = belt.up();
    double width = belt.width();
    int strap = reinforced ? 0xff394351 : 0xff9e532f;
    Vec3 frontEdge = belt.frontEdge();
    boolean frontOnly = local && body == null;
    if (frontOnly) {
      var half = left.scale(width * .45);
      mesh.beam(frontEdge.subtract(half), frontEdge.add(half), front, up, width * .065, strap);
    } else mesh.waistband(waist, left, front, up, width, belt.extension(), strap);
    for (int sign : new int[] {1, -1}) {
      if (reinforced && (sign > 0 || !frontOnly)) {
        var trim =
            sign > 0
                ? frontEdge.add(front.scale(width * .067))
                : waist.subtract(front.scale(width * .377));
        Vec3 half = left.scale(width * .45);
        mesh.beam(trim.subtract(half), trim.add(half), front, up, width * .018, metal);
      }
      Vec3 loop, inner;
      if (!legs) {
        var thigh = frontEdge.subtract(up.scale(width * .37));
        loop = thigh.add(left.scale(sign * width * .37));
        inner = thigh.add(left.scale(sign * width * .03));
      } else {
        var thigh = sign > 0 ? body.leftLeg() : body.rightLeg();
        float drop = player.isCrouching() ? 3.8f : 1.9f;
        loop = TetherBelt.leg(thigh, camera, sign * 1.65f, drop, -2.96f);
        inner = TetherBelt.leg(thigh, camera, -sign * 1.65f, drop, -2.96f);
      }
      Vec3 top = frontEdge.add(left.scale(sign * width * .14));
      Vec3 cross = top.subtract(loop).cross(front).normalize();
      mesh.beam(loop, top, front, cross, width * .045, reinforced ? metal : strap);
      mesh.beam(loop, inner, front, up, width * .04, strap);
    }
    mesh.eye(frontEdge.add(front.scale(width * .078)), left, up, width * .11, 0xffdce2df);
    return belt;
  }

  // Switching the block atlas in the middle of the rope batch would invalidate its vertex sink.
  void finish(RenderLevelStageEvent event) {
    if (devices.isEmpty() && wrenches.isEmpty()) return;
    if (gripped != null) RopeHand.followGrips(event, gripped.left(), gripped.right(), false);
    var game = Minecraft.getInstance();
    var stack = event.getPoseStack();
    var buffers = game.renderBuffers().bufferSource();
    for (var wrench : wrenches) {
      var delta = wrench.pin.subtract(event.getCamera().getPosition());
      stack.pushPose();
      try {
        stack.translate(delta.x, delta.y, delta.z);
        stack.mulPose(wrench.pose.rotation());
        stack.translate(-WrenchPose.X, -WrenchPose.Y, 0);
        var renderer = game.getItemRenderer();
        renderer.render(
            wrench.item,
            ItemDisplayContext.NONE,
            false,
            stack,
            buffers,
            LevelRenderer.getLightColor(game.level, BlockPos.containing(wrench.pin)),
            OverlayTexture.NO_OVERLAY,
            renderer.getModel(wrench.item, game.level, wrench.owner, wrench.owner.getId()));
      } finally {
        stack.popPose();
      }
    }
    for (var device : devices) {
      Vec3 delta = device.at.subtract(event.getCamera().getPosition());
      var axis = device.tangent.toVector3f();
      stack.pushPose();
      try {
        stack.translate(delta.x, delta.y, delta.z);
        if (device.pulley) {
          var trolley =
              TrolleyPose.at(
                  device.at, device.tangent, device.item == RopeItems.REINFORCED_TROLLEY.get());
          stack.mulPose(trolley.rotation());
          stack.translate(0, TrolleyPose.OFFSET, 0);
        } else {
          stack.mulPose(new Quaternionf().rotationTo(0, 0, 1, axis.x, axis.y, axis.z));
          stack.translate(0, -.09, 0);
        }
        int light = LevelRenderer.getLightColor(game.level, BlockPos.containing(device.at));
        game.getItemRenderer()
            .render(
                new ItemStack(device.item),
                ItemDisplayContext.NONE,
                false,
                stack,
                buffers,
                light,
                OverlayTexture.NO_OVERLAY,
                game.getModelManager().getModel(model(device.item)));
      } finally {
        stack.popPose();
      }
    }
  }
}
