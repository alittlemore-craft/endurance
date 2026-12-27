package io.github.alittlemorecraft.endurance.rope;

import io.github.alittlemorecraft.endurance.hook.HookClient;
import io.github.alittlemorecraft.endurance.hook.RopeHand;
import io.github.alittlemorecraft.endurance.hook.mixin.RopeSlotSync;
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
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "endurance", value = Dist.CLIENT)
public final class RopeClient {
  private static final Map<UUID, Frame> LINES = new HashMap<>();

  private record Rider(
      RopeNetwork.Hold state,
      int tick,
      RopeAnimation.Motion motion,
      double received,
      double loadAtReceipt,
      RopeAnimation.Frame previous,
      RopeAnimation.Turn turn,
      boolean upright) {
    RopeAnimation.Frame sample(double now) {
      return previous.blend(RopeAnimation.Frame.of(state), (now - received) / 1.2);
    }

    // Reach back for the handle during the crossing hold, before the trolley rolls again.
    static boolean supported(RopeNetwork.Hold state) {
      return state.resting() && state.crossing() == 0;
    }

    float load(double now) {
      if (state.mode() == RiderState.Mode.TETHER) return 1;
      if (state.mode() != RiderState.Mode.TROLLEY || !state.tether()) return 0;
      double step = Math.max(0, now - received) / 7;
      return (float) Math.clamp(loadAtReceipt + (supported(state) ? step : -step), 0, 1);
    }

    boolean tracksFeet() {
      return state.carry() == null && state.mode() != RiderState.Mode.TETHER;
    }
  }

  private static final Map<Integer, Rider> RIDERS = new HashMap<>();
  private static ClientLevel level;
  private static RopeSelection.Hit selected;
  private static Player held;
  private static RopeCarry carry;
  private static Vec3 suspendedFeet;
  private static boolean use, attack, jump;
  private static int tick;
  private static double renderedAt;
  private static int windup = -1;
  private static int slot;
  private static int useStarted = -1;
  private static Input pending;
  private static final int TAP_TICKS = 4;

  record Feed(UUID line, int slot, int started, Action tap) {
    boolean valid(UUID current, int selected, boolean carrying, boolean stock, boolean focused) {
      return carrying && stock && focused && slot == selected && line.equals(current);
    }

    Action release(int tick, Action target) {
      if (tick - started > TAP_TICKS) return null;
      return tap == Action.TIE ? Action.TIE : target;
    }

    boolean paying(int tick) {
      // Travel runs before ClientTickEvent.Post increments the tap clock.
      return tick - started >= TAP_TICKS;
    }
  }

  private static Feed feed;
  private static boolean waitForUseRelease;
  private static boolean jumpHeld;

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

    Vec3 contact(double at, float partial) {
      // A cut can shorten the line before the rider's new Hold reaches the client.
      if (at < 0 || at > view.points().size() - 1) return null;
      double factor = blend(tick + (double) partial);
      int a = (int) at, b = (int) Math.ceil(at);
      return point(a, factor).lerp(point(b, factor), at - a);
    }

    private double blend(double time) {
      return Math.clamp((time - received) / duration, 0, 1);
    }

    private Vec3 point(int i, double factor) {
      return last.get(i).lerp(view.points().get(i), factor);
    }

    private ArrayList<Vec3> sample(double time) {
      double factor = blend(time);
      var points = new ArrayList<Vec3>(view.points().size());
      for (int i = 0; i < view.points().size(); i++) points.add(point(i, factor));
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
    selected = null;
    renderedAt = tick;
    RopeHand.clearTarget();
    held = null;
    carry = null;
    suspendedFeet = null;
    use = attack = jump = jumpHeld = false;
    useStarted = -1;
    pending = null;
    feed = null;
    waitForUseRelease = false;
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

  // Decide once per mount. Sway during a stroke must not change the number of grips.
  private static boolean uprightLine(RopeNetwork.Hold state) {
    var line = LINES.get(state.line());
    if (line == null || state.mode() != RiderState.Mode.HAND) return false;
    var points = line.view.points();
    return points.size() > 1
        && Math.abs(points.getLast().y - points.getFirst().y) > .493 * (points.size() - 1);
  }

  static void position(RopeNetwork.Hold state) {
    var mc = Minecraft.getInstance();
    world(mc);
    if (level == null
        || mc.player == null
        || !state.dimension().equals(level.dimension().location())) return;
    if (state.active()) {
      var old = RIDERS.get(state.player());
      var motion =
          old == null ? RopeAnimation.Motion.begin(tick) : old.motion.next(old.state, state, tick);
      double now = Math.max(tick - 1., renderedAt);
      boolean continuous =
          old != null
              && old.state.mode() == state.mode()
              && old.state.line().equals(state.line())
              && old.state.feet().distanceToSqr(state.feet()) < 4;
      RIDERS.put(
          state.player(),
          new Rider(
              state,
              tick,
              motion,
              now,
              continuous ? old.load(now) : Rider.supported(state) ? 1 : 0,
              continuous ? old.sample(now) : RopeAnimation.Frame.of(state),
              continuous ? old.turn : new RopeAnimation.Turn(),
              continuous ? old.upright : uprightLine(state)));
    } else RIDERS.remove(state.player());
    if (state.player() != mc.player.getId()) return;
    if (held == null
        || !state.active()
        || state.mode() == RiderState.Mode.HAND
        || state.mode() == RiderState.Mode.PICKS) {
      pending = null;
      useStarted = -1;
      jumpHeld = false;
    }
    held = state.active() ? mc.player : null;
    if (feed != null && (held == null || state.carry() == null || !state.line().equals(feed.line)))
      feed = null;
    if (held == null || state.carry() == null) windup = -1;
    carry = state.carry();
    if (held == null || carry != null) RopeHand.clearTarget();
    suspendedFeet = held != null && carry == null ? state.feet() : null;
  }

  public static Vec3 supportOffset(int player, Vec3 palm) {
    var rider = RIDERS.get(player);
    if (rider == null || rider.state.carry() != null || rider.tracksFeet()) return Vec3.ZERO;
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

  private static HookClient.BodyPose firstPersonBody;

  public static void captureBody(
      com.mojang.blaze3d.vertex.PoseStack stack, net.minecraft.client.model.PlayerModel<?> model) {
    firstPersonBody =
        new HookClient.BodyPose(
            bodyPart(stack, model.body),
            bodyPart(stack, model.leftLeg),
            bodyPart(stack, model.rightLeg));
  }

  public static void captureBody(
      com.mojang.blaze3d.vertex.PoseStack stack, net.minecraft.client.model.geom.ModelPart body) {
    firstPersonBody = new HookClient.BodyPose(bodyPart(stack, body), null, null);
  }

  private static org.joml.Matrix4f bodyPart(
      com.mojang.blaze3d.vertex.PoseStack stack, net.minecraft.client.model.geom.ModelPart part) {
    stack.pushPose();
    try {
      part.translateAndRotate(stack);
      return new org.joml.Matrix4f(stack.last().pose());
    } finally {
      stack.popPose();
    }
  }

  static HookClient.BodyPose firstPersonBody() {
    return firstPersonBody;
  }

  static org.joml.Matrix4fc firstPersonTorso() {
    return firstPersonBody == null ? null : firstPersonBody.torso();
  }

  static boolean gripping(Player p) {
    return p.level() == level && (held == p || RIDERS.containsKey(p.getId()));
  }

  static boolean suspended(Player player) {
    return held == player && carry == null;
  }

  public static Vec3 gripEye(Player player, float partial) {
    var rider = RIDERS.get(player.getId());
    if (rider == null
        || !rider.tracksFeet()
        || rider.state.mode() == RiderState.Mode.PICKS
        || rider.state.mode() == RiderState.Mode.TETHER) return Vec3.ZERO;
    int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
    double shoulder = rider.state.mode() == RiderState.Mode.WRENCH ? side * .31 : 0;
    return new Vec3(shoulder * player.getBbWidth(), 0, -.39 * player.getBbWidth())
        .yRot((float) -Math.toRadians(player.getViewYRot(partial)));
  }

  public static boolean insideRider(Player player, float partial) {
    var game = Minecraft.getInstance();
    var camera = game.gameRenderer.getMainCamera();
    if (player != game.player || !camera.isDetached() || camera.getEntity() != player) return false;
    var feet = visualFeet(player, partial);
    if (feet == null) return false;
    // Include the space taken up by the shoulder offset and head accessories.
    double radius = player.getBbWidth() * 1.65;
    return camera.getPosition().distanceToSqr(feet.add(0, player.getEyeHeight(), 0))
        < radius * radius;
  }

  public static boolean hanging(Player player) {
    var rider = RIDERS.get(player.getId());
    return rider != null && rider.tracksFeet() && rider.state.mode() != RiderState.Mode.PICKS;
  }

  public static Vec3 visualFeet(Player player, float partial) {
    if (player.level() == level && hanging(player)) return animation(player, partial).feet();
    return cameraFeet(player, partial);
  }

  public static Vec3 cameraFeet(Player player, float partial) {
    var rider = RIDERS.get(player.getId());
    return rider != null && rider.tracksFeet() && player.level() == level
        ? rider.sample(tick + (double) partial).feet()
        : null;
  }

  static WrenchPose wrenchPose(Player player, Vec3 pin, Vec3 along, float partial) {
    var rider = RIDERS.get(player.getId());
    int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
    return WrenchPose.at(
        pin, along, side * rider.motion.swing().sample(tick + (double) partial - rider.received));
  }

  public static io.github.alittlemorecraft.endurance.ledge.LedgeAnimation animation(
      Player p, float partial) {
    var rider = RIDERS.get(p.getId());
    if (rider == null) return null;
    var line = LINES.get(rider.state.line());
    double now = tick + (double) partial;
    var frame = rider.sample(now);
    double index = rider.tracksFeet() ? frame.index() : rider.state.index();
    Vec3 point =
        rider.state.anchor() != null
            ? rider.state.anchor()
            : line == null ? null : line.contact(index, partial);
    RopeGrips grips = null;
    if (point != null && line != null && rider.state.carry() == null) {
      var mode = rider.state.mode();
      int end = line.view.points().size() - 1;
      if (mode == RiderState.Mode.TROLLEY || mode == RiderState.Mode.WRENCH) {
        double delta = mode == RiderState.Mode.WRENCH ? .13 : .65;
        var before = line.contact(Math.max(0, index - delta), partial);
        var after = line.contact(Math.min(end, index + delta), partial);
        Vec3 along = after.subtract(before).normalize();
        if (along.lengthSqr() < .01) along = new Vec3(0, 1, 0);
        if (mode == RiderState.Mode.TROLLEY) {
          grips =
              TrolleyPose.at(point, along, rider.state.reinforcedTrolley())
                  .contacts(p.getViewYRot(partial));
        } else {
          int side = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
          grips = wrenchPose(p, point, along, partial).grips(side);
        }
      } else if (mode == RiderState.Mode.HAND) {
        grips =
            RopeGrips.traverse(
                at -> line.contact(at, partial),
                index,
                end,
                p.getViewYRot(partial),
                p.getBbWidth(),
                rider.motion.exertion(now - rider.received),
                rider.upright);
      }
    }
    return RopeAnimation.sample(
        p,
        rider.state,
        rider.motion,
        frame,
        rider.turn,
        point,
        grips,
        now,
        partial,
        rider.load(now));
  }

  public static float pickSwing(Player player, boolean right, float partial) {
    var rider = RIDERS.get(player.getId());
    var frame = rider.sample(tick + (double) partial);
    var out = Vec3.atLowerCornerOf(rider.state.picks().face().getNormal());
    double recoil = frame.right().subtract(frame.left()).dot(out) * (right ? 1 : -1);
    return (float) Math.clamp(recoil * 135 / player.getBbWidth(), 0, 28);
  }

  public static Float pickFacing(
      Player player, net.minecraft.world.item.ItemStack item, boolean right, float partial) {
    var rider = RIDERS.get(player.getId());
    if (rider == null || rider.state.picks() == null || !RopeItems.pick(item)) return null;
    float facing = rider.state.picks().facing();
    float look =
        player.isLocalPlayer()
            ? player.getViewYRot(partial)
            : net.minecraft.util.Mth.rotLerp(partial, player.yHeadRotO, player.yHeadRot);
    float angle = rider.turn.sample(look - facing, tick + (double) partial);
    if (!RopeItems.pick(player.getMainHandItem()) || right != (angle > 0)) return facing;
    return facing + angle * RopeAnimation.opening(angle);
  }

  public static boolean occupied(Player player, InteractionHand hand) {
    var rider = RIDERS.get(player.getId());
    if (rider == null || rider.state.carry() != null || !holdsRope(player)) return false;
    return switch (rider.state.mode()) {
      case WRENCH ->
          hand == InteractionHand.MAIN_HAND || ClimbingGear.wrench(player.getItemInHand(hand));
      case HAND, TROLLEY -> !player.isUsingItem() || player.getUsedItemHand() != hand;
      default -> false;
    };
  }

  public static boolean attachedTrolley(Player player, net.minecraft.world.item.ItemStack item) {
    var rider = RIDERS.get(player.getId());
    return rider != null
        && rider.state.mode() == RiderState.Mode.TROLLEY
        && item.is(
            (rider.state.reinforcedTrolley() ? RopeItems.REINFORCED_TROLLEY : RopeItems.TROLLEY)
                .get());
  }

  public static boolean usesHand(Player player, InteractionHand hand) {
    if (player == null || player != held || !player.isAlive() || player.isSpectator()) return false;
    var rider = RIDERS.get(player.getId());
    if (rider == null) return false;
    if (rider.state.mode() == RiderState.Mode.PICKS)
      return RopeItems.pick(player.getItemInHand(hand));
    if (attachedTrolley(player, player.getItemInHand(hand))) return true;
    return occupied(player, hand)
        || rider.state.carry() != null && hand == InteractionHand.OFF_HAND && holdsRope(player);
  }

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void hand(RenderHandEvent event) {
    var p = Minecraft.getInstance().player;
    if (!usesHand(p, event.getHand())) return;
    var rider = RIDERS.get(p.getId());
    if (rider.state.mode() == RiderState.Mode.PICKS) {
      int side =
          (event.getHand() == InteractionHand.MAIN_HAND) == (p.getMainArm() == HumanoidArm.RIGHT)
              ? -1
              : 1;
      float partial = event.getPartialTick();
      var pose = animation(p, partial);
      float look = p.getViewYRot(partial);
      float pitch = p.getViewXRot(partial);
      float cameraTurn = net.minecraft.util.Mth.wrapDegrees(look - rider.state.picks().facing());
      float angle = rider.turn.sample(cameraTurn, tick + (double) partial);
      boolean loose = RopeItems.pick(p.getMainHandItem()) && (side < 0) == (angle > 0);
      Vec3 contact = side > 0 ? pose.left() : pose.right();
      Vec3 grip =
          RopeAnimation.pickView(
              contact.subtract(pose.feet()),
              p.getEyeHeight(),
              look,
              pitch,
              angle,
              cameraTurn,
              side,
              loose);
      if (grip != null) {
        boolean away = Math.abs(cameraTurn) >= 65;
        float open = away ? 1 : loose ? RopeAnimation.opening(angle) : 0;
        RopeHand.renderPick(
            event,
            grip,
            side < 0,
            away
                ? 0
                : net.minecraft.util.Mth.wrapDegrees(
                    look - pickFacing(p, p.getItemInHand(event.getHand()), side < 0, partial)),
            pitch * (1 - open),
            pickSwing(p, side < 0, partial) * (1 - open));
      }
    } else if (occupied(p, event.getHand())) RopeHand.renderGrip(event);
    else if (rider.state.carry() != null && event.getHand() == InteractionHand.OFF_HAND)
      RopeHand.render(event);
    event.setCanceled(true);
  }

  public static void afterTravel(Player player) {
    if (player != held || carry == null) return;
    Vec3 correction = carry.correction(player, new Vec3(player.xo, player.yo, player.zo));
    if (correction == Vec3.ZERO) return;
    var game = Minecraft.getInstance();
    // Use the attempted step before the carry limit removes it. Turning in place
    // or walking parallel to a taut line must not spend another unit.
    if (feeding(game)
        && feed.paying(tick)
        && game.options.keyUse.isDown()
        && (game.options.keyUp.isDown() != game.options.keyDown.isDown()
            || game.options.keyLeft.isDown() != game.options.keyRight.isDown())
        && carry.outward(
            player.position().add(Ropes.reach(player)),
            new Vec3(player.getX() - player.xo, 0, player.getZ() - player.zo))) {
      carryInput(player, Action.PAY_OUT);
    }
    player.setPos(player.position().add(Ropes.collide(player, correction)));
    player.setDeltaMovement(carry.tangent(player.getDeltaMovement(), correction));
  }

  public static boolean capturedAttack() {
    return attack;
  }

  /** A world-space rope can be under the crosshair even when vanilla reports a miss. */
  public static boolean hasPickTarget() {
    var game = Minecraft.getInstance();
    if (selected == null
        || game.level != level
        || game.player == null
        || game.gameMode == null
        || game.screen != null
        || game.player.isSpectator()
        || !game.player.isAlive()) return false;
    var current = LINES.get(selected.line().id());
    return current != null && current.view.revision() == selected.line().revision();
  }

  public static boolean pickItem() {
    if (!hasPickTarget()) return false;
    var game = Minecraft.getInstance();
    var stack = selected.item().getDefaultInstance();
    if (ClientHooks.onClickInput(2, game.options.keyPickItem, InteractionHand.MAIN_HAND)
        .isCanceled()) return true;
    var inventory = game.player.getInventory();
    if (game.player.getAbilities().instabuild) {
      inventory.setPickedItem(stack);
      game.gameMode.handleCreativeModeItemAdd(
          game.player.getMainHandItem(), 36 + inventory.selected);
    } else {
      int match = inventory.findSlotMatchingItem(stack);
      if (Inventory.isHotbarSlot(match)) inventory.selected = match;
      else if (match >= 0) game.gameMode.handlePickItem(match);
    }
    return true;
  }

  // The shoulder picker aims at the background because a rope has no block hitbox.
  public static Vec3 shoulderTarget(Vec3 background) {
    var game = Minecraft.getInstance();
    var player = game.player;
    if (player == null
        || player.level() != level
        || LINES.isEmpty()
        || !game.options.keyUse.isDown()
        || game.screen != null
        || player.isSpectator()
        || player.isUsingItem()
        || Ledges.hanging(player)
        || HookClient.deployed(player)) return background;
    var camera = game.gameRenderer.getMainCamera();
    if (!camera.isDetached() || camera.getEntity() != player) return background;
    var origin = camera.getPosition();
    var look = new Vec3(camera.getLookVector()).normalize();
    var eye = player.getEyePosition();
    double start = eye.subtract(origin).dot(look);
    double limit =
        Math.min(background.subtract(origin).dot(look), start + player.blockInteractionRange());
    Vec3 result = background;
    for (var frame : LINES.values()) {
      if (frame.view.points().size() < 2) continue;
      var points = frame.positions(game.getTimer().getGameTimeDeltaPartialTick(false));
      var hit = RopeTarget.aim(origin, look, limit, points);
      if (hit == null || hit.distance() <= start || hit.distance() >= limit) continue;
      int i = (int) hit.index();
      var point =
          points.get(i).lerp(points.get(Math.min(i + 1, points.size() - 1)), hit.index() - i);
      if (!RopeTarget.reachable(player, point)) continue;
      var obstacle =
          level.clip(
              new ClipContext(
                  eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
      if (obstacle.getType() != HitResult.Type.MISS
          && obstacle.getLocation().distanceToSqr(point) >= .0001) continue;
      limit = hit.distance();
      result = point;
    }
    return result;
  }

  public static boolean press(boolean using) {
    var mc = Minecraft.getInstance();
    world(mc);
    Player p = mc.player;
    if (p == null || level == null || mc.screen != null || p.isSpectator() || p.isUsingItem())
      return false;
    if (using ? use : attack) return true;
    if (using && waitForUseRelease) return true;
    if (using && attack && windup >= 0) {
      windup = -1;
      send(Action.STOP, 0);
      return true;
    }
    if (using && attack || !using && use) return true;
    if (Ledges.hanging(p) || HookClient.deployed(p)) return false;
    syncSlot(mc);
    if (!using && !gripping(p) && hasPickTarget() && selected.ring()) {
      attack = true;
      var line = selected.line();
      PacketDistributor.sendToServer(
          new Input(
              Action.ATTACK,
              InteractionHand.MAIN_HAND,
              line.id(),
              line.revision(),
              selected.fitting().index(),
              0));
      return true;
    }
    if (gear(mc, p, using)) return true;
    var hand = InteractionHand.MAIN_HAND;
    View line = null;
    double index = 0;
    boolean hanging = suspended(p);
    boolean extend = !using && hanging && p.getMainHandItem().is(RopeItems.ROPE.get());
    boolean air = Ropes.flying(p) || !p.onGround() || p.getDeltaMovement().y > .01;
    if (using && hanging) return transfer(mc, p);
    if (using && held == p && carry != null && looseEnd(p)) {
      use = true;
      Action tap = carryTap(p);
      if (p.onGround() && !Ropes.flying(p) && p.getMainHandItem().is(RopeItems.ROPE.get()))
        feed = new Feed(RIDERS.get(p.getId()).state.line(), p.getInventory().selected, tick, tap);
      else carryInput(p, tap);
      return true;
    }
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
      boolean adjusting = !extend && !hanging && p.getMainHandItem().is(RopeItems.ROPE.get());
      if (piton && !using && !adjusting && !extend) return false;
      if (hit.getType() != HitResult.Type.MISS)
        range = p.getEyePosition().distanceTo(hit.getLocation()) + (piton ? .24 : 0);
      double distance = Double.POSITIVE_INFINITY;
      for (var frame : LINES.values()) {
        if (piton && adjusting && hit instanceof BlockHitResult block) {
          for (var fitting : frame.view.fittings()) {
            if (fitting.kind() != RopeLine.Kind.ANCHOR
                || !fitting.block().relative(fitting.face()).equals(block.getBlockPos())
                || fitting.index() != 0 && fitting.index() != frame.view.points().size() - 1
                || frame.view.fittings().size() < 2) continue;
            line = frame.view;
            index = fitting.index();
            distance = 0;
          }
          if (distance == 0) break;
        }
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
      if (piton && adjusting && !using && distance != 0) return false;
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
                    f.index() == i && f.kind() != RopeLine.Kind.RING
                        || i == 1 && f.index() == 0 && f.kind() == RopeLine.Kind.ANCHOR))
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
                  index - (int) index),
          RopeTarget.catchRange(p))) {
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

  private static boolean looseEnd(Player player) {
    var rider = RIDERS.get(player.getId());
    if (rider == null || rider.state.mode() != RiderState.Mode.HAND) return false;
    var line = LINES.get(rider.state.line());
    if (line == null) return false;
    double at = rider.state.index();
    return (at == 0 || at == line.view.points().size() - 1)
        && line.view.fittings().stream().noneMatch(f -> f.index() == at);
  }

  private static Action carryTap(Player player) {
    var hit = player.pick(player.blockInteractionRange(), 1, false);
    if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK) {
      var state = level.getBlockState(block.getBlockPos());
      if (state.is(RopeItems.PITON.get()) || Ropes.wrap(state)) return Action.TIE;
    }
    return Action.DROP;
  }

  private static boolean feeding(Minecraft game) {
    if (feed == null || !use || held == null || game.player != held || !looseEnd(held))
      return false;
    return feed.valid(
        RIDERS.get(held.getId()).state.line(),
        held.getInventory().selected,
        carry != null && held.onGround() && !Ropes.flying(held),
        held.getMainHandItem().is(RopeItems.ROPE.get()),
        game.screen == null && game.isWindowActive() && !game.isPaused());
  }

  private static void carryInput(Player player, Action action) {
    var rider = RIDERS.get(player.getId()).state;
    var line = LINES.get(rider.line()).view;
    PacketDistributor.sendToServer(
        new Input(
            action,
            InteractionHand.MAIN_HAND,
            line.id(),
            line.revision(),
            rider.index(),
            player.getInventory().selected));
  }

  private static void syncSlot(Minecraft game) {
    if (game.gameMode != null) ((RopeSlotSync) game.gameMode).endurance$syncSlot();
  }

  private static boolean gear(Minecraft game, Player player, boolean using) {
    var rider = RIDERS.get(player.getId());
    var heldState = rider == null ? null : rider.state;
    boolean clipped =
        heldState != null
            && (heldState.mode() == RiderState.Mode.TETHER
                || heldState.mode() == RiderState.Mode.TROLLEY
                || heldState.mode() == RiderState.Mode.WRENCH);
    boolean picks = heldState != null && heldState.mode() == RiderState.Mode.PICKS;
    var main = player.getMainHandItem();
    boolean mount = !clipped && ClimbingGear.ridingTool(main);
    double range = player.blockInteractionRange();
    var hit = player.pick(range, 1, false);
    boolean piton =
        hit.getType() == HitResult.Type.BLOCK
            && hit instanceof BlockHitResult block
            && level.getBlockState(block.getBlockPos()).is(RopeItems.PITON.get());
    if (hit.getType() != HitResult.Type.MISS)
      range = player.getEyePosition().distanceTo(hit.getLocation()) + (piton ? .24 : 0);
    Action action = null;
    if (using) {
      if (main.is(Items.SHEARS)) action = Action.CUT;
      else if (RopeItems.stopper(main)) action = Action.PLACE_STOPPER;
      else if (mount) action = Action.MOUNT;
      else if (piton
          && !ClimbingGear.worn(player).isEmpty()
          && !main.is(RopeItems.ROPE.get())
          && (picks || heldState == null)) action = Action.CLIP;
      else if (picks && main.is(RopeItems.ANCHOR.get())) action = Action.USE;
      else if (!picks
          && PickClimb.eligible(player, hit)
          && (heldState == null || heldState.anchor() != null)) action = Action.PICKS;
      else if (clipped) action = Action.TAP;
      else return false;
    } else action = Action.REMOVE_STOPPER;
    if (action == Action.USE || action == Action.PICKS) {
      use = true;
      send(action, 0);
      return true;
    }
    RopeTarget best = null;
    View target = null;
    boolean ambiguous = false;
    for (var frame : LINES.values()) {
      if (action != Action.CLIP && frame.view.points().size() < 2) continue;
      var positions = frame.positions(game.getTimer().getGameTimeDeltaPartialTick(false));
      var aimed = RopeTarget.aim(player.getEyePosition(), player.getLookAngle(), range, positions);
      if (aimed == null) continue;
      if (action == Action.REMOVE_STOPPER
          && !frame.view.stoppers().containsKey((int) Math.round(aimed.index()))) continue;
      if (action == Action.TAP && frame.view.id().equals(heldState.line())) {
        best = aimed;
        target = frame.view;
        ambiguous = false;
        break;
      }
      if (best != null
          && Math.abs(best.distance() - aimed.distance()) < .05
          && Math.abs(best.miss() - aimed.miss()) < .0025) {
        ambiguous = true;
        continue;
      }
      if (best == null || aimed.distance() < best.distance()) {
        target = frame.view;
        best = aimed;
        ambiguous = false;
      }
    }
    if (action == Action.TAP) {
      use = true;
      useStarted = tick;
      slot = player.getInventory().selected;
      if (!ambiguous && target != null) {
        var kind = target.id().equals(heldState.line()) ? Action.TAP : Action.TRANSFER;
        pending =
            new Input(
                kind, InteractionHand.MAIN_HAND, target.id(), target.revision(), best.index(), 0);
      }
      return true;
    }
    if (target == null
        && !(clipped && using)
        && !(using && heldState != null && action == Action.CUT)) return false;
    if (using) use = true;
    else attack = true;
    if (!ambiguous && target != null)
      PacketDistributor.sendToServer(
          new Input(
              action, InteractionHand.MAIN_HAND, target.id(), target.revision(), best.index(), 0));
    return true;
  }

  public record Indicator(boolean release, boolean up, double fill) {}

  public static Indicator indicator(Player player) {
    var rider = RIDERS.get(player.getId());
    if (held != player || rider == null) return null;
    var current = rider.state;
    if (current.release() > 0)
      return new Indicator(true, false, current.release() / (double) RiderState.HOLD);
    if (current.crossing() != 0)
      return new Indicator(
          false, current.crossing() > 0, Math.abs(current.crossing()) / (double) RiderState.CROSS);
    return null;
  }

  public static boolean holdsRope(Player player) {
    var rider = RIDERS.get(player.getId());
    return rider != null
        && rider.state.mode() != RiderState.Mode.TETHER
        && rider.state.mode() != RiderState.Mode.PICKS
        && !rider.state.resting();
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
    if (!game.options.keyUse.isDown() && game.screen == null && game.isWindowActive())
      waitForUseRelease = false;
    if (feed != null && !feeding(game)) {
      feed = null;
      waitForUseRelease = true;
    }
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
    if (game.screen != null || !game.isWindowActive()) {
      pending = null;
      useStarted = -1;
      jumpHeld = false;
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
          || !game.isWindowActive()
          || use && !game.options.keyUse.isDown()
          || attack && !game.options.keyAttack.isDown()) {
        if (feeding(game)) {
          var action = feed.release(tick, carryTap(held));
          if (action != null) {
            syncSlot(game);
            carryInput(held, action);
          }
        }
        feed = null;
        if (pending != null
            && useStarted >= 0
            && tick - useStarted <= TAP_TICKS
            && game.screen == null
            && game.isWindowActive()
            && held == game.player
            && held.getInventory().selected == slot
            && !game.options.keyJump.isDown()) {
          syncSlot(game);
          PacketDistributor.sendToServer(pending);
        }
        pending = null;
        useStarted = -1;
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
    if (!jump || game.screen != null || !game.isWindowActive()) jumpHeld = false;
    else if (push) jumpHeld = true;
    int keys =
        (HookClient.reelIn() ? RopeNetwork.IN : 0)
            | (HookClient.reelOut() ? RopeNetwork.OUT : 0)
            | (options.keyLeft.isDown() ? RopeNetwork.LEFT : 0)
            | (options.keyRight.isDown() ? RopeNetwork.RIGHT : 0)
            | (options.keyUp.isDown() ? RopeNetwork.FORWARD : 0)
            | (options.keyDown.isDown() ? RopeNetwork.BACK : 0)
            | (push ? RopeNetwork.JUMP : 0)
            | (jumpHeld ? RopeNetwork.HOLD_JUMP : 0)
            | (useStarted >= 0 && tick - useStarted >= TAP_TICKS && options.keyUse.isDown()
                ? RopeNetwork.HOLD_USE
                : 0);
    send(Action.MOVE, game.screen == null && game.isWindowActive() ? keys : 0);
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
  public static void highlight(RenderHighlightEvent.Block event) {
    if (hasPickTarget() && selected.ring()) event.setCanceled(true);
  }

  private static RopeSelection aim(Minecraft game, RenderLevelStageEvent event, float partial) {
    var player = game.player;
    if (LINES.isEmpty()
        || player == null
        || player.isSpectator()
        || game.hitResult == null
        || event.getCamera().getEntity() != player) return null;
    var eye = player.getEyePosition(partial);
    var start = eye;
    var forward = player.getViewVector(partial);
    var camera = event.getCamera();
    if (camera.isDetached() && !game.options.getCameraType().isMirrored()) {
      forward = new Vec3(camera.getLookVector()).normalize();
      var origin = camera.getPosition();
      start = origin.add(forward.scale(eye.subtract(origin).dot(forward)));
    }
    double limit = player.blockInteractionRange();
    if (game.hitResult.getType() != HitResult.Type.MISS)
      limit = Math.min(limit, game.hitResult.getLocation().subtract(start).dot(forward));
    return limit <= 0 ? null : new RopeSelection(start, start.add(forward.scale(limit)));
  }

  private static void select(RopeSelection selection, RenderLevelStageEvent event, float partial) {
    selected = null;
    if (selection == null || selection.hit() == null) return;
    var game = Minecraft.getInstance();
    var player = game.player;
    Vec3 eye = player.getEyePosition(partial);
    Vec3 point = selection.point();
    if (!point.closerThan(eye, player.blockInteractionRange())) return;
    var obstacle =
        level.clip(
            new ClipContext(eye, point, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    if (obstacle.getType() != HitResult.Type.MISS) return;
    selected = selection.hit();
    if (!selected.ring() || game.options.hideGui || game.screen != null) return;
    var outline = selected.outline().move(event.getCamera().getPosition().reverse());
    LevelRenderer.renderLineBox(
        event.getPoseStack(),
        game.renderBuffers().bufferSource().getBuffer(RenderType.lines()),
        outline,
        0,
        0,
        0,
        .4f);
  }

  @SubscribeEvent
  public static void render(RenderLevelStageEvent event) {
    if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) firstPersonBody = null;
    if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES
        || level == null
        || level != Minecraft.getInstance().level) return;
    var game = Minecraft.getInstance();
    var renderer = RopeRenderer.world(event, level);
    var gear = new RopeGearRenderer(renderer.mesh(), event);
    var terrain = new RopeTerrain(level);
    RopeHand.clearTarget();
    var partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
    var selection = aim(game, event, partial);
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
        if (state.mode() == RiderState.Mode.TETHER && state.anchor() == null) {
          // Pass the loose strand on the opposite side from the safety strap.
          int side = player.getMainArm() == HumanoidArm.RIGHT ? -1 : 1;
          Vec3 outward =
              new Vec3(side * .6, 0, .8).yRot((float) -Math.toRadians(player.getViewYRot(partial)));
          RopeMesh.clearRider(
              points,
              fixed,
              state.index(),
              player.getPosition(partial),
              outward,
              player.getBbWidth(),
              player.getBbHeight());
        }
        if (!holdsRope(player)
            || state.mode() == RiderState.Mode.TROLLEY
            || state.mode() == RiderState.Mode.WRENCH) continue;
        int index = (int) Math.round(state.index());
        if (state.index() < 0 || state.index() > points.size() - 1) continue;
        boolean local = player == game.player && game.options.getCameraType().isFirstPerson();
        if (state.mode() == RiderState.Mode.HAND && state.carry() == null) {
          if (!local) continue;
          double at = rider.sample(renderedAt).index();
          if (at < 0 || at > points.size() - 1) continue;
          int a = (int) at, b = (int) Math.ceil(at);
          if (!fixed.get(a) && !fixed.get(b)) {
            var contact = points.get(a).lerp(points.get(b), at - a);
            RopeMesh.grip(points, fixed, at, RopeHand.climbingGrip(event, contact));
          }
          localGrip = at;
          continue;
        }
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
      frame.view.stoppers().forEach((index, kind) -> gear.stopper(points, index, kind));
      for (var rider : RIDERS.values()) {
        var state = rider.state;
        if (state.line().equals(frame.view.id())
            && level.getEntity(state.player()) instanceof Player player)
          gear.rider(
              player,
              partial,
              state,
              points,
              rider.load(renderedAt),
              rider.tracksFeet() ? rider.sample(renderedAt).index() : state.index());
      }
      var strand = renderer.line(points, frame.view, terrain, localGrip, selection);
      if (strand != null) {
        var local = RIDERS.get(game.player.getId());
        if (local != null && local.state.carry() == null) {
          var grips =
              RopeGrips.traverse(
                  strand::point,
                  localGrip,
                  points.size() - 1,
                  game.player.getViewYRot(partial),
                  game.player.getBbWidth(),
                  local.motion.exertion(renderedAt - local.received),
                  local.upright);
          RopeHand.followGrips(event, grips.left(), grips.right(), local.upright);
        } else RopeHand.follow(event, strand.path(), strand.grip());
      }
    }
    for (var player : level.players()) {
      if (player.distanceToSqr(game.player) > 96 * 96) continue;
      var rider = RIDERS.get(player.getId());
      if (rider == null || !rider.state.tether()) gear.equipped(player, partial);
    }
    renderer.finish();
    gear.finish(event);
    select(selection, event, partial);
  }
}
