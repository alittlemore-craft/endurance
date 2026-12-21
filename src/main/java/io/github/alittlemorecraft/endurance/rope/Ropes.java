package io.github.alittlemorecraft.endurance.rope;

import io.github.alittlemorecraft.endurance.hook.Hooks;
import io.github.alittlemorecraft.endurance.hook.RopePath;
import io.github.alittlemorecraft.endurance.ledge.Ledges;
import io.github.alittlemorecraft.endurance.movement.StaminaApi;
import io.github.alittlemorecraft.endurance.movement.StaminaReserve;
import io.github.alittlemorecraft.endurance.rope.RopeNetwork.Action;
import io.github.alittlemorecraft.endurance.rope.RopeNetwork.Input;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "endurance")
public final class Ropes {
  private static final Map<ServerPlayer, Grip> GRIPS = new WeakHashMap<>();
  private static final Map<ServerPlayer, Work> WORK = new WeakHashMap<>();

  private Ropes() {}

  private enum Operation {
    REEL,
    BASE,
    HEAD,
    TAIL
  }

  private static final class Work {
    final RopeLine line;
    final InteractionHand hand;
    final Operation action;
    final boolean hanging;
    final ItemStack stack;
    int heard;
    int next;

    Work(RopeLine line, InteractionHand hand, Operation action, ServerPlayer player) {
      this.line = line;
      this.hand = hand;
      this.action = action;
      hanging = suspended(player);
      stack = player.getItemInHand(hand);
      heard = player.tickCount;
      next = heard + 4;
    }
  }

  private static final class Grip {
    RopeLine line;
    double index;
    int keys, heard;
    Vec3 velocity = Vec3.ZERO;
    final RopePath path = new RopePath();
    final RopePath otherPath = new RopePath();
    RopeCarry carry;
    Vec3 lastFeet;
    double walked;
    boolean climbing;
    boolean flying;
    final RopeTraversal traversal = new RopeTraversal();
    int windup = -1, lastHeld;
    InteractionHand throwingHand;
    ItemStack heldItem;

    Grip(RopeLine line, double index) {
      this.line = line;
      this.index = index;
    }

    boolean loose() {
      return index == Math.rint(index) && line.loose((int) index);
    }
  }

  public static boolean gripping(Player player) {
    return player.level().isClientSide() ? RopeClient.gripping(player) : GRIPS.containsKey(player);
  }

  public static boolean preventsSprint(Player player) {
    return gripping(player) || player.isHolding(RopeItems.ROPE.get());
  }

  public static boolean suspended(Player player) {
    if (player.level().isClientSide()) return RopeClient.suspended(player);
    var grip = GRIPS.get(player);
    return grip != null && grip.carry == null;
  }

  /** Current server-side selection for inspection by tools such as a rope length overlay. */
  public record Selection(java.util.UUID line, int revision, double index, int units) {}

  public static java.util.Optional<Selection> target(ServerPlayer player) {
    var eye = player.getEyePosition();
    var range = player.blockInteractionRange();
    var hit = trace(player, range);
    if (hit.getType() != HitResult.Type.MISS) {
      range = eye.distanceTo(hit.getLocation());
      if (player.level().getBlockState(hit.getBlockPos()).is(RopeItems.PITON.get())) range += .24;
    }
    Selection best = null;
    double depth = Double.POSITIVE_INFINITY;
    for (var line : RopeRoutes.get(player.serverLevel()).lines.values()) {
      if (!near(line, player)) continue;
      var aim = RopeTarget.aim(eye, player.getLookAngle(), range, line.points);
      if (aim == null || aim.distance() >= depth) continue;
      best = new Selection(line.id, line.revision, aim.index(), line.units());
      depth = aim.distance();
    }
    return java.util.Optional.ofNullable(best);
  }

  public static double cost(ServerPlayer player) {
    var grip = GRIPS.get(player);
    if (grip == null || grip.carry != null) return 0;
    return grip.climbing ? 3 : 1.5;
  }

  static boolean flying(Player player) {
    return player.getAbilities().flying && player.isCreative();
  }

  private static boolean grounded(ServerPlayer player) {
    return !player.level().noCollision(player, player.getBoundingBox().move(0, -.04, 0));
  }

  static boolean wrap(BlockState state) {
    return state.is(BlockTags.LOGS) || state.is(BlockTags.FENCES) || state.is(BlockTags.WALLS);
  }

  private static boolean supported(ServerLevel level, RopeLine.Support s) {
    BlockState state = level.getBlockState(s.block());
    if (s.kind() == RopeLine.Kind.KNOT) return wrap(state);
    return state.isFaceSturdy(level, s.block(), s.face())
        && state.getDestroySpeed(level, s.block()) >= 0;
  }

  // A movement packet can turn the player before serverAiStep updates the head yaw used by pick.
  private static BlockHitResult trace(ServerPlayer player, double range) {
    Vec3 eye = player.getEyePosition();
    return player
        .level()
        .clip(
            new ClipContext(
                eye,
                eye.add(player.getLookAngle().scale(range)),
                ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE,
                player));
  }

  private static RopeLine.Support support(ServerPlayer p, RopeLine.Kind kind) {
    var hit = trace(p, p.blockInteractionRange());
    if (hit.getType() != HitResult.Type.BLOCK || hit.isInside()) return null;
    var level = p.serverLevel();
    BlockPos block = hit.getBlockPos();
    if (!level.mayInteract(p, block) || !p.mayBuild()) return null;
    if (level.getBlockEntity(block) instanceof PitonBlock.Eye eye)
      return kind == RopeLine.Kind.KNOT ? eye.support() : null;
    double depth = kind == RopeLine.Kind.KNOT ? .075 : PitonBlock.DEPTH;
    Vec3 pin =
        hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(depth));
    var s = new RopeLine.Support(block, hit.getDirection(), kind, pin);
    if (kind == RopeLine.Kind.ANCHOR
        && (!level.mayInteract(p, s.cell())
            || !level.isEmptyBlock(s.cell())
            || !level.getWorldBorder().isWithinBounds(s.cell())
            || level.isOutsideBuildHeight(s.cell()))) return null;
    if (!supported(level, s) || !level.noCollision(AABB.ofSize(pin, .08, .08, .08))) return null;
    return s;
  }

  private static boolean close(ServerPlayer p, Vec3 point) {
    double reach = p.blockInteractionRange();
    if (p.getEyePosition().distanceToSqr(point) > (reach + .1) * (reach + .1)) return false;
    var hit = trace(p, reach);
    return hit.getType() == HitResult.Type.MISS
        || p.getEyePosition().distanceTo(hit.getLocation()) + .25
            >= p.getEyePosition().distanceTo(point);
  }

  static void input(ServerPlayer player, Input input) {
    if (!player.isAlive() || player.isSpectator()) return;
    Grip grip = GRIPS.get(player);
    if (input.action() == Action.MOVE) {
      if (grip == null) return;
      grip.heard = player.tickCount;
      grip.keys = input.keys();
      if ((input.keys() & RopeNetwork.JUMP) != 0
          && grip.carry == null
          && !flying(player)
          && !grounded(player)) {
        Ledges.hookJump(player);
        Vec3 push =
            StaminaApi.trySpend(player, 25, 10)
                ? player.getLookAngle().scale(.38).add(0, .38, 0)
                : Vec3.ZERO;
        release(player, grip.velocity.add(push));
      }
      return;
    }
    if (input.action() == Action.CONTINUE) {
      var work = WORK.get(player);
      if (work != null) work.heard = player.tickCount;
      if (grip != null && grip.windup >= 0) grip.lastHeld = player.tickCount;
      return;
    }
    WORK.remove(player);
    if (input.action() == Action.STOP || input.action() == Action.THROW) {
      if (grip != null && grip.windup >= 0) {
        if (input.action() == Action.THROW && canFinish(player, grip)) toss(player, grip);
        grip.windup = -1;
      }
      return;
    }
    boolean transfer = input.action() == Action.TRANSFER;
    if (transfer && (grip == null || grip.carry != null || flying(player))) return;
    boolean use = input.action() == Action.USE || transfer;
    var stack = player.getItemInHand(input.hand());
    var level = player.serverLevel();
    var routes = RopeRoutes.get(level);
    boolean feeding =
        stack.is(RopeItems.ROPE.get())
            && !transfer
            && !flying(player)
            && (input.keys() & RopeNetwork.AIR) == 0
            && player.onGround()
            && grounded(player);
    boolean extend = grip != null && !use && grip.carry == null && stack.is(RopeItems.ROPE.get());
    if (grip != null && !extend && !transfer) {
      if (use) release(player, grip.velocity);
      else if (stack.is(RopeItems.ANCHOR.get()) || stack.is(RopeItems.RING.get())) {
        install(player, grip, stack);
      } else if (grip.carry != null && player.onGround()) {
        if (grip.windup < 0) {
          grip.windup = grip.lastHeld = player.tickCount;
          grip.throwingHand = input.hand();
          grip.heldItem = stack;
        }
      } else if (grip.loose() && grip.carry == null) {
        grip.line.throwEnd((int) grip.index, player.getLookAngle().scale(.93).add(0, .18, 0));
        release(player, Vec3.ZERO);
      }
      return;
    }
    if ((!extend && !transfer && !Ledges.availableForRope(player))
        || Ledges.hanging(player)
        || Hooks.anchored(player)
        || player.isUsingItem()) return;
    var line = routes.lines.get(input.id());
    if (extend && (line == null || line != grip.line)) {
      hint(player, "tip");
      return;
    }
    if (line == null) {
      if (transfer || !input.id().equals(RopeNetwork.NONE) || !use) return;
      boolean rope = feeding;
      if (!rope && !stack.is(RopeItems.ANCHOR.get())) return;
      var s = support(player, rope ? RopeLine.Kind.KNOT : RopeLine.Kind.ANCHOR);
      if (s == null) return;
      for (var existing : routes.lines.values())
        for (var other : existing.supports.values())
          if (other.pin().distanceToSqr(s.pin()) < .09) return;
      if (!rope && !PitonBlock.place(level, s)) return;
      line = new RopeLine(s);
      routes.lines.put(line.id, line);
      if (rope) start(player, line, input.hand(), Operation.BASE);
      else stack.consume(1, player);
      routes.setDirty();
      level.playSound(null, s.block(), SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, .7f, 1);
      return;
    }
    if (line.revision != input.revision()
        || !Double.isFinite(input.index())
        || input.index() < 0
        || input.index() > line.end()) return;
    Vec3 point = line.at(input.index());
    Vec3 toward = point.subtract(player.getEyePosition());
    if (toward.dot(player.getLookAngle()) < -.1
        || toward.cross(player.getLookAngle()).lengthSqr() > .55 * .55
        || !close(player, point)) return;
    if (!player.serverLevel().mayInteract(player, BlockPos.containing(point))) return;
    int node = (int) Math.round(input.index());
    var base = line.supports.get(0);
    boolean atBase =
        base != null
            && (node == 0 || !use && base.kind() == RopeLine.Kind.ANCHOR && input.index() <= 1.5);
    int tip = looseTip(line, node, point);
    if (extend || use && feeding && !atBase && tip >= 0) {
      if (tip < 0) hint(player, "tip");
      else start(player, line, input.hand(), tip == 0 ? Operation.HEAD : Operation.TAIL);
      return;
    }
    if (!use) {
      if (!player.mayBuild()) return;
      if (atBase && occupied(line)) hint(player, "occupied");
      else if (atBase && line.units() > 0 && !line.canReel()) hint(player, "unpin");
      else if (atBase) start(player, line, input.hand(), Operation.REEL);
      else if (line.supports.containsKey(node) && !occupied(line))
        removeSupport(level, routes, line, node);
      return;
    }
    if (!transfer && stack.is(Items.SHEARS) && player.mayBuild() && line.units() > 0) {
      cut(level, routes, line, input.index());
      stack.hurtAndBreak(1, player, Player.getSlotForHand(input.hand()));
      level.playSound(
          null, BlockPos.containing(point), SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 1, 1);
    } else if (atBase && feeding && player.mayBuild()) {
      start(player, line, input.hand(), Operation.BASE);
    } else if (line.units() > 0
        && (flying(player)
            || grounded(player)
            || StaminaReserve.get(player).hasAvailableStamina())) {
      if (transfer && !visible(player, point)) return;
      if (transfer
          && line == grip.line
          && !RopeTarget.separated(line.supports.navigableKeySet(), grip.index, input.index()))
        return;
      double gripAt =
          tip >= 0
                  && RopeTarget.reachable(player, line.at(tip))
                  && !RopeTarget.separated(line.supports.navigableKeySet(), input.index(), tip)
              ? tip
              : input.index();
      Vec3 target = line.at(gripAt);
      if (!RopeTarget.reachable(player, point)
          || !RopeTarget.reachable(player, target)
          || !visible(player, target)) {
        hint(player, "closer");
        return;
      }
      Hooks.recallFree(player);
      var held = new Grip(line, gripAt);
      GRIPS.put(player, held);
      held.lastFeet = player.position();
      held.flying = flying(player);
      if (transfer) {
        held.velocity = grip.velocity;
        held.traversal.waitForNeutral();
      } else if (held.flying || grounded(player)) held.carry = carry(player, held);
      player.setSprinting(false);
      sendHold(player, true);
    }
  }

  private static boolean visible(ServerPlayer p, Vec3 point) {
    var hit =
        p.level()
            .clip(
                new ClipContext(
                    p.getEyePosition(),
                    point,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    p));
    return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(point) < .0001;
  }

  private static int looseTip(RopeLine line, int node, Vec3 point) {
    if (line.loose(node)) return node;
    if (line.loose(line.end()) && point.distanceToSqr(line.points.getLast()) < .12)
      return line.end();
    return line.loose(0) && point.distanceToSqr(line.points.getFirst()) < .12 ? 0 : -1;
  }

  private static boolean canFinish(ServerPlayer p, Grip grip) {
    return grip.carry != null
        && p.onGround()
        && !p.isPassenger()
        && !p.getAbilities().flying
        && !p.isInWaterOrBubble()
        && !p.isFallFlying()
        && p.tickCount - grip.lastHeld <= 5
        && p.getItemInHand(grip.throwingHand) == grip.heldItem
        && grounded(p);
  }

  private static void toss(ServerPlayer p, Grip grip) {
    int index = (int) Math.round(grip.index);
    if (grip.line.supports.containsKey(index)) {
      hint(p, "fixed");
      return;
    }
    int ticks = RopeThrow.affordable(p, p.tickCount - grip.windup);
    if (ticks < 0 || !StaminaApi.trySpend(p, RopeThrow.cost(ticks), 10)) {
      hint(p, "tired");
      return;
    }
    Vec3 aim = Vec3.directionFromRotation(p.getXRot(), p.getYRot());
    grip.line.throwEnd(index, RopeThrow.impulse(aim, ticks));
    release(p, p.getDeltaMovement());
  }

  private static void hint(ServerPlayer p, String reason) {
    p.displayClientMessage(Component.translatable("endurance.rope.hint." + reason), true);
  }

  private static void install(ServerPlayer player, Grip grip, ItemStack stack) {
    grip.windup = -1;
    var line = grip.line;
    int index = (int) Math.round(grip.index);
    if (line.supports.containsKey(index)) {
      hint(player, "fixed");
      return;
    }
    var kind = stack.is(RopeItems.ANCHOR.get()) ? RopeLine.Kind.ANCHOR : RopeLine.Kind.RING;
    if (kind == RopeLine.Kind.RING && line.loose(index)) {
      hint(player, "middle");
      return;
    }
    var s = support(player, kind);
    if (s == null) {
      hint(player, "face");
      return;
    }
    if (s.pin().distanceToSqr(line.points.get(index)) > 2.25) {
      hint(player, "near");
      return;
    }
    var before = line.supports.lowerEntry(index);
    var after = line.supports.higherEntry(index);
    if ((before != null
            && before.getValue().pin().distanceTo(s.pin())
                > line.stock(index, before.getKey()) + .05)
        || (after != null
            && after.getValue().pin().distanceTo(s.pin())
                > line.stock(index, after.getKey()) + .05)) {
      hint(player, "short");
      return;
    }
    var terrain = new RopeTerrain(player.serverLevel());
    for (int neighbour : new int[] {index - 1, index + 1}) {
      var fixed = line.supports.get(neighbour);
      if (fixed != null && terrain.correction(fixed.pin(), s.pin()) != null) {
        hint(player, "blocked");
        return;
      }
    }
    if (kind == RopeLine.Kind.ANCHOR && !PitonBlock.place(player.serverLevel(), s)) return;
    if (!StaminaApi.trySpend(player, 30, 10)) {
      hint(player, "tired");
      if (kind == RopeLine.Kind.ANCHOR) player.serverLevel().removeBlock(s.cell(), false);
      return;
    }
    stack.consume(1, player);
    line.install(index, s, terrain);
    RopeRoutes.get(player.serverLevel()).setDirty();
    player
        .serverLevel()
        .playSound(null, s.block(), SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, .7f, 1);
  }

  private static void start(
      ServerPlayer player, RopeLine line, InteractionHand hand, Operation action) {
    if (WORK.values().stream()
        .anyMatch(
            w ->
                w.line == line
                    && (action == Operation.REEL
                        || w.action == Operation.REEL
                        || w.action == action))) return;
    var work = new Work(line, hand, action, player);
    if (operate(player, work)) WORK.put(player, work);
  }

  private static boolean occupied(RopeLine line) {
    return GRIPS.values().stream().anyMatch(g -> g.line == line);
  }

  private static boolean operate(ServerPlayer player, Work work) {
    RopeLine line = work.line;
    var level = player.serverLevel();
    var routes = RopeRoutes.get(level);
    if (routes.lines.get(line.id) != line
        || !player.mayBuild()
        || !player.isAlive()
        || player.isSpectator()
        || work.action != Operation.REEL && player.getItemInHand(work.hand) != work.stack)
      return false;
    boolean atTip = work.action == Operation.HEAD || work.action == Operation.TAIL;
    int index = work.action == Operation.TAIL ? line.end() : 0;
    var base = line.supports.get(0);
    Vec3 point = line.at(index);
    if ((atTip ? !line.loose(index) : base == null)
        || !close(player, point)
        || !level.mayInteract(player, atTip ? BlockPos.containing(point) : base.block()))
      return false;
    if (work.action != Operation.REEL) {
      if (!work.stack.is(RopeItems.ROPE.get()) || line.units() >= RopeLine.LIMIT) return false;
      var grip = GRIPS.get(player);
      if (work.hanging
          ? grip == null || grip.line != line || grip.carry != null
          : grip != null || !player.onGround() || !grounded(player)) return false;
      if (atTip) {
        if (!visible(player, point)) return false;
        RopeExtension.add(line, index, new RopeTerrain(level));
      } else line.feed(Vec3.atLowerCornerOf(base.face().getNormal()));
      // A grip belongs to a piece of rope, not to its old distance from the start.
      if (index == 0) {
        for (var holder : GRIPS.values())
          if (holder.line == line && (atTip || holder.index > 0)) holder.index += 2;
      }
      work.stack.consume(1, player);
    } else if (occupied(line)) {
      return false;
    } else if (line.units() == 0) {
      removeSupport(level, routes, line, 0);
      return false;
    } else if (line.canReel()) {
      line.reel();
      give(player);
    } else return false;
    routes.setDirty();
    return true;
  }

  private static void give(ServerPlayer player) {
    if (!player.isCreative())
      player.getInventory().placeItemBackInInventory(new ItemStack(RopeItems.ROPE.get()));
  }

  private static void cut(ServerLevel level, RopeRoutes routes, RopeLine line, double index) {
    if (line.units() == 1 && !line.supports.containsKey(0) && !line.supports.containsKey(2)) {
      removeSupport(level, routes, line, 1);
      return;
    }
    int split = Math.clamp((int) Math.round(index / 2) * 2, 0, line.end());
    if (split == 0 || split == line.end()) {
      if (line.supports.containsKey(split)) removeSupport(level, routes, line, split);
      else {
        // A cut at a loose tip separates one whole unit.
        split = split == 0 ? 2 : line.end() - 2;
        if (split == 0 || split == line.end()) removeSupport(level, routes, line, split);
        else divide(level, routes, line, split);
      }
    } else divide(level, routes, line, split);
  }

  private static void divide(ServerLevel level, RopeRoutes routes, RopeLine line, int split) {
    WORK.values().removeIf(w -> w.line == line);
    var tail = line.split(split);
    for (var g : GRIPS.values())
      if (g.line == line && g.index > split) {
        g.line = tail;
        g.index -= split;
      }
    routes.lines.put(tail.id, tail);
    dropIfLoose(level, routes, line);
    dropIfLoose(level, routes, tail);
    routes.setDirty();
  }

  private static void removeSupport(
      ServerLevel level, RopeRoutes routes, RopeLine line, int index) {
    var s = line.supports.remove(index);
    if (s == null) return;
    if (s.kind() == RopeLine.Kind.RING || s.kind() == RopeLine.Kind.LEGACY_ANCHOR)
      Block.popResource(
          level, BlockPos.containing(s.pin()), new ItemStack(RopeItems.fitting(s.kind())));
    line.revision++;
    dropIfLoose(level, routes, line);
    routes.setDirty();
  }

  private static void dropIfLoose(ServerLevel level, RopeRoutes routes, RopeLine line) {
    if (!line.supports.isEmpty()) return;
    routes.lines.remove(line.id);
    for (var p : level.players()) {
      var g = GRIPS.get(p);
      if (g != null && g.line == line) release(p, g.velocity);
    }
    for (int i = 1; i < line.end(); i += 2)
      Block.popResource(
          level, BlockPos.containing(line.points.get(i)), new ItemStack(RopeItems.ROPE.get()));
    broadcast(level, line, false);
  }

  private static void sendHold(ServerPlayer p, boolean held) {
    if (p.connection == null || !p.connection.hasChannel(RopeNetwork.Hold.TYPE)) return;
    var grip = GRIPS.get(p);
    PacketDistributor.sendToPlayersTrackingEntityAndSelf(
        p,
        new RopeNetwork.Hold(
            p.level().dimension().location(),
            p.getId(),
            held,
            p.position(),
            grip == null ? RopeNetwork.NONE : grip.line.id,
            grip == null ? 0 : grip.index,
            grip == null ? null : grip.carry));
  }

  private static void release(ServerPlayer p, Vec3 velocity) {
    if (GRIPS.remove(p) == null) return;
    WORK.remove(p);
    sendHold(p, false);
    p.setDeltaMovement(velocity);
    p.hurtMarked = true;
  }

  @SubscribeEvent
  public static void leave(PlayerEvent.PlayerLoggedOutEvent event) {
    GRIPS.remove(event.getEntity());
    WORK.remove(event.getEntity());
  }

  @SubscribeEvent
  public static void change(PlayerEvent.PlayerChangedDimensionEvent event) {
    GRIPS.remove(event.getEntity());
    WORK.remove(event.getEntity());
  }

  @SubscribeEvent
  public static void death(LivingDeathEvent event) {
    if (event.getEntity() instanceof ServerPlayer p) {
      release(p, Vec3.ZERO);
      WORK.remove(p);
    }
  }

  private static void broadcast(ServerLevel level, RopeLine line, boolean visible) {
    var shape =
        new RopeNetwork.View(
            level.dimension().location(),
            line.id,
            line.revision,
            visible ? List.copyOf(line.points) : List.of(),
            visible
                ? line.supports.entrySet().stream()
                    .map(
                        e ->
                            new RopeNetwork.Fitting(
                                e.getKey(),
                                e.getValue().kind(),
                                e.getValue().block(),
                                e.getValue().face()))
                    .toList()
                : List.of());
    for (var player : level.players()) {
      if (near(line, player)
          && player.connection != null
          && player.connection.hasChannel(RopeNetwork.View.TYPE))
        PacketDistributor.sendToPlayer(player, shape);
    }
  }

  private static boolean near(RopeLine line, ServerPlayer player) {
    for (int i = 0; i <= line.end(); i += 16)
      if (player.distanceToSqr(line.points.get(i)) < 96 * 96) return true;
    return false;
  }

  @SubscribeEvent
  public static void tick(LevelTickEvent.Post event) {
    if (!(event.getLevel() instanceof ServerLevel level)) return;
    var routes = RopeRoutes.get(level);
    if (routes.lines.isEmpty() && GRIPS.isEmpty() && WORK.isEmpty()) return;
    for (var player : level.players()) {
      var work = WORK.get(player);
      if (work != null && player.tickCount >= work.next) {
        if (player.tickCount - work.heard > 5 || !operate(player, work)) WORK.remove(player);
        else work.next = player.tickCount + 3;
      }
    }
    var terrain = new RopeTerrain(level);
    for (var line : List.copyOf(routes.lines.values())) {
      if (level.players().stream().noneMatch(p -> near(line, p))) continue;
      for (var entry : new ArrayList<>(line.supports.entrySet())) {
        var s = entry.getValue();
        if (!level.hasChunk(s.block().getX() >> 4, s.block().getZ() >> 4)
            || !level.hasChunk(s.cell().getX() >> 4, s.cell().getZ() >> 4)) continue;
        if (!supported(level, s)
            || s.kind() == RopeLine.Kind.ANCHOR
                && (!(level.getBlockEntity(s.cell()) instanceof PitonBlock.Eye eye)
                    || eye.support().pin().distanceToSqr(s.pin()) > 1.e-10)) {
          removeSupport(level, routes, line, entry.getKey());
        } else if (s.kind() == RopeLine.Kind.LEGACY_ANCHOR) {
          // Earlier saves can have more than one fitting in a cell, or an occupied cell.
          // Keep those attachments intact until the space is free.
          Vec3 pin =
              s.pin()
                  .add(Vec3.atLowerCornerOf(s.face().getNormal()).scale(PitonBlock.DEPTH - .075));
          var installed = new RopeLine.Support(s.block(), s.face(), RopeLine.Kind.ANCHOR, pin);
          if (PitonBlock.place(level, installed)) {
            line.pin(entry.getKey(), installed);
            routes.setDirty();
          }
        }
      }
      if (line.supports.isEmpty()) continue;
      var loads = new ArrayList<RopeLine.Load>();
      for (var p : level.players()) {
        var g = GRIPS.get(p);
        if (g != null && g.line == line) prepare(p, g, loads);
      }
      line.step(level.getGameTime(), terrain, loads);
      if (line.end() > 0) routes.setDirty();
      if (level.getGameTime() % 2 == 0 || !loads.isEmpty()) broadcast(level, line, true);
    }
  }

  private static boolean pressed(Grip g, int key) {
    return (g.keys & key) != 0;
  }

  private static void prepare(ServerPlayer p, Grip g, List<RopeLine.Load> loads) {
    boolean flight = flying(p);
    if (!p.isAlive()
        || p.isSpectator()
        || p.getAbilities().flying && !flight
        || p.isPassenger()
        || p.isInWaterOrBubble()
        || p.isFallFlying()) {
      release(p, g.velocity);
      return;
    }
    if (g.windup >= 0 && !canFinish(p, g)) g.windup = -1;
    if (g.flying != flight) {
      g.flying = flight;
      g.keys = 0;
      g.carry = null;
      g.traversal.waitForNeutral();
    }
    if (p.tickCount - g.heard > 5) g.keys = 0;
    var line = g.line;
    boolean grounded = grounded(p);
    boolean reel = pressed(g, RopeNetwork.IN) || pressed(g, RopeNetwork.OUT);
    if (!flight && (!grounded || reel) && !StaminaReserve.get(p).hasAvailableStamina()) {
      release(p, g.velocity);
      return;
    }
    Vec3 hand = p.position().add(reach(p));
    boolean walking = flight || !reel && (grounded || g.carry != null && g.carry.slack(hand));
    g.carry = walking ? carry(p, g) : null;
    g.climbing = false;
    if (g.carry != null) {
      if (grounded
          && !flight
          && g.index == line.end()
          && line.supports.size() == 1
          && line.supports.containsKey(0)) gatherSlack(p, g, hand);
      loads.add(new RopeLine.Load(Math.round(g.index), Vec3.ZERO, hand));
    } else {
      var step = g.traversal.move(line, g.index, g.keys, p.getYRot(), grounded);
      g.index = step.index();
      g.climbing = step.climbing();
      loads.add(new RopeLine.Load(g.index, step.swing().scale(.085).add(0, -.06, 0)));
    }
  }

  private static void gatherSlack(ServerPlayer player, Grip grip, Vec3 hand) {
    var line = grip.line;
    if (GRIPS.values().stream().anyMatch(other -> other != grip && other.line == line)) return;
    var start = line.points.getFirst();
    double distance = player.position().distanceTo(start);
    grip.walked += Math.max(0, grip.lastFeet.distanceTo(start) - distance);
    if (grip.walked < 1
        || line.units() <= distance + 1
        || hand.distanceTo(grip.carry.pivot()) > grip.carry.length() - 1) return;
    // Shorten before solving and broadcasting so grip, length and links agree this tick.
    line.reel();
    grip.index = line.end();
    grip.carry = new RopeCarry(grip.carry.pivot(), grip.carry.length() - 1);
    grip.walked--;
    give(player);
  }

  private static RopeCarry carry(ServerPlayer player, Grip grip) {
    var line = grip.line;
    int index = (int) Math.round(grip.index);
    Integer left = line.supports.floorKey(index);
    Integer right = line.supports.ceilingKey(index);
    for (var other : GRIPS.values()) {
      if (other == grip || other.line != line) continue;
      int held = (int) Math.round(other.index);
      if (held < index && (left == null || held > left)) left = held;
      if (held > index && (right == null || held < right)) right = held;
    }
    if (left == null) return span(player, line, index, right, grip.otherPath);
    var first = span(player, line, index, left, grip.path);
    if (right == null || right.equals(left)) return first;
    var second = span(player, line, index, right, grip.otherPath);
    return new RopeCarry(first.pivot(), first.length(), second.pivot(), second.length());
  }

  private static RopeCarry span(
      ServerPlayer player, RopeLine line, int index, int fixed, RopePath path) {
    Vec3 start = line.points.get(fixed);
    Vec3 hand = player.position().add(reach(player));
    double length = line.stock(index, fixed);
    if (line.supports.containsKey(fixed) && line.supports.get(fixed).kind() == RopeLine.Kind.RING) {
      var holders =
          GRIPS.values().stream()
              .filter(g -> g.line == line && g != GRIPS.get(player))
              .map(g -> (int) Math.round(g.index))
              .toList();
      length += line.guideSlack(index, fixed, new RopeTerrain(player.level()), holders);
    }
    if (index == fixed
        || !path.trace(Hooks.geometry(), player.level(), CollisionContext.empty(), start, hand))
      return new RopeCarry(start, length);
    Vec3 pivot = path.fromHead(start);
    double used = path.distance(start, hand) - pivot.distanceTo(hand);
    return new RopeCarry(pivot, Math.max(0, length - used));
  }

  // Reserve the main hand for the tool and keep the rope clear of the camera.
  static Vec3 reach(Player player) {
    double side = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 1 : -1;
    return new Vec3(
            side * player.getBbWidth() * .8, player.getBbHeight() * .875, player.getBbWidth() * .86)
        .yRot((float) -Math.toRadians(player.getYRot()));
  }

  // Vanilla restores the accepted packet position during the connection tick.
  // Move the body after that restore, using the same line the client can see.
  public static void travel(ServerPlayer p) {
    var g = GRIPS.get(p);
    if (g == null) return;
    Vec3 old = p.position();
    var line = g.line;
    Vec3 aim = line.at(g.index).subtract(reach(p));
    // Only a discontinuity in the player's own travel indicates a teleport.
    // A transient error in the solver must not sever an otherwise valid grip.
    if (old.distanceToSqr(g.lastFeet) > 36) {
      release(p, Vec3.ZERO);
      return;
    }
    if (g.carry != null) {
      // The local client constrains ordinary travel before sending its position.
      // Reconcile only exceptional overextension, never pull a slack tip toward the knot.
      Vec3 correction = g.carry.correction(p, g.lastFeet);
      if (correction.lengthSqr() > .13 * .13) {
        Vec3 target = old.add(collide(p, correction));
        p.connection.teleport(target.x, target.y, target.z, p.getYRot(), p.getXRot());
      }
      g.velocity = p.position().subtract(g.lastFeet);
    } else {
      Vec3 step = aim.subtract(old);
      Vec3 movement = step.scale(Math.min(1, .4 / Math.max(.001, step.length())));
      Vec3 actual = collide(p, movement);
      if (pressed(g, RopeNetwork.OUT) && movement.y < -.01 && actual.y > movement.y + .001) {
        // The hand can already be over the edge while the heels still catch the lip.
        Vec3 toward = line.at(g.index).subtract(old).multiply(1, 0, 1);
        Vec3 edge = toward.scale(Math.min(1, p.getBbWidth() / Math.max(.001, toward.length())));
        if (p.level().noCollision(p, p.getBoundingBox().move(edge.x, -.06, edge.z))) {
          Vec3 stepOff = edge.scale(Math.min(1, .13 / Math.max(.001, edge.length())));
          actual = collide(p, new Vec3(stepOff.x, movement.y, stepOff.z));
        }
      }
      p.setPos(old.add(actual));
      p.setOnGround(movement.y < 0 && actual.y > movement.y + 1e-5);
      p.resetFallDistance();
      p.setDeltaMovement(Vec3.ZERO);
      p.connection.aboveGroundTickCount = 0;
      p.connection.resetPosition();
      p.serverLevel().getChunkSource().move(p);
      g.velocity = actual;
    }
    g.lastFeet = p.position();
    sendHold(p, true);
  }

  static Vec3 collide(Player p, Vec3 movement) {
    var volume = p.getBoundingBox();
    return Entity.collideBoundingBox(
        p,
        movement,
        volume,
        p.level(),
        p.level().getEntityCollisions(p, volume.expandTowards(movement)));
  }
}
