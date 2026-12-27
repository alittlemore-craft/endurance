package io.github.alittlemorecraft.endurance.hook;

import io.github.alittlemorecraft.endurance.ledge.LedgeAnimation;
import io.github.alittlemorecraft.endurance.ledge.LedgePlayerPose;
import io.github.alittlemorecraft.endurance.movement.glider.GliderFlight;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.phys.Vec3;

/** Client pose of the hand supporting a player's weight on the chain. */
public final class HookHangingPose {
  private static final int SLACK_GRACE_TICKS = 4;
  private static final Map<AbstractClientPlayer, State> STATES = new WeakHashMap<>();

  private HookHangingPose() {}

  /** World-space reach and blend weight for native and optional animation providers. */
  public record ArmPose(
      HumanoidArm arm, Vec3 reach, float weight, @Nullable LedgeAnimation ledge, Vec3 modelScale) {
    public ArmPose(HumanoidArm arm, Vec3 reach, float weight) {
      this(arm, reach, weight, null, Vec3.ZERO);
    }
  }

  public static @Nullable ArmPose sample(AbstractClientPlayer player, float partialTick) {
    State state = STATES.get(player);
    var frame = HookClient.anchoredFrame(player);
    if (frame == null && state == null) return null;
    InteractionHand hand = frame != null ? HookClient.visualHand(player, frame) : state.hand;
    var held = player.getItemInHand(hand);
    if (!(held.getItem() instanceof HookItem hook)
        || (frame == null ? state.hook != hook : !HookClient.deployed(player, held))) {
      STATES.remove(player);
      return null;
    }
    if (nativeAction(player, hand)) {
      STATES.remove(player);
      return null;
    }

    boolean hanging =
        frame != null
            && !player.isSleeping()
            && !player.isSwimming()
            && !player.onGround()
            && Hooks.canSwing(player);
    Vec3 target = hanging ? frame.snapshot().supportReach() : null;
    if (state == null) {
      if (target == null) return null;
      state = new State(hand, hook, player.tickCount - 1, target);
      STATES.put(player, state);
    }
    if (state.tick != player.tickCount) {
      state.previousWeight = state.weight;
      state.previousReach = state.reach;
      if (target != null) {
        state.reach = target;
        state.lastSupportedTick = player.tickCount;
      }
      state.weight =
          blend(
              state.weight,
              player.tickCount - state.tick,
              hanging,
              player.tickCount - state.lastSupportedTick);
      state.tick = player.tickCount;
    }
    state.hand = hand;
    float weight = Mth.lerp(partialTick, state.previousWeight, state.weight);
    if (weight <= 0) {
      if (state.weight == 0) STATES.remove(player);
      return null;
    }
    HumanoidArm arm =
        hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
    return new ArmPose(arm, state.previousReach.lerp(state.reach, partialTick).normalize(), weight);
  }

  static float blend(float weight, int elapsed, boolean hanging, int ticksSinceSupport) {
    // Movement packets can briefly arrive ahead of the corresponding ship positions.
    boolean supported = hanging && ticksSinceSupport <= SLACK_GRACE_TICKS;
    float step = Mth.clamp(elapsed, 1, 4) * 0.25F;
    return Mth.clamp(weight + (supported ? step : -step), 0, 1);
  }

  private static boolean nativeAction(AbstractClientPlayer player, InteractionHand hand) {
    if (!player.isAlive() || GliderFlight.isOpen(player) || player.isAutoSpinAttack()) return true;
    if (player.swinging && player.swingingArm == hand) return true;
    if (player.isUsingItem()) {
      if (player.getUsedItemHand() == hand) return true;
      switch (player.getUseItem().getUseAnimation()) {
        case BOW, CROSSBOW, SPEAR, SPYGLASS, CUSTOM -> {
          return true;
        }
        default -> {}
      }
    }
    var other =
        player.getItemInHand(
            hand == InteractionHand.MAIN_HAND
                ? InteractionHand.OFF_HAND
                : InteractionHand.MAIN_HAND);
    return other.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(other);
  }

  public static Runnable thirdPerson(
      AbstractClientPlayer player, PlayerModel<?> model, float partialTick, ArmPose pose) {
    if (pose.ledge() != null)
      return LedgePlayerPose.apply(
          model,
          pose.ledge(),
          pose.modelScale(),
          io.github.alittlemorecraft.endurance.rope.RopeClient.cameraFeet(player, partialTick)
              != null,
          io.github.alittlemorecraft.endurance.rope.RopeClient.hanging(player));
    return applyArm(player, model, partialTick, pose);
  }

  private static Runnable applyArm(
      AbstractClientPlayer player, PlayerModel<?> model, float partialTick, ArmPose pose) {
    boolean right = pose.arm() == HumanoidArm.RIGHT;
    ModelPart arm = right ? model.rightArm : model.leftArm;
    ModelPart sleeve = right ? model.rightSleeve : model.leftSleeve;
    var originalArm = new ArmRotation(arm);
    var originalSleeve = new ArmRotation(sleeve);
    float yaw = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
    Vec3 reach = pose.reach().yRot(yaw);
    double outward = right ? Math.min(reach.x, -0.23) : Math.max(reach.x, 0.23);
    reach = new Vec3(outward, -Math.max(reach.y, 0.28), -reach.z).normalize();
    float pitch = -Mth.PI - (float) Math.asin(reach.z);
    float roll = (float) Math.atan2(reach.x, -reach.y);
    arm.xRot = Mth.lerp(pose.weight(), arm.xRot, pitch);
    arm.yRot = Mth.lerp(pose.weight(), arm.yRot, 0);
    arm.zRot = Mth.lerp(pose.weight(), arm.zRot, roll);
    sleeve.xRot = arm.xRot;
    sleeve.yRot = arm.yRot;
    sleeve.zRot = arm.zRot;
    return () -> {
      originalArm.restore(arm);
      originalSleeve.restore(sleeve);
    };
  }

  private record ArmRotation(float x, float y, float z) {
    private ArmRotation(ModelPart part) {
      this(part.xRot, part.yRot, part.zRot);
    }

    private void restore(ModelPart part) {
      part.xRot = x;
      part.yRot = y;
      part.zRot = z;
    }
  }

  private static final class State {
    private InteractionHand hand;
    private final HookItem hook;
    private int tick;
    private int lastSupportedTick;
    private float previousWeight;
    private float weight;
    private Vec3 previousReach;
    private Vec3 reach;

    private State(InteractionHand hand, HookItem hook, int tick, Vec3 reach) {
      this.hand = hand;
      this.hook = hook;
      this.tick = tick;
      this.previousReach = reach;
      this.reach = reach;
    }
  }
}
