package io.github.alittlemorecraft.endurance.rope;

import io.github.alittlemorecraft.endurance.hook.HookClient;
import io.github.alittlemorecraft.endurance.hook.RopeHand;
import io.github.alittlemorecraft.endurance.ledge.Ledges;
import io.github.alittlemorecraft.endurance.rope.RopeNetwork.Action;
import io.github.alittlemorecraft.endurance.rope.RopeNetwork.Input;
import io.github.alittlemorecraft.endurance.rope.RopeNetwork.View;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "endurance", value = Dist.CLIENT)
public final class RopeClient {
  private static final Map<UUID, Frame> LINES = new HashMap<>();

  private record Rider(RopeNetwork.Hold state, int tick) {}

  private static final Map<Integer, Rider> RIDERS = new HashMap<>();
  private static ClientLevel level;
  private static Player held;
  private static RopeCarry carry;
  private static Vec3 suspendedFeet;
  private static boolean use, attack, jump;
  private static int tick;
  private static double renderedAt;
  private static int windup = -1;
  private static int slot;

  public static double charge(Player player, float partial) {
    if (windup < 0 || player != held || !player.onGround() || carry == null) return -1;
    int age = tick - windup;
    int limit = RopeThrow.affordable(player, RopeThrow.FULL);
    return Math.clamp(Math.min(age + partial, limit) / RopeThrow.FULL, 0, 1);
  }

  private RopeClient() {}

  record Frame(View view, List<Vec3> last, double received, double duration) {
    ArrayList<Vec3> positions(float partial) {
      return sample(tick + (double) partial);
    }

    private ArrayList<Vec3> sample(double time) {
      double factor = Math.clamp((time - received) / duration, 0, 1);
      var points = new ArrayList<Vec3>(view.points().size());
      for (int i = 0; i < view.points().size(); i++)
        points.add(last.get(i).lerp(view.points().get(i), factor));
      return points;
    }

    List<Vec3> previous(View next, double time) {
      // An update may arrive mid-blend or together with another packet.
      // Continue from the displayed shape, even when no tick has elapsed.
      List<Vec3> source = time >= received + duration ? view.points() : sample(time);
      int change = next.points().size() - view.points().size();
      if (change == 0) {
        if (view.revision() == next.revision()) return source;
        if (view.fittings().size() != next.fittings().size()) return next.points();
        // Sliding changes which vertex sits in the eye, but all other
        // material points still correspond across snapshots.
        var result = new ArrayList<>(source);
        for (int i = 0; i < next.fittings().size(); i++) {
          var before = view.fittings().get(i);
          var after = next.fittings().get(i);
          if (before.kind() != after.kind()
              || before.face() != after.face()
              || !before.block().equals(after.block())
              || before.index() != after.index() && after.kind() != RopeLine.Kind.RING)
            return next.points();
          result.set(after.index(), next.points().get(after.index()));
        }
        return result;
      }
      // A head and a tail insertion have different material correspondences.
      // Interpolating a new tail as a head insertion drags the entire span back.
      if (change > 0) return next.points();
      if (Math.abs(change) != 2
          || view.fittings().size() != 1
          || next.fittings().size() != 1
          || view.fittings().getFirst().index() != 0
          || !view.fittings().equals(next.fittings())) return next.points();
      var result = new ArrayList<Vec3>(next.points().size());
      for (int i = 0; i < next.points().size(); i++)
        result.add(source.get(i == 0 ? 0 : Math.max(0, i - change)));
      return result;
    }
  }

  private static void world(Minecraft game) {
    if (game.level == level) return;
    level = game.level;
    renderedAt = tick;
    RopeHand.clearTarget();
    held = null;
    carry = null;
    suspendedFeet = null;
    use = attack = jump = false;
    windup = -1;
    LINES.clear();
    RIDERS.clear();
  }

  static void update(View v) {
    world(Minecraft.getInstance());
    if (level == null || !level.dimension().location().equals(v.dimension())) return;
    if (v.points().isEmpty()) LINES.remove(v.id());
    else {
      var old = LINES.get(v.id());
      double now = Math.max(tick - 1., renderedAt);
      var last = old == null ? v.points() : old.previous(v, now);
      // The server sends loaded lines every tick and free lines every other tick.
      boolean loaded = RIDERS.values().stream().anyMatch(r -> r.state.line().equals(v.id()));
      LINES.put(v.id(), new Frame(v, last, now, loaded ? 1.2 : 2.2));
    }
  }

  static void position(RopeNetwork.Hold state) {
    var mc = Minecraft.getInstance();
    world(mc);
    if (level == null
        || mc.player == null
        || !state.dimension().equals(level.dimension().location())) return;
    if (state.active()) RIDERS.put(state.player(), new Rider(state, tick));
    else RIDERS.remove(state.player());
    if (state.player() != mc.player.getId()) return;
    held = state.active() ? mc.player : null;
    if (held == null || state.carry() == null) windup = -1;
    carry = state.carry();
    if (held == null || carry != null) RopeHand.clearTarget();
    suspendedFeet = held != null && carry == null ? state.feet() : null;
  }

  public static Vec3 supportOffset(int player, Vec3 palm) {
    var rider = RIDERS.get(player);
    if (rider == null || rider.state.carry() != null) return Vec3.ZERO;
    var frame = LINES.get(rider.state.line());
    if (frame != null) {
      for (var fitting : frame.view.fittings()) {
        double links = rider.state.index() - fitting.index();
        if (Math.abs(links) < .5)
          return RopeMesh.supportOffset(palm, frame.view.points().get(fitting.index()), links);
      }
    }
    return Vec3.ZERO;
  }

  static boolean gripping(Player p) {
    return p.level() == level && (held == p || RIDERS.containsKey(p.getId()));
  }

  static boolean suspended(Player player) {
    return held == player && carry == null;
  }

  public static boolean usesHand(Player player, InteractionHand hand) {
    return hand == InteractionHand.OFF_HAND
        && held == player
        && player != null
        && player.isAlive()
        && !player.isSpectator();
  }

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void hand(RenderHandEvent event) {
    if (!usesHand(Minecraft.getInstance().player, event.getHand())) return;
    RopeHand.render(event);
    event.setCanceled(true);
  }

  public static void afterTravel(Player player) {
    if (player != held || carry == null) return;
    Vec3 correction = carry.correction(player, new Vec3(player.xo, player.yo, player.zo));
    if (correction == Vec3.ZERO) return;
    player.setPos(player.position().add(Ropes.collide(player, correction)));
    player.setDeltaMovement(carry.tangent(player.getDeltaMovement(), correction));
  }

  public static boolean capturedAttack() {
    return attack;
  }

  public static boolean press(boolean using) {
    var mc = Minecraft.getInstance();
    world(mc);
    Player p = mc.player;
    if (p == null || level == null || mc.screen != null || p.isSpectator() || p.isUsingItem())
      return false;
    if (using ? use : attack) return true;
    if (using && attack && windup >= 0) {
      windup = -1;
      send(Action.STOP, 0);
      return true;
    }
    if (using && attack || !using && use) return true;
    if (Ledges.hanging(p) || HookClient.deployed(p)) return false;
    var hand = InteractionHand.MAIN_HAND;
    View line = null;
    double index = 0;
    boolean hanging = suspended(p);
    boolean extend = !using && hanging && p.getMainHandItem().is(RopeItems.ROPE.get());
    boolean air = Ropes.flying(p) || !p.onGround() || p.getDeltaMovement().y > .01;
    if (using && hanging) return transfer(mc, p);
    if (gripping(p) && !extend) {
      if (!using
          && (p.getOffhandItem().is(RopeItems.ANCHOR.get())
              || p.getOffhandItem().is(RopeItems.RING.get()))
          && !p.getMainHandItem().is(RopeItems.ANCHOR.get())
          && !p.getMainHandItem().is(RopeItems.RING.get())) hand = InteractionHand.OFF_HAND;
    } else {
      double range = p.blockInteractionRange();
      var hit = p.pick(range, 1, false);
      boolean piton =
          hit instanceof BlockHitResult block
              && hit.getType() == HitResult.Type.BLOCK
              && level.getBlockState(block.getBlockPos()).is(RopeItems.PITON.get());
      if (piton && !using && !extend) return false;
      if (hit.getType() != HitResult.Type.MISS)
        range = p.getEyePosition().distanceTo(hit.getLocation()) + (piton ? .24 : 0);
      double distance = Double.POSITIVE_INFINITY;
      for (var frame : LINES.values()) {
        var target =
            RopeTarget.aim(
                p.getEyePosition(),
                p.getLookAngle(),
                range,
                frame.positions(mc.getTimer().getGameTimeDeltaPartialTick(false)));
        if (target == null || target.distance() >= distance) continue;
        if (extend && !frame.view.id().equals(RIDERS.get(p.getId()).state.line())) continue;
        distance = target.distance();
        line = frame.view;
        index = target.index();
      }
      if (!extend && line == null) {
        if (!using
            || !(hit instanceof BlockHitResult block)
            || hit.getType() != HitResult.Type.BLOCK) return false;
        if (!p.getMainHandItem().is(RopeItems.ROPE.get())
            && !p.getMainHandItem().is(RopeItems.ANCHOR.get())) hand = InteractionHand.OFF_HAND;
        var stack = p.getItemInHand(hand);
        if (!stack.is(RopeItems.ANCHOR.get())
            && !(stack.is(RopeItems.ROPE.get())
                && (piton || Ropes.wrap(level.getBlockState(block.getBlockPos()))))) return false;
      } else if (!extend && !using) {
        int i = (int) Math.round(index);
        if (line.fittings().stream()
            .noneMatch(
                f ->
                    f.index() == i || i == 1 && f.index() == 0 && f.kind() == RopeLine.Kind.ANCHOR))
          return false;
      } else if (!p.getMainHandItem().is(Items.SHEARS)
          && !p.getMainHandItem().is(RopeItems.ROPE.get())
          && (p.getOffhandItem().is(RopeItems.ROPE.get()) || p.getOffhandItem().is(Items.SHEARS)))
        hand = InteractionHand.OFF_HAND;
    }
    if (using
        && line != null
        && !p.getItemInHand(hand).is(Items.SHEARS)
        && (air || !p.getItemInHand(hand).is(RopeItems.ROPE.get()))) {
      if (!RopeTarget.reachable(
          p,
          line.points()
              .get((int) index)
              .lerp(
                  line.points().get(Math.min(line.points().size() - 1, (int) index + 1)),
                  index - (int) index))) {
        p.displayClientMessage(
            net.minecraft.network.chat.Component.translatable("endurance.rope.hint.closer"), true);
        use = true;
        return true;
      }
    }
    if (using) use = true;
    else {
      attack = true;
      var stack = p.getItemInHand(hand);
      if (held == p
          && carry != null
          && p.onGround()
          && !stack.is(RopeItems.ANCHOR.get())
          && !stack.is(RopeItems.RING.get())) {
        windup = tick;
        slot = p.getInventory().selected;
      }
    }
    PacketDistributor.sendToServer(
        new Input(
            using ? Action.USE : Action.ATTACK,
            hand,
            line == null ? RopeNetwork.NONE : line.id(),
            line == null ? 0 : line.revision(),
            index,
            using && air ? RopeNetwork.AIR : 0));
    return true;
  }

  // Search past the strand already in hand. Send a distinct action so a stale
  // or obstructed target can never become an unconditional release.
  private static boolean transfer(Minecraft game, Player player) {
    use = true;
    var rider = RIDERS.get(player.getId()).state;
    Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
    double range = player.blockInteractionRange();
    RopeTarget best = null;
    View target = null;
    boolean ambiguous = false;
    for (var frame : LINES.values()) {
      if (frame.view.points().size() < 2) continue;
      var points = frame.positions(game.getTimer().getGameTimeDeltaPartialTick(false));
      var hit =
          frame.view.id().equals(rider.line())
              ? RopeTarget.across(eye, look, range, points, frame.view.fittings(), rider.index())
              : RopeTarget.aim(eye, look, range, points);
      if (hit == null) continue;
      if (best != null
          && Math.abs(hit.distance() - best.distance()) < .05
          && Math.abs(hit.miss() - best.miss()) < .0025) {
        ambiguous = true;
        continue;
      }
      if (best == null || hit.distance() < best.distance()) {
        best = hit;
        target = frame.view;
        ambiguous = false;
      }
    }
    if (ambiguous) return true;
    if (target == null) send(Action.USE, 0);
    else
      PacketDistributor.sendToServer(
          new Input(
              Action.TRANSFER,
              InteractionHand.MAIN_HAND,
              target.id(),
              target.revision(),
              best.index(),
              0));
    return true;
  }

  private static void send(Action action, int keys) {
    PacketDistributor.sendToServer(
        new Input(action, InteractionHand.MAIN_HAND, RopeNetwork.NONE, 0, 0, keys));
  }

  @SubscribeEvent
  public static void tick(ClientTickEvent.Post event) {
    var game = Minecraft.getInstance();
    world(game);
    if (level == null || game.player == null) return;
    if (windup >= 0
        && (game.screen != null
            || !game.isWindowActive()
            || game.isPaused()
            || held != game.player
            || !held.onGround()
            || carry == null
            || held.getInventory().selected != slot)) {
      windup = -1;
      send(Action.STOP, 0);
    }
    if (game.isPaused()) return;
    tick++;
    // Local holds end by server acknowledgement, including during a delayed update.
    Rider local = RIDERS.get(game.player.getId());
    LINES
        .values()
        .removeIf(
            f ->
                tick - f.received > 15
                    && (local == null || !local.state.line().equals(f.view.id())));
    RIDERS
        .entrySet()
        .removeIf(
            entry -> entry.getKey() != game.player.getId() && tick - entry.getValue().tick > 15);
    if (held != null && (game.player != held || !RIDERS.containsKey(held.getId()))) {
      held = null;
      carry = null;
      suspendedFeet = null;
    }
    if (use || attack) {
      if (game.screen != null
          || use && !game.options.keyUse.isDown()
          || attack && !game.options.keyAttack.isDown()) {
        use = attack = false;
        send(windup >= 0 && held != null ? Action.THROW : Action.STOP, 0);
        windup = -1;
      } else send(Action.CONTINUE, 0);
    }
  }

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void controls(MovementInputUpdateEvent event) {
    var game = Minecraft.getInstance();
    var options = game.options;
    boolean edge = options.keyJump.isDown() && !jump;
    jump = options.keyJump.isDown();
    if (held == null || event.getEntity() != held) return;
    held.setSprinting(false);
    if (Ropes.flying(held)) {
      send(Action.MOVE, 0);
      return;
    }
    // Suspended travel uses setPos, so onGround can still describe the last
    // step before climbing. The server tests real footing at the press.
    boolean push = edge && carry == null;
    int keys =
        (HookClient.reelIn() ? RopeNetwork.IN : 0)
            | (HookClient.reelOut() ? RopeNetwork.OUT : 0)
            | (options.keyLeft.isDown() ? RopeNetwork.LEFT : 0)
            | (options.keyRight.isDown() ? RopeNetwork.RIGHT : 0)
            | (options.keyUp.isDown() ? RopeNetwork.FORWARD : 0)
            | (options.keyDown.isDown() ? RopeNetwork.BACK : 0)
            | (push ? RopeNetwork.JUMP : 0);
    send(Action.MOVE, game.screen == null ? keys : 0);
    if (carry == null) event.getInput().jumping = false;
    event.getInput().shiftKeyDown = false;
    if (carry != null) return;
    if (suspendedFeet != null) {
      Vec3 feet = held.position();
      double error = feet.distanceTo(suspendedFeet);
      held.setPos(error > .8 ? suspendedFeet : feet.lerp(suspendedFeet, .78));
    }
    event.getInput().forwardImpulse = 0;
    event.getInput().leftImpulse = 0;
    held.setSprinting(false);
  }

  @SubscribeEvent
  public static void render(RenderLevelStageEvent event) {
    if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES
        || LINES.isEmpty()
        || level == null
        || level != Minecraft.getInstance().level) return;
    var game = Minecraft.getInstance();
    var renderer = RopeRenderer.world(event, level);
    var terrain = new RopeTerrain(level);
    RopeHand.clearTarget();
    var partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
    renderedAt = tick + (double) partial;
    for (var frame : LINES.values()) {
      var points = frame.positions(partial);
      var fixed = new java.util.BitSet();
      for (var fitting : frame.view.fittings()) fixed.set(fitting.index());
      double localGrip = -1;
      for (var rider : RIDERS.values()) {
        var state = rider.state;
        if (!state.line().equals(frame.view.id())
            || !(level.getEntity(state.player()) instanceof Player player)) continue;
        int index = (int) Math.round(state.index());
        if (state.index() < 0 || state.index() > points.size() - 1) continue;
        boolean local = player == game.player && game.options.getCameraType().isFirstPerson();
        if (!local) {
          var offset = HookClient.ropePalm(player.getId());
          if (offset != null) {
            Vec3 palm = event.getCamera().getPosition().add(offset);
            if (palm.distanceToSqr(player.getPosition(partial).add(Ropes.reach(player))) < 1) {
              RopeMesh.grip(points, fixed, state.index(), palm);
              continue;
            }
          }
        }
        if (state.carry() == null
            || fixed.get(index)
            || local && index != 0 && index != points.size() - 1) {
          if (local) localGrip = state.index();
          continue;
        }
        var socket =
            local
                ? RopeHand.socket(event, player)
                : player
                    .getPosition(partial)
                    .add(
                        Ropes.reach(player)
                            .yRot(
                                (float)
                                    Math.toRadians(
                                        player.getYRot() - player.getViewYRot(partial))));
        if (local) {
          int span = points.size() - 1;
          for (var fitting : frame.view.fittings())
            span = Math.min(span, Math.abs(index - fitting.index()));
          for (var other : RIDERS.values()) {
            if (other == rider || !other.state.line().equals(state.line())) continue;
            span = Math.min(span, Math.abs(index - (int) Math.round(other.state.index())));
          }
          var inward = new Vec3(event.getCamera().getLeftVector());
          if (player.getMainArm() == HumanoidArm.RIGHT) inward = inward.scale(-1);
          int links = (int) Math.floor(state.carry().length() * 2);
          RopeMesh.alignHand(points, index, Math.min(span, links), socket, inward);
          // A fast turn rotates the viewmodel between the world and hand passes.
          // Project the resolved tip back into this frame's hand pass, too.
          localGrip = index;
        } else RopeMesh.grip(points, fixed, state.index(), socket);
      }
      // Interpolating between two safe positions around a lip can cut a
      // corner, as can adjusting the carried end for the hand projection.
      RopeTerrain.resolve(points, fixed::get, terrain, null);
      var strand = renderer.line(points, frame.view.fittings(), terrain, localGrip);
      if (strand != null) RopeHand.follow(event, strand.path(), strand.grip());
    }
    renderer.finish();
  }
}
