package io.github.alittlemorecraft.endurance.hook;

import io.github.alittlemorecraft.endurance.ledge.HookClimb;
import io.github.alittlemorecraft.endurance.ledge.Ledges;
import io.github.alittlemorecraft.endurance.movement.StaminaReserve;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

@EventBusSubscriber(modid = "endurance")
public final class Hooks {
  private static final Map<ServerPlayer, Deployment> DEPLOYMENTS = new WeakHashMap<>();
  private static final TagKey<Block> FRAGILE = TagKey.create(Registries.BLOCK, id("fragile"));
  private static final TagKey<Block> NO_ANCHOR =
      TagKey.create(Registries.BLOCK, id("no_hook_anchor"));
  static final double CAST_SPEED = 1.8;
  static final double CONSTRAINT_TOLERANCE = 0.13;
  private static final Set<RelativeMovement> POSITION_CORRECTION =
      Set.of(
          RelativeMovement.X,
          RelativeMovement.Y,
          RelativeMovement.Z,
          RelativeMovement.X_ROT,
          RelativeMovement.Y_ROT);
  private static final double HEAD_GRAVITY = 0.035;
  // The rendered prongs reach about 0.13 blocks from the flight axis.
  private static final double HEAD_RADIUS = 0.13;
  private static final double DIAGONAL = Math.sqrt(0.5);
  private static final int FLIGHT_STEPS = 4;
  private static final double REEL_VISUAL_MARGIN = 0.09;
  private static final int INPUT_TIMEOUT = 8;
  private static HookGeometry geometry = new HookGeometry() {};

  private Hooks() {}

  static ResourceLocation id(String path) {
    return ResourceLocation.fromNamespaceAndPath("endurance", path);
  }

  public static HookGeometry geometry() {
    return geometry;
  }

  public static void setGeometry(HookGeometry adapter) {
    geometry = java.util.Objects.requireNonNull(adapter);
  }

  public static void use(ServerPlayer player, InteractionHand hand) {
    if (Ledges.hanging(player) || io.github.alittlemorecraft.endurance.rope.Ropes.gripping(player))
      return;
    if (DEPLOYMENTS.containsKey(player)) {
      clear(player, false);
      return;
    }
    ItemStack stack = player.getItemInHand(hand);
    if (!(stack.getItem() instanceof HookItem item)
        || !player.isAlive()
        || player.isSpectator()
        || player.isPassenger()) return;
    ServerLevel level = player.serverLevel();
    Vec3 origin = eye(player);
    Vec3 velocity =
        geometry.toWorldMotion(player, player.getLookAngle()).normalize().scale(CAST_SPEED);
    DEPLOYMENTS.put(
        player,
        new Deployment(
            level,
            hand,
            stack,
            BuiltInRegistries.ITEM.getKey(item.head()),
            item.range(stack, level),
            item.reelSpeed(stack, level),
            item.agilityLevel(stack, level),
            item.gentleTouch(stack, level) > 0,
            origin,
            velocity));
    level.playSound(
        null,
        player.blockPosition(),
        SoundEvents.FISHING_BOBBER_THROW,
        SoundSource.PLAYERS,
        0.65F,
        0.85F);
    send(player, DEPLOYMENTS.get(player));
  }

  public static double hangingRate(ServerPlayer player, double base) {
    Deployment deployment = controlled(player);
    return deployment != null && Grip.of(deployment.stack) == Grip.SOFT ? base * 0.8 : base;
  }

  public static boolean loadBearing(ServerPlayer player) {
    Deployment deployment = controlled(player);
    return deployment != null
        && deployment.anchor != null
        && deployment.anchor.valid(deployment.level)
        && !deployment.travelPoints.isEmpty()
        && loadBearing(player, deployment.travelPoints, deployment.length);
  }

  static boolean loadBearing(Player player, List<Vec3> points, double length) {
    return !player.getAbilities().flying && canJump(player, points, length);
  }

  static boolean canJump(Player player, List<Vec3> points, double length) {
    if (player.onGround() || !canUseRopeMovement(player)) return false;
    Vec3 position = eye(player);
    return points.getFirst().y > position.y + 0.1
        && RopePath.length(position, points) + CONSTRAINT_TOLERANCE >= length;
  }

  public static boolean anchored(ServerPlayer player) {
    return anchorIdentity(player) != null;
  }

  public static boolean boarding(ServerPlayer player) {
    var deployment = DEPLOYMENTS.get(player);
    return deployment != null && deployment.climb != null;
  }

  public static @Nullable Object anchorIdentity(ServerPlayer player) {
    Deployment deployment = controlled(player);
    return deployment != null && deployment.anchored() ? deployment : null;
  }

  public static void slip(ServerPlayer player) {
    Deployment deployment = controlled(player);
    if (deployment != null && deployment.anchored()) {
      deployment.length = Math.min(deployment.maximum, deployment.length + 0.07);
    }
  }

  public static void release(ServerPlayer player) {
    clear(player, true);
  }

  public static void recallFree(ServerPlayer player) {
    Deployment deployment = controlled(player);
    if (deployment != null && !deployment.anchored()) clear(player, false);
  }

  static void input(ServerPlayer player, HookNetwork.Controls controls) {
    Deployment deployment = controlled(player);
    if (deployment == null
        || !deployment.anchored()
        || deployment.climb != null
        || !deployment.reel.offer(controls)) return;
    if (controls.jump()
        && deployment.jump == null
        && !deployment.travelPoints.isEmpty()
        && canJump(player, deployment.travelPoints, deployment.length)) {
      // Validate before the next movement packet can include the locally predicted jump.
      Vec3 carried = player.getKnownMovement();
      if (carried.lengthSqr() < 1.0E-8) carried = player.getDeltaMovement();
      deployment.jump = new JumpIntent(player.getLookAngle(), carried);
    }
    deployment.steering = controls.steering();
    deployment.inputTick = player.tickCount;
  }

  public static void tick(ServerPlayer player) {
    Deployment deployment = DEPLOYMENTS.get(player);
    if (deployment == null) return;
    if (controlled(player) == null
        || !deployment.anchored()
            && !HookGeometry.loaded(deployment.level, BlockPos.containing(deployment.head))) {
      clear(player, false);
      return;
    }
    Vec3 position = eye(player);
    CollisionContext context = CollisionContext.of(player);
    boolean wasAnchored = deployment.anchored();
    if (!wasAnchored) {
      Vec3 start = deployment.previousEye;
      for (int step = 0; step < FLIGHT_STEPS && !deployment.anchored(); step++) {
        Vec3 endpoint = deployment.previousEye.lerp(position, (step + 1.0) / FLIGHT_STEPS);
        if (!updateHead(player, deployment, start, endpoint, context)) {
          if (DEPLOYMENTS.get(player) != deployment) return;
          // A free head can lose a bend between substeps. Reuse its last safe position.
          deployment.velocity = Vec3.ZERO;
          route(deployment, context, position, deployment.head);
          if (!recover(player, deployment, context, position)) return;
          break;
        }
        deployment.blocked = false;
        start = endpoint;
      }
    }
    if (deployment.anchored()
        && !updateAnchor(player, deployment, position, context, !wasAnchored)) {
      return;
    }
    deployment.previousEye = eye(player);
    send(player, deployment);
  }

  private static boolean updateHead(
      ServerPlayer player,
      Deployment deployment,
      Vec3 start,
      Vec3 position,
      CollisionContext context) {
    Vec3 head = deployment.head;
    deployment.velocity = deployment.velocity.add(0, -HEAD_GRAVITY / FLIGHT_STEPS, 0);
    Vec3 ballistic = head.add(deployment.velocity.scale(1.0 / FLIGHT_STEPS));
    HeadStep step = traceHead(deployment, deployment.rope, context, position, ballistic);
    if (step == null || step.path().distance(position, step.head()) > deployment.length) {
      // Keep the bends at the previous head position when a trial extends beyond the rope.
      RopePath path = deployment.rope.copy();
      if (!path.trace(
          WhaleHook.routing(geometry, deployment.level, 1),
          deployment.level,
          context,
          position,
          head)) return false;
      Vec3 pivot = path.fromHead(position);
      double available = deployment.length - path.distance(position, pivot);
      if (available < -CONSTRAINT_TOLERANCE) return false;
      double radius = Math.max(0, available);
      Vec3 constrained = RopePath.constrain(ballistic, pivot, radius);
      step = traceHead(deployment, path, context, position, constrained);
      if (!canCompleteConstrainedStep(deployment, start, position, context, step)) {
        Vec3 inward = RopePath.constrain(head, pivot, radius);
        step = traceHead(deployment, path, context, position, inward);
        if (!canCompleteConstrainedStep(deployment, start, position, context, step)) return false;
      }
      Vec3 lastBend = step.path().fromHead(position);
      deployment.velocity =
          RopePath.tangent(deployment.velocity, step.head().subtract(lastBend).normalize());
    }
    deployment.rope = step.path();
    deployment.head = step.head();
    return step.impact() == null || contact(player, deployment, step.impact());
  }

  private static boolean canCompleteConstrainedStep(
      Deployment deployment,
      Vec3 start,
      Vec3 end,
      CollisionContext context,
      @Nullable HeadStep step) {
    if (step == null) return false;
    double limit = deployment.length + CONSTRAINT_TOLERANCE;
    if (step.path().distance(end, step.head()) <= limit) return true;
    // A late catch can stop a fall that would otherwise take the eye beyond the chain's reach.
    // The anchored update still checks whether the player can move within the original limit.
    return step.impact() != null
        && canAnchor(deployment, step.impact())
        && step.path()
            .canReachFrom(
                WhaleHook.routing(geometry, deployment.level, 1),
                deployment.level,
                context,
                start,
                step.head(),
                limit);
  }

  private static @Nullable HeadStep traceHead(
      Deployment deployment,
      RopePath previous,
      CollisionContext context,
      Vec3 position,
      Vec3 target) {
    var impact = sweepHead(deployment.level, deployment.head, target, context);
    Vec3 head = impact == null ? target : impact.contact().world();
    if (head == null) return null;
    RopePath path = previous.copy();
    return path.trace(
            WhaleHook.routing(geometry, deployment.level, 1),
            deployment.level,
            context,
            position,
            head)
        ? new HeadStep(head, path, impact)
        : null;
  }

  private static @Nullable HookGeometry.Hit sweepHead(
      ServerLevel level, Vec3 from, Vec3 to, CollisionContext context) {
    Vec3 motion = to.subtract(from);
    if (motion.lengthSqr() < 1.0E-10) return null;
    Vec3 axis = motion.normalize();
    Vec3 reference = Math.abs(axis.y) < 0.95 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
    Vec3 across = axis.cross(reference).normalize().scale(HEAD_RADIUS);
    Vec3 perpendicular = axis.cross(across);
    Vec3 diagonal = across.add(perpendicular).scale(DIAGONAL);
    Vec3 otherDiagonal = across.subtract(perpendicular).scale(DIAGONAL);
    HookGeometry.Hit nearest = null;
    double earliest = Double.POSITIVE_INFINITY;
    for (Vec3 offset :
        List.of(
            Vec3.ZERO,
            across,
            across.reverse(),
            perpendicular,
            perpendicular.reverse(),
            diagonal,
            diagonal.reverse(),
            otherDiagonal,
            otherDiagonal.reverse())) {
      Vec3 start = from.add(offset);
      Vec3 end = to.add(offset);
      var hit =
          HookGeometry.Hit.first(
              start,
              motion,
              geometry.trace(level, start, end, context),
              WhaleHook.clip(level, start, end));
      if (hit == null) continue;
      double along = hit.along(start, motion);
      if (along == Double.NEGATIVE_INFINITY) {
        if (offset == Vec3.ZERO) return hit;
        continue;
      }
      if (along < earliest) {
        nearest = hit;
        earliest = along;
      }
    }
    return nearest;
  }

  private static boolean contact(
      ServerPlayer player, Deployment deployment, HookGeometry.Hit impact) {
    BlockPos block = impact.block();
    if (!canAnchor(deployment, impact)) {
      Vec3 normal = impact.normal();
      double speed = deployment.velocity.dot(normal);
      if (speed < 0) deployment.velocity = deployment.velocity.subtract(normal.scale(speed * 1.35));
      return true;
    }
    if (!(impact.contact() instanceof HookClimb.Surface)
        && deployment.level.getBlockState(block).is(FRAGILE)
        && !deployment.gentleTouch
        && player.getAbilities().mayBuild
        && deployment.level.mayInteract(player, block)) {
      deployment.level.destroyBlock(block, true, player);
      clear(player, true);
      return false;
    }
    deployment.anchor = impact.contact();
    deployment.localRotation = deployment.anchor.localRotation(deployment.velocity);
    deployment.velocity = Vec3.ZERO;
    deployment.stack.hurtAndBreak(
        1,
        player,
        deployment.hand == InteractionHand.MAIN_HAND
            ? EquipmentSlot.MAINHAND
            : EquipmentSlot.OFFHAND);
    if (deployment.stack.isEmpty()) {
      clear(player, true);
      return false;
    }
    deployment.level.playSound(null, block, SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS, 0.85F, 1);
    return true;
  }

  private static boolean canAnchor(Deployment deployment, HookGeometry.Hit impact) {
    if (!impact.contact().valid(deployment.level)) return false;
    if (impact.contact() instanceof HookClimb.Surface) return true;
    var state = deployment.level.getBlockState(impact.block());
    return !state.is(NO_ANCHOR) && ((HookItem) deployment.stack.getItem()).canAttach(state);
  }

  private static boolean route(
      Deployment deployment, CollisionContext context, Vec3 position, Vec3 target) {
    return deployment.rope.trace(
        WhaleHook.routing(geometry, deployment.level, 1),
        deployment.level,
        context,
        position,
        target);
  }

  private static boolean updateAnchor(
      ServerPlayer player,
      Deployment deployment,
      Vec3 position,
      CollisionContext context,
      boolean justCaught) {
    if (!deployment.anchor.valid(deployment.level)) {
      clear(player, true);
      return false;
    }
    Vec3 head = deployment.anchor.world();
    if (head == null
        || (head.distanceTo(deployment.head) > deployment.maximum
            && head.distanceTo(position) > deployment.maximum + CONSTRAINT_TOLERANCE)) {
      clear(player, true);
      return false;
    }
    deployment.head = head;
    // During boarding the chain is stowed. The transfer checks the carried body,
    // so crossing the lip above the old flank anchor cannot cancel a safe step.
    var climb = deployment.climb;
    if (climb != null
        && !geometry.blocked(deployment.level, position, head, context)
        && climb.advance(player, head)) {
      if (climb.landed()) clear(player, false);
      else deployment.anchor.movingPoint(0);
      return false;
    }
    boolean routed = route(deployment, context, position, head);
    if (climb != null) {
      // A turn, new obstruction or exhaustion can interrupt the transfer. Keep the same hook.
      deployment.climb = null;
      climb.release(player);
      deployment.length =
          Math.clamp(
              deployment.rope.distance(position, head), HookSwing.MIN_LENGTH, deployment.maximum);
    }
    if (justCaught) {
      deployment.length =
          Math.clamp(
              deployment.rope.distance(position, head), HookSwing.MIN_LENGTH, deployment.maximum);
    }
    if (player.tickCount - deployment.inputTick > INPUT_TIMEOUT) {
      deployment.reel.expire();
      deployment.jump = null;
      deployment.steering = false;
    }
    var jump = deployment.jump;
    deployment.jump = null;
    if (jump != null) {
      jump(player, deployment, jump);
      return false;
    }

    // Reforges adjust payout and charge hunger here for each individual travel step.
    deployment.reel.beginTick();
    boolean winding = false;
    boolean allowed = routed && canWind(player);
    HookNetwork.Controls input;
    while ((input = deployment.reel.poll()) != null) {
      double step = HookSwing.reelStep(input.in() && allowed, input.out(), deployment.reelSpeed);
      deployment.length = HookSwing.lengthAfterReel(deployment.length, deployment.maximum, step);
      winding = step < 0;
    }

    List<Vec3> points = deployment.rope.points(head);
    if (winding
        && canSwing(player)
        && RopePath.length(position, points) + CONSTRAINT_TOLERANCE >= deployment.length
        && position.distanceToSqr(points.getFirst()) < 2.25) {
      if (points.size() == 1 && deployment.anchor instanceof HookClimb.Surface surface) {
        deployment.climb = HookClimb.start(player, surface, head);
        if (deployment.climb != null) {
          deployment.travelPoints = List.of();
          hide(player, deployment);
          return false;
        }
      } else if (!deployment.rope.movingSurfacePivot(deployment.anchor)
          && Ledges.fromHook(player, points.getFirst())) {
        clear(player, false);
        return false;
      }
    }
    if (!routed) return recover(player, deployment, context, position);
    Vec3 correction =
        winding
            ? windCorrection(player, deployment, position, points)
            : correction(player, position, points, deployment.length);
    if (correction == null) {
      return recover(player, deployment, context, position);
    }
    deployment.blocked = false;
    // The local travel step already enforces the normal constraint before sending its position.
    // An exceptional correction, such as a late catch or moving ship, must retain swing velocity.
    correctPosition(player, correction);
    if (loadBearing(player, points, deployment.length)) {
      player.resetFallDistance();
      player.connection.aboveGroundTickCount = 0;
    }
    return true;
  }

  private static void correctPosition(ServerPlayer player, Vec3 correction) {
    if (correction.lengthSqr() >= CONSTRAINT_TOLERANCE * CONSTRAINT_TOLERANCE) {
      Vec3 target = player.position().add(correction);
      player.connection.teleport(
          target.x, target.y, target.z, player.getYRot(), player.getXRot(), POSITION_CORRECTION);
    }
  }

  private record Recovery(Vec3 motion, RopePath path, Vec3 eye, boolean routed, double distance) {
    boolean beyond(Deployment deployment) {
      return eye.distanceTo(deployment.head) > deployment.maximum + CONSTRAINT_TOLERANCE;
    }

    boolean betterThan(Recovery other, Deployment deployment) {
      if (beyond(deployment) != other.beyond(deployment)) return !beyond(deployment);
      if (routed != other.routed) return routed;
      return distance < other.distance;
    }
  }

  private static Recovery attempt(
      ServerPlayer player,
      Deployment deployment,
      CollisionContext context,
      Vec3 position,
      Vec3 motion) {
    var eye = position.add(geometry.toWorldMotion(player, motion));
    var path = deployment.rope.copy();
    boolean routed =
        path.trace(
            WhaleHook.routing(geometry, deployment.level, 1),
            deployment.level,
            context,
            eye,
            deployment.head);
    return new Recovery(motion, path, eye, routed, path.distance(eye, deployment.head));
  }

  private static boolean recover(
      ServerPlayer player, Deployment deployment, CollisionContext context, Vec3 position) {
    Vec3 pivot = deployment.rope.fromPlayer(deployment.head);
    double remaining = deployment.length - deployment.rope.distance(pivot, deployment.head);
    Vec3 pull = collideTowardPivot(player, position, pivot, remaining);
    Recovery best = attempt(player, deployment, context, position, pull);
    if (!best.routed() || best.distance() > deployment.length + HookSwing.TAUT_DISTANCE) {
      // Walking back across a rim can use more chain than the body can recover by pulling
      // towards the new pivot. Undo that step only where the whole player can still fit.
      Vec3 back = collideTowardPivot(player, position, deployment.previousEye, 0);
      Recovery previous = attempt(player, deployment, context, position, back);
      if (previous.betterThan(best, deployment)) best = previous;
    }
    // Even a perfectly straight chain must span the endpoints. A provisional detour
    // cannot prove the limit was exceeded when a whale turns or a bend changes sides.
    boolean beyond = best.beyond(deployment);
    if (beyond && deployment.blocked) {
      clear(player, true);
      return false;
    }
    deployment.blocked = beyond;
    deployment.rope = best.path();
    // Never pay out to an incomplete route. A real bend or a body blocked against a wall
    // can require more chain than was reeled out, even though the tier still has room.
    if (best.routed() && best.distance() > deployment.length) {
      deployment.length = Math.min(deployment.maximum, best.distance());
    }
    if (best.routed() || best.distance() < deployment.rope.distance(position, deployment.head)) {
      correctPosition(player, best.motion());
    }
    if (deployment.anchored()
        && loadBearing(player, deployment.rope.points(deployment.head), deployment.length)) {
      player.resetFallDistance();
      player.connection.aboveGroundTickCount = 0;
    }
    return true;
  }

  static boolean canWind(Player player) {
    return player.onGround() || player.isCreative() || !StaminaReserve.get(player).isDepleted();
  }

  private static boolean canUseRopeMovement(Player player) {
    return !player.isPassenger()
        && !player.isInWaterOrBubble()
        && !player.isFallFlying()
        && !player.isSpectator();
  }

  static boolean canSwing(Player player) {
    return !player.getAbilities().flying && canUseRopeMovement(player);
  }

  private static void jump(ServerPlayer player, Deployment deployment, JumpIntent jump) {
    Ledges.hookJump(player);
    player.setDeltaMovement(HookSwing.jump(jump.carried(), jump.view(), deployment.agilityLevel));
    player.hurtMarked = true;
    player.resetFallDistance();
    clear(player, false);
  }

  private static @Nullable Vec3 windCorrection(
      Player player, Deployment deployment, Vec3 eye, List<Vec3> points) {
    Vec3 pivot = points.getFirst();
    double available = deployment.length - RopePath.length(pivot, points);
    Vec3 clipped = collideTowardPivot(player, eye, pivot, available);
    Vec3 reached = eye.add(geometry.toWorldMotion(player, clipped));
    double reachedLength = RopePath.length(reached, points);
    if (deployment.rope.movingSurfacePivot(deployment.anchor)
        && pivot.y > eye.y
        && reachedLength > deployment.length + HookSwing.TAUT_DISTANCE) {
      // A diagonal pull into the flank can be blocked even when the vertical step is clear.
      Vec3 target = RopePath.constrain(eye, pivot, Math.max(0, available));
      Vec3 above = new Vec3(eye.x, pivot.y, eye.z);
      Vec3 lift = collideTowardPivot(player, eye, above, pivot.y - target.y);
      double liftedLength = RopePath.length(eye.add(geometry.toWorldMotion(player, lift)), points);
      if (liftedLength < reachedLength) {
        clipped = lift;
        reachedLength = liftedLength;
      }
    }
    if (reachedLength > deployment.maximum + CONSTRAINT_TOLERANCE) return null;
    if (reachedLength > deployment.length + HookSwing.TAUT_DISTANCE) {
      // Stop winding at a blocked ledge without accumulating slack in the correction tolerance.
      if (clipped.lengthSqr() < CONSTRAINT_TOLERANCE * CONSTRAINT_TOLERANCE) {
        reachedLength = RopePath.length(eye, points);
      }
      deployment.length = Math.min(deployment.maximum, reachedLength);
    }
    return clipped;
  }

  static @Nullable Vec3 correction(Player player, Vec3 eye, List<Vec3> points, double length) {
    Vec3 pivot = points.getFirst();
    double available = length - RopePath.length(pivot, points);
    if (available < -CONSTRAINT_TOLERANCE) return null;
    Vec3 clipped = collideTowardPivot(player, eye, pivot, available);
    Vec3 reached = eye.add(geometry.toWorldMotion(player, clipped));
    return reached.distanceTo(pivot) <= available + CONSTRAINT_TOLERANCE ? clipped : null;
  }

  private static Vec3 collideTowardPivot(Player player, Vec3 eye, Vec3 pivot, double available) {
    if (eye.distanceTo(pivot) <= available + HookSwing.TAUT_DISTANCE) return Vec3.ZERO;
    Vec3 target = RopePath.constrain(eye, pivot, Math.max(0, available));
    Vec3 local = geometry.toPlayerMotion(player, target.subtract(eye));
    Vec3 clipped =
        Entity.collideBoundingBox(
            player, local, player.getBoundingBox(), player.level(), List.of());
    return WhaleHook.restrict(player, clipped);
  }

  static void prepareTravel(
      Player player,
      List<Vec3> points,
      double length,
      double reelStep,
      Vec3 pivotMotion,
      boolean stabilize) {
    Vec3 pivot = points.getFirst();
    Vec3 motion = geometry.toWorldMotion(player, player.getDeltaMovement());
    double radius = Math.max(0, length - RopePath.length(pivot, points));
    // The chain becomes taut relative to the pivot at the start of this step.
    Vec3 offset = eye(player).subtract(pivot).add(pivotMotion);
    Vec3 adjusted =
        HookSwing.prepareTravel(
            motion.subtract(pivotMotion), offset, radius, reelStep, !player.onGround(), stabilize);
    player.setDeltaMovement(geometry.toPlayerMotion(player, adjusted.add(pivotMotion)));
  }

  static void finishTravel(Player player, List<Vec3> points, double length, Vec3 pivotMotion) {
    Vec3 correction = correction(player, eye(player), points, length);
    if (correction == null) return;
    if (correction.lengthSqr() > 1.0E-8) player.setPos(player.position().add(correction));
    Vec3 pivot = points.getFirst();
    Vec3 motion = geometry.toWorldMotion(player, player.getDeltaMovement());
    double radius = Math.max(0, length - RopePath.length(pivot, points));
    Vec3 retained =
        HookSwing.keepTangent(motion.subtract(pivotMotion), eye(player).subtract(pivot), radius)
            .add(pivotMotion);
    player.setDeltaMovement(geometry.toPlayerMotion(player, retained));
  }

  public static void beforeServerTravel(ServerPlayer player) {
    Deployment deployment = serverSwing(player);
    if (deployment != null)
      prepareTravel(
          player,
          deployment.travelPoints,
          deployment.length,
          0,
          deployment.pivotMotion,
          !deployment.steering && Grip.of(deployment.stack) == Grip.STABILIZING);
  }

  public static void afterServerTravel(ServerPlayer player) {
    Deployment deployment = serverSwing(player);
    if (deployment != null)
      finishTravel(player, deployment.travelPoints, deployment.length, deployment.pivotMotion);
  }

  private static @Nullable Deployment serverSwing(ServerPlayer player) {
    Deployment deployment = controlled(player);
    return deployment != null && !deployment.travelPoints.isEmpty() && canSwing(player)
        ? deployment
        : null;
  }

  static Vec3 eye(Player player) {
    return geometry.toWorld(player, player.getEyePosition());
  }

  static Vec3 world(Player player, Vec3 local) {
    return geometry.toWorld(player, local);
  }

  private static @Nullable Deployment controlled(ServerPlayer player) {
    Deployment deployment = DEPLOYMENTS.get(player);
    if (deployment == null
        || !player.isAlive()
        || player.isSpectator()
        || player.level() != deployment.level
        || deployment.stack.isEmpty()) return null;
    if (player.getItemInHand(deployment.hand) != deployment.stack) {
      InteractionHand otherHand =
          deployment.hand == InteractionHand.MAIN_HAND
              ? InteractionHand.OFF_HAND
              : InteractionHand.MAIN_HAND;
      if (player.getItemInHand(otherHand) != deployment.stack) return null;
      deployment.hand = otherHand;
    }
    return deployment;
  }

  private static void send(ServerPlayer player, Deployment deployment) {
    List<Vec3> points = deployment.rope.points(deployment.head);
    // Both travel ticks use the last routed rope. The server retraces it at the accepted position.
    Vec3 supportReach = null;
    var moving = deployment.rope.movingPoints(deployment.anchor);
    if (deployment.anchored()) {
      deployment.pivotMotion =
          !player.onGround() && !moving.isEmpty() && moving.getFirst().index() == 0
              ? moving.getFirst().motion()
              : Vec3.ZERO;
      deployment.travelPoints = points;
      // Predicted and interpolated players can both be out of step with a moving pivot.
      if (loadBearing(player, points, deployment.length - REEL_VISUAL_MARGIN)) {
        supportReach = points.getFirst().subtract(eye(player)).normalize();
      }
    }
    HookNetwork.snapshot(
        player,
        new HookNetwork.Snapshot(
            player.getId(),
            deployment.level.dimension().location(),
            deployment.hand,
            deployment.headItem,
            points,
            moving,
            deployment.localRotation,
            deployment.anchored(),
            deployment.length,
            deployment.velocity,
            supportReach,
            deployment.reel.acknowledged()));
  }

  private static void clear(ServerPlayer player, boolean broken) {
    Deployment deployment = DEPLOYMENTS.remove(player);
    if (deployment == null) return;
    if (player.level() == deployment.level) {
      if (deployment.climb != null) deployment.climb.release(player);
      else hide(player, deployment);
      if (broken) {
        deployment.level.playSound(
            null,
            player.blockPosition(),
            SoundEvents.CHAIN_BREAK,
            SoundSource.PLAYERS,
            0.9F,
            0.95F);
      }
    }
  }

  private static void hide(ServerPlayer player, Deployment deployment) {
    HookNetwork.snapshot(
        player,
        new HookNetwork.Snapshot(
            player.getId(),
            deployment.level.dimension().location(),
            deployment.hand,
            deployment.headItem,
            List.of(),
            List.of(),
            null,
            false,
            0,
            Vec3.ZERO,
            null,
            deployment.reel.acknowledged()));
  }

  @SubscribeEvent
  public static void death(LivingDeathEvent event) {
    if (event.getEntity() instanceof ServerPlayer player) clear(player, false);
  }

  @SubscribeEvent
  public static void leave(PlayerEvent.PlayerLoggedOutEvent event) {
    if (event.getEntity() instanceof ServerPlayer player) clear(player, false);
  }

  @SubscribeEvent
  public static void changeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
    if (event.getEntity() instanceof ServerPlayer player) clear(player, false);
  }

  private record JumpIntent(Vec3 view, Vec3 carried) {}

  private record HeadStep(Vec3 head, RopePath path, @Nullable HookGeometry.Hit impact) {}

  private static final class Deployment {
    private final ServerLevel level;
    private InteractionHand hand;
    private final ItemStack stack;
    private final ResourceLocation headItem;
    private final double maximum;
    private final double reelSpeed;
    private final int agilityLevel;
    private final boolean gentleTouch;
    private RopePath rope = new RopePath();
    private List<Vec3> travelPoints = List.of();
    private Vec3 head;
    private Vec3 previousEye;
    private Vec3 velocity;
    private @Nullable HookGeometry.Attachment anchor;
    private @Nullable HookClimb climb;
    private @Nullable Quaternionf localRotation;
    private double length;
    private int inputTick = -INPUT_TIMEOUT;
    private final HookReel reel = new HookReel();
    private boolean blocked;
    private boolean steering;
    private Vec3 pivotMotion = Vec3.ZERO;
    private @Nullable JumpIntent jump;

    private Deployment(
        ServerLevel level,
        InteractionHand hand,
        ItemStack stack,
        ResourceLocation headItem,
        double maximum,
        double reelSpeed,
        int agilityLevel,
        boolean gentleTouch,
        Vec3 head,
        Vec3 velocity) {
      this.level = level;
      this.hand = hand;
      this.stack = stack;
      this.headItem = headItem;
      this.maximum = maximum;
      this.reelSpeed = reelSpeed;
      this.agilityLevel = agilityLevel;
      this.gentleTouch = gentleTouch;
      this.head = head;
      previousEye = head;
      this.velocity = velocity;
      length = maximum;
    }

    boolean anchored() {
      return anchor != null;
    }
  }
}
