package io.github.alittlemorecraft.endurance.rope;

import io.github.alittlemorecraft.endurance.hook.Hooks;
import io.github.alittlemorecraft.endurance.hook.RopePath;
import io.github.alittlemorecraft.endurance.ledge.Ledges;
import io.github.alittlemorecraft.endurance.movement.StaminaApi;
import io.github.alittlemorecraft.endurance.movement.StaminaReserve;
import io.github.alittlemorecraft.endurance.rope.RiderState.Mode;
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

  static final double TETHER_LENGTH = 2.25;

  private Ropes() {}

  private enum Operation {
    REEL,
    BASE,
    HEAD,
    TAIL,
    TIGHTEN,
    LOOSEN;

    boolean adjustment() {
      return this == TIGHTEN || this == LOOSEN;
    }
  }

  private static final class Work {
    final RopeLine line;
    final InteractionHand hand;
    final Operation action;
    final boolean hanging;
    final ItemStack stack;
    int heard;
    int next;
    boolean farEnd;
    int revision;

    Work(RopeLine line, InteractionHand hand, Operation action, ServerPlayer player) {
      this.line = line;
      this.hand = hand;
      this.action = action;
      hanging = suspended(player);
      stack = player.getItemInHand(hand);
      heard = player.tickCount;
      next = heard + 4;
      revision = line.revision;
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
    ItemStack device;
    final RiderState rider = new RiderState();
    PickClimb picks;
    Vec3 pin;
    Vec3 pickStep = Vec3.ZERO;

    boolean attached() {
      return pin != null || picks == null;
    }

    void unclipPicks() {
      pin = null;
      line = new RopeLine(RopeNetwork.NONE);
      index = 0;
    }

    boolean stopper() {
      return index == Math.rint(index) && line.stoppers.containsKey((int) index);
    }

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
    var state = grip.rider;
    if (state.mode == Mode.PICKS) return grip.picks.cost(player);
    if (state.mode == Mode.TETHER) {
      var tether = ClimbingGear.worn(player);
      return tether.isEmpty()
          ? 0
          : -2.5 * ClimbingGearEvent.rate(player, ClimbingGearEvent.Action.TETHER_RECOVERY, tether);
    }
    if (state.stopped) return -1.25;
    if (state.riding()) {
      if (state.braking)
        return state.mode == Mode.TROLLEY
            ? 2
                * ClimbingGearEvent.rate(
                    player, ClimbingGearEvent.Action.TROLLEY_BRAKE, grip.device)
            : 2;
      return .5;
    }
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
      grip.traversal.receive(grip.keys);
      if (grip.rider.waitForNeutral)
        RopeControl.receive(
            grip.rider, grip.keys, StaminaReserve.get(player).hasAvailableStamina());
      if ((input.keys() & RopeNetwork.JUMP) != 0
          && grip.carry == null
          && !grip.rider.clipped()
          && !flying(player)
          && !grounded(player)) {
        detach(player, grip, true);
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
    var action = input.action();
    if (action == Action.TIE || action == Action.DROP || action == Action.PAY_OUT) {
      if (grip != null
          && grip.rider.mode == Mode.HAND
          && grip.carry != null
          && grip.loose()
          && grip.line.id.equals(input.id())
          && grip.line.revision == input.revision()
          && grip.index == input.index()
          && !player.isUsingItem()) carryAction(player, grip, input);
      return;
    }
    if (action == Action.PICKS) {
      beginPicks(player, grip);
      return;
    }
    if (grip != null
        && grip.picks != null
        && action == Action.USE
        && player.getMainHandItem().is(RopeItems.ANCHOR.get())) {
      placePiton(player, grip);
      return;
    }
    boolean gear =
        action == Action.CUT
            || action == Action.PLACE_STOPPER
            || action == Action.REMOVE_STOPPER
            || action == Action.MOUNT
            || action == Action.TAP
            || action == Action.CLIP;
    if (grip != null && grip.rider.mode != Mode.HAND && !gear && action != Action.TRANSFER) {
      if (action == Action.USE && grip.rider.mode == Mode.PICKS) {
        grip.rider.resolve(
            true, false, grip.pin != null && !ClimbingGear.worn(player).isEmpty(), false);
        grip.picks = null;
        if (grip.rider.mode == Mode.FALL) release(player, grip.velocity);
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
    if (grip != null && !extend && !transfer && !gear) {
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
    if ((!extend && !transfer && !(gear && grip != null) && !Ledges.availableForRope(player))
        || Ledges.hanging(player)
        || Hooks.anchored(player)
        || player.isUsingItem()) return;
    var line = routes.lines.get(input.id());
    if (extend && (line == null || line != grip.line)) {
      hint(player, "tip");
      return;
    }
    if (line == null) {
      if (gear || transfer || !input.id().equals(RopeNetwork.NONE) || !use) return;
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
    if (gear) {
      if (input.hand() != InteractionHand.MAIN_HAND || !visible(player, point)) return;
      gearAction(player, input, grip, line, node, point, stack);
      return;
    }
    var base = line.supports.get(0);
    boolean atBase =
        base != null
            && (node == 0 || !use && base.kind() == RopeLine.Kind.ANCHOR && input.index() <= 1.5);
    int tip = looseTip(line, node, point);
    if (grip == null
        && (!use || feeding)
        && stack.is(RopeItems.ROPE.get())
        && input.hand() == InteractionHand.MAIN_HAND
        && FixedSpan.at(line, node) != null) {
      if (occupied(line)) hint(player, "occupied");
      else if (!flying(player) && player.onGround() && grounded(player))
        start(player, line, input.hand(), use ? Operation.LOOSEN : Operation.TIGHTEN, node != 0);
      return;
    }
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
      double range = transfer ? RopeTarget.CATCH_RANGE : RopeTarget.catchRange(player);
      double gripAt =
          tip >= 0
                  && RopeTarget.reachable(player, line.at(tip), range)
                  && !RopeTarget.separated(line.supports.navigableKeySet(), input.index(), tip)
              ? tip
              : input.index();
      Vec3 target = line.at(gripAt);
      if (!RopeTarget.reachable(player, point, range)
          || !RopeTarget.reachable(player, target, range)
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

  private static void detach(ServerPlayer p, Grip grip, boolean jump) {
    if (jump) Ledges.hookJump(p);
    var push =
        jump && StaminaApi.trySpend(p, 25, 10)
            ? p.getLookAngle().scale(.38).add(0, .38, 0)
            : Vec3.ZERO;
    release(p, grip.velocity.add(push));
  }

  static Vec3 waist(Player p, Vec3 feet) {
    return feet.add(0, p.getBbHeight() * .53, 0);
  }

  private static void beginPicks(ServerPlayer p, Grip g) {
    if (g == null ? !Ledges.available(p) : g.rider.mode != Mode.TETHER || g.pin == null) return;
    if (!StaminaReserve.get(p).hasAvailableStamina()
        || Ledges.hanging(p)
        || Hooks.anchored(p)
        || p.isUsingItem()) return;
    PickClimb picks = PickClimb.begin(p, trace(p, p.blockInteractionRange()));
    if (picks == null) return;
    if (g == null) g = new Grip(new RopeLine(RopeNetwork.NONE), 0);
    g.picks = picks;
    g.rider.reset(Mode.PICKS);
    g.lastFeet = p.position();
    GRIPS.put(p, g);
    Hooks.recallFree(p);
    p.setSprinting(false);
    sendHold(p, true);
  }

  private static boolean validPin(Grip g) {
    var s = g.line.supports.get((int) g.index);
    return s != null && s.kind() == RopeLine.Kind.ANCHOR && s.pin().equals(g.pin);
  }

  private static void placePiton(ServerPlayer p, Grip g) {
    var s = support(p, RopeLine.Kind.ANCHOR);
    if (s == null
        || s.pin().distanceTo(waist(p, p.position())) > TETHER_LENGTH
        || !g.picks.intact(p)
        || !StaminaReserve.get(p).hasAvailableStamina()
        || !PitonBlock.place(p.serverLevel(), s)) return;
    var line = new RopeLine(s);
    var routes = RopeRoutes.get(p.serverLevel());
    routes.lines.put(line.id, line);
    routes.setDirty();
    p.getMainHandItem().consume(1, p);
    g.picks.pitonPlaced();
    p.serverLevel().playSound(null, s.block(), SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, .7f, 1);
  }

  private static void gearAction(
      ServerPlayer p, Input input, Grip g, RopeLine line, int node, Vec3 point, ItemStack stack) {
    var level = p.serverLevel();
    var routes = RopeRoutes.get(level);
    if (input.action() == Action.CUT) {
      if (!stack.is(Items.SHEARS) || line.units() == 0 || !p.mayBuild()) return;
      cut(level, routes, line, input.index());
      stack.hurtAndBreak(1, p, Player.getSlotForHand(input.hand()));
      level.playSound(
          null, BlockPos.containing(point), SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 1, 1);
      return;
    }
    if (input.action() == Action.PLACE_STOPPER || input.action() == Action.REMOVE_STOPPER) {
      if (!p.mayBuild()
          || line.units() == 0
          || !close(p, line.at(node))
          || !visible(p, line.at(node))
          || !level.mayInteract(p, BlockPos.containing(line.at(node)))) return;
      if (input.action() == Action.PLACE_STOPPER) {
        if (!RopeItems.stopper(stack)
            || line.supports.containsKey(node)
            || line.stoppers.containsKey(node)) return;
        if (!StaminaApi.trySpend(p, 20, 10)) {
          hint(p, "tired");
          return;
        }
        line.stoppers.put(
            node,
            stack.is(RopeItems.COPPER_STOPPER.get())
                ? RopeLine.Stopper.COPPER
                : RopeLine.Stopper.IRON);
        stack.consume(1, p);
      } else {
        var removed = line.stoppers.remove(node);
        if (removed == null) return;
        boolean loaded = false;
        for (var holder : level.players()) {
          var grip = GRIPS.get(holder);
          if (grip == null || grip.line != line || grip.index != node || !grip.rider.stopped)
            continue;
          loaded = true;
          grip.rider.stopped = false;
          grip.rider.crossing = 0;
        }
        if (!loaded && !p.isCreative())
          p.getInventory().placeItemBackInInventory(new ItemStack(RopeItems.stopper(removed)));
      }
      line.revision++;
      routes.setDirty();
      level.playSound(
          null, BlockPos.containing(point), SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, .7f, 1);
      return;
    }
    if (!RopeTarget.reachable(p, point)) return;
    if (input.action() == Action.CLIP) {
      var s = line.supports.get(node);
      if (s == null
          || s.kind() != RopeLine.Kind.ANCHOR
          || ClimbingGear.worn(p).isEmpty()
          || s.pin().distanceTo(waist(p, p.position())) > TETHER_LENGTH) return;
      if (g == null) {
        g = new Grip(line, node);
        g.rider.reset(Mode.TETHER);
        g.lastFeet = p.position();
        GRIPS.put(p, g);
      } else if (g.picks == null) return;
      g.pin = s.pin();
      g.line = line;
      g.index = node;
      sendHold(p, true);
      return;
    }
    boolean ready = StaminaReserve.get(p).hasAvailableStamina();
    if (input.action() == Action.MOUNT) {
      if (!ClimbingGear.ridingTool(stack)
          || line.units() == 0
          || !ready
          || flying(p)
          || g != null && g.rider.mode != Mode.HAND) return;
      var rider = new Grip(line, input.index());
      rider.rider.reset(ClimbingGear.wrench(stack) ? Mode.WRENCH : Mode.TROLLEY);
      rider.device = stack;
      rider.lastFeet = p.position();
      GRIPS.put(p, rider);
      Hooks.recallFree(p);
      p.setSprinting(false);
      sendHold(p, true);
      return;
    }
    if (input.action() != Action.TAP
        || g == null
        || g.line != line
        || !g.rider.clipped()
        || !ready
        || line.units() == 0
        || stack.is(Items.SHEARS)) return;
    if (g.rider.stopped
        && Math.abs(input.index() - g.index) > .55
        && !RopeTarget.separated(line.stoppers.keySet(), g.index, input.index())
        && !RopeTarget.separated(line.supports.keySet(), g.index, input.index())) {
      double from = g.index;
      g.index =
          RopeControl.pass(p, g.rider, line, (int) g.index, Double.compare(input.index(), g.index));
      ClimbingGear.wear(p, g.device, Trolley.wear(from, g.index));
    } else {
      g.rider.reset(Mode.HAND);
      g.device = null;
      g.pin = null;
      g.traversal.waitForNeutral();
      g.keys = 0;
    }
    sendHold(p, true);
  }

  private static boolean prepareGear(ServerPlayer p, Grip g, List<RopeLine.Load> loads) {
    var state = g.rider;
    if (RopeControl.release(state, g.keys)) {
      detach(p, g, state.releaseKey == RopeNetwork.HOLD_JUMP);
      return false;
    }
    boolean ready = StaminaReserve.get(p).hasAvailableStamina();
    ItemStack worn = g.attached() ? ClimbingGear.worn(p) : ItemStack.EMPTY;
    boolean intact =
        g.picks != null ? g.picks.intact(p) : !state.riding() || ClimbingGear.retained(p, g.device);
    state.resolve(ready, intact, !worn.isEmpty(), g.stopper());
    if (state.mode == Mode.PICKS) {
      boolean canClimb =
          RopeItems.pick(p.getMainHandItem()) && g.picks.stroke().facesWall(p.getYRot());
      g.pickStep = g.picks.move(p, g.keys, g.pin, canClimb);
      if (g.picks.intact(p)) {
        if (canClimb && (pressed(g, RopeNetwork.IN) || pressed(g, RopeNetwork.FORWARD))) {
          GRIPS.remove(p);
          if (Ledges.fromHook(p, g.picks.ledge(p))) {
            sendHold(p, false);
            return false;
          }
          GRIPS.put(p, g);
        }
        return false;
      }
      state.resolve(ready, false, !worn.isEmpty(), false);
    }
    if (state.mode == Mode.HAND) return true;
    if (state.riding()) {
      double from = g.index;
      if (!state.stopped)
        g.index = Trolley.advance(state, g.line, from, g.keys, p.getLookAngle(), p.getYRot());
      if (state.stopped) {
        state.speed = 0;
        state.braking = false;
        int direction = RopeControl.passage(state, g.keys, ready);
        if (direction != 0)
          g.index =
              RopeControl.pass(
                  p, state, g.line, (int) g.index, Trolley.sign(g.line, (int) g.index, direction));
      }
      if (state.mode == Mode.TROLLEY) {
        boolean working = ClimbingGear.wear(p, g.device, Trolley.wear(from, g.index));
        state.resolve(
            StaminaReserve.get(p).hasAvailableStamina(), working, !worn.isEmpty(), g.stopper());
      }
    }
    if (state.mode == Mode.TETHER) {
      g.picks = null;
      g.device = null;
      if (pressed(g, RopeNetwork.OUT))
        state.lowering = Math.min(TETHER_LENGTH - 1.55, state.lowering + .035);
      if (state.exhaustionHang && !grounded(p) && !ClimbingGear.wear(p, worn, .05))
        state.reset(Mode.FALL);
      else TetherResume.remember(p, g.line, g.index, g.pin != null, state);
    }
    if (state.mode == Mode.FALL) {
      release(p, g.velocity);
      return false;
    }
    loads.add(new RopeLine.Load(g.index, new Vec3(0, -.06, 0)));
    return false;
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

  private static void carryAction(ServerPlayer player, Grip grip, Input input) {
    var line = grip.line;
    var level = player.serverLevel();
    var routes = RopeRoutes.get(level);
    if (routes.lines.get(line.id) != line || player.getInventory().selected != input.keys()) return;
    var stack = player.getMainHandItem();
    if (input.action() == Action.DROP) {
      release(player, grip.velocity);
      return;
    }
    if (!player.mayBuild()
        || WORK.values().stream().anyMatch(w -> w.line == line)
        || GRIPS.values().stream().anyMatch(g -> g != grip && g.line == line)) {
      hint(player, "occupied");
      return;
    }
    int end = (int) grip.index;
    var terrain = new RopeTerrain(level);
    if (input.action() == Action.PAY_OUT) {
      if (flying(player)
          || !player.onGround()
          || !grounded(player)
          || !stack.is(RopeItems.ROPE.get())
          || line.units() >= RopeLine.LIMIT
          || !level.mayInteract(player, BlockPos.containing(line.at(end)))) return;
      Vec3 hand = player.position().add(reach(player));
      if (hand.distanceTo(grip.carry.pivot()) < grip.carry.length() - .35) return;
      RopeExtension.add(line, end, terrain);
      if (end != 0) grip.index = line.end();
      grip.carry = carry(player, grip);
      stack.consume(1, player);
      routes.setDirty();
      sendHold(player, true);
      return;
    }
    var target = support(player, RopeLine.Kind.KNOT);
    if (target == null) {
      hint(player, "support");
      return;
    }
    // Placing an iron eye creates a zero-length route for targeting and clipping.
    // Consume only that placeholder, and only after the new tie has succeeded.
    RopeLine empty = null;
    for (var route : routes.lines.values()) {
      for (var other : route.supports.values()) {
        if (other.pin().distanceToSqr(target.pin()) >= .09) continue;
        if (route.units() != 0
            || !target.equals(other)
            || occupied(route)
            || WORK.values().stream().anyMatch(w -> w.line == route)) {
          hint(player, "taken");
          return;
        }
        empty = route;
      }
    }
    var result = FixedSpan.tie(line, end, target, terrain);
    if (result != FixedSpan.Result.TIED) {
      hint(player, result.name().toLowerCase(java.util.Locale.ROOT));
      return;
    }
    if (empty != null) {
      routes.lines.remove(empty.id);
      broadcast(level, empty, false);
    }
    routes.setDirty();
    release(player, grip.velocity);
    hint(player, "tied");
    level.playSound(null, target.block(), SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, .7f, 1);
  }

  private static void install(ServerPlayer player, Grip grip, ItemStack stack) {
    grip.windup = -1;
    var line = grip.line;
    int index = (int) Math.round(grip.index);
    if (line.supports.containsKey(index) || line.stoppers.containsKey(index)) {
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
    start(player, line, hand, action, false);
  }

  private static void start(
      ServerPlayer player, RopeLine line, InteractionHand hand, Operation action, boolean farEnd) {
    if (WORK.values().stream()
        .anyMatch(
            w ->
                w.line == line
                    && (action.adjustment()
                        || w.action.adjustment()
                        || action == Operation.REEL
                        || w.action == Operation.REEL
                        || w.action == action))) return;
    var work = new Work(line, hand, action, player);
    work.farEnd = farEnd;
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
    if (work.action.adjustment()) {
      int end = work.farEnd ? line.end() : 0;
      var span = FixedSpan.at(line, end);
      if (span == null
          || line.revision != work.revision
          || occupied(line)
          || !work.stack.is(RopeItems.ROPE.get())
          || !player.onGround()
          || !grounded(player)
          || flying(player)
          || !close(player, line.at(end))
          || !level.mayInteract(player, line.supports.get(end).block())) return false;
      var result = span.adjust(line, work.action == Operation.LOOSEN, new RopeTerrain(level));
      work.revision = line.revision;
      routes.setDirty();
      if (result == FixedSpan.Result.RETURNED) give(player);
      else if (result == FixedSpan.Result.ADDED) work.stack.consume(1, player);
      else {
        hint(player, result.name().toLowerCase(java.util.Locale.ROOT));
        return false;
      }
      return true;
    }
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
    line.loosen(index);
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
      if (g != null && g.line == line) {
        if (g.picks != null) g.unclipPicks();
        else release(p, g.velocity);
      }
    }
    for (var index : line.stoppers.keySet())
      Block.popResource(
          level,
          BlockPos.containing(line.at(index)),
          new ItemStack(RopeItems.stopper(line.stoppers.get(index))));
    for (int i = 1; i < line.end(); i += 2)
      Block.popResource(
          level, BlockPos.containing(line.points.get(i)), new ItemStack(RopeItems.ROPE.get()));
    broadcast(level, line, false);
  }

  private static void sendHold(ServerPlayer p, boolean held) {
    var grip = GRIPS.get(p);
    if (grip == null || grip.rider.mode != Mode.TETHER) TetherResume.clear(p);
    if (p.connection == null || !p.connection.hasChannel(RopeNetwork.Hold.TYPE)) return;
    var worn = grip != null && grip.attached() ? ClimbingGear.worn(p) : ItemStack.EMPTY;
    PacketDistributor.sendToPlayersTrackingEntityAndSelf(
        p,
        new RopeNetwork.Hold(
            p.level().dimension().location(),
            p.getId(),
            held,
            p.position(),
            grip == null ? RopeNetwork.NONE : grip.line.id,
            grip == null ? 0 : grip.index,
            grip == null ? Mode.HAND : grip.rider.mode,
            !worn.isEmpty(),
            // A stopper arrests the trolley, but only a tether can support a hands-free pose.
            grip != null && grip.rider.stopped && !worn.isEmpty(),
            worn.is(RopeItems.REINFORCED_TETHER.get()),
            grip != null
                && grip.device != null
                && grip.device.is(RopeItems.REINFORCED_TROLLEY.get()),
            grip == null ? 0 : grip.rider.releasing,
            grip == null ? 0 : grip.rider.crossing,
            grip == null ? null : grip.pin,
            grip == null || grip.picks == null ? null : grip.picks.stroke(),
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
    var g = GRIPS.remove(event.getEntity());
    if (event.getEntity() instanceof ServerPlayer p && g != null && g.rider.mode == Mode.TETHER)
      TetherResume.remember(p, g.line, g.index, g.pin != null, g.rider);
    WORK.remove(event.getEntity());
  }

  @SubscribeEvent
  public static void login(PlayerEvent.PlayerLoggedInEvent event) {
    if (!(event.getEntity() instanceof ServerPlayer p)) return;
    var tag = TetherResume.take(p);
    if (tag == null || !Ledges.available(p)) return;
    var line = RopeRoutes.get(p.serverLevel()).lines.get(tag.getUUID("line"));
    if (!TetherResume.matches(line, tag)) return;
    double index = tag.getDouble("index");
    if (line.at(index).distanceTo(waist(p, p.position())) > TETHER_LENGTH + .25) return;
    var g = new Grip(line, index);
    g.rider.reset(Mode.TETHER);
    g.rider.exhaustionHang = tag.getBoolean("under_load");
    g.rider.lowering = Math.clamp(tag.getDouble("lowering"), 0, TETHER_LENGTH - 1.55);
    g.lastFeet = p.position();
    if (tag.getBoolean("fixed")) g.pin = line.at(index);
    GRIPS.put(p, g);
  }

  @SubscribeEvent
  public static void change(PlayerEvent.PlayerChangedDimensionEvent event) {
    if (event.getEntity() instanceof ServerPlayer p) TetherResume.clear(p);
    GRIPS.remove(event.getEntity());
    WORK.remove(event.getEntity());
  }

  @SubscribeEvent
  public static void death(LivingDeathEvent event) {
    if (event.getEntity() instanceof ServerPlayer p) {
      TetherResume.clear(p);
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
                : List.of(),
            visible ? Map.copyOf(line.stoppers) : Map.of());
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
      var grip = GRIPS.get(player);
      if (grip != null && grip.picks != null && grip.pin == null)
        prepare(player, grip, new ArrayList<>());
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
    boolean reel = g.traversal.reeling(g.keys);
    if (g.pin != null && (!validPin(g) || ClimbingGear.worn(p).isEmpty())) {
      if (g.picks == null) {
        release(p, g.velocity);
        return;
      }
      g.unclipPicks();
    }
    if (g.rider.mode != Mode.HAND
        || !flight && (!grounded || reel) && !StaminaReserve.get(p).hasAvailableStamina()) {
      g.carry = null;
      if (!prepareGear(p, g, loads)) return;
    }
    Vec3 hand = p.position().add(reach(p));
    boolean walking = flight || !reel && (grounded || g.carry != null && g.carry.slack(hand));
    g.carry = walking ? carry(p, g) : null;
    g.climbing = false;
    if (g.carry != null) {
      if (grounded
          && !flight
          && g.index == line.end()
          && line.stoppers.isEmpty()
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

  // Only a loose end carried on foot belongs at the offhand.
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
    Vec3 aim;
    if (g.rider.mode == Mode.PICKS) aim = old.add(g.pickStep);
    else if (g.rider.mode == Mode.TETHER && g.pin != null && grounded(p)) aim = old;
    else if (g.rider.mode == Mode.TETHER)
      aim =
          (g.pin == null ? line.at(g.index) : g.pin)
              .subtract(0, p.getBbHeight() * .53 + 1.55 + g.rider.lowering, 0);
    else {
      Vec3 tangent =
          line.at(Math.min(line.end(), g.index + .5))
              .subtract(line.at(Math.max(0, g.index - .5)))
              .normalize();
      var reach =
          RiderState.suspension(
              g.rider.mode, tangent, p.getBbWidth(), p.getBbHeight(), p.getYRot());
      aim = line.at(g.index).subtract(reach);
    }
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
      Vec3 movement =
          step.scale(Math.min(1, (g.rider.riding() ? .7 : .4) / Math.max(.001, step.length())));
      Vec3 actual = collide(p, movement);
      if (g.rider.mode == Mode.HAND
          && pressed(g, RopeNetwork.OUT)
          && movement.y < -.01
          && actual.y > movement.y + .001) {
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
