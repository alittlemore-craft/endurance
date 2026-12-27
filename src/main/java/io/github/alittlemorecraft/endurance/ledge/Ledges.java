package io.github.alittlemorecraft.endurance.ledge;

import io.github.alittlemorecraft.endurance.compat.CarryHands;
import io.github.alittlemorecraft.endurance.compat.ShipTravel;
import io.github.alittlemorecraft.endurance.hook.HookGeometry;
import io.github.alittlemorecraft.endurance.hook.Hooks;
import io.github.alittlemorecraft.endurance.movement.StaminaReserve;
import io.github.alittlemorecraft.endurance.movement.glider.GliderFlight;
import io.github.alittlemorecraft.endurance.rope.Ropes;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = "endurance")
public final class Ledges {
  private static final Map<ServerPlayer, Control> CONTROLS = new WeakHashMap<>();
  private static int offerSequence;

  private Ledges() {}

  private static final class Control {
    private LedgeNetwork.Input keys = LedgeNetwork.Input.IDLE;
    private int received;
    private int sequence;
    private int accepted;
    private int cooldown;
    private boolean waitForRelease;
    private boolean reaching;
    private @Nullable Grip grip;
    private double cost;
  }

  private static final class Grip {
    private final LedgeFrame frame;
    private final GripControls buttons;
    private final boolean vault;
    private boolean fromHook;
    private boolean contacted;
    private double travel;
    private LedgePath edge;
    private Vec3 feet;
    private Vec3 motion;
    private int helper, offer;
    private boolean assisted;
    private boolean withdrawn;
    private float readiness;
    private boolean blocked;
    private int assistedTicks;
    private int progress;
    private @Nullable LedgeSpace.Route route;

    private Grip(LedgeSpace.Catch caught, LedgeNetwork.Input keys, boolean hook) {
      frame = caught.space().frame();
      edge = caught.edge();
      feet = edge.feet();
      motion = frame.motion(edge.hand());
      buttons = new GripControls(keys.jump(), keys.sneak());
      vault = caught.vault();
      fromHook = hook;
      if (hook || vault) route = caught.space().route(edge, vault);
    }

    private LedgeNetwork.Motion motionType() {
      if (route == null) return LedgeNetwork.Motion.HANG;
      if (assisted) return LedgeNetwork.Motion.ASSIST;
      if (fromHook) return LedgeNetwork.Motion.HOOK;
      if (vault) return LedgeNetwork.Motion.VAULT;
      return edge.narrow() || route.railHand() != null
          ? LedgeNetwork.Motion.BARRIER
          : LedgeNetwork.Motion.PULL;
    }

    private void cancel() {
      helper = offer = progress = assistedTicks = 0;
      readiness = 0;
      blocked = false;
      assisted = false;
      fromHook = false;
      withdrawn = false;
      route = null;
      feet = edge.feet();
    }
  }

  public static boolean hanging(Player player) {
    if (player.level().isClientSide()) return LedgeClient.reach(player) != null;
    if (player instanceof ServerPlayer server && Hooks.boarding(server)) return true;
    var control = CONTROLS.get(player);
    return control != null && control.grip != null;
  }

  static boolean freeHands(Player player) {
    return player.getMainHandItem().isEmpty()
        && player.getOffhandItem().isEmpty()
        && !player.isUsingItem()
        && !CarryHands.occupied(player);
  }

  public static double cost(ServerPlayer player) {
    if (Hooks.boarding(player)) return 7;
    var control = CONTROLS.get(player);
    return control == null ? 0 : control.cost;
  }

  static void input(ServerPlayer player, LedgeNetwork.Input keys) {
    var control = CONTROLS.computeIfAbsent(player, p -> new Control());
    if (keys.sequence() - control.sequence <= 0) return;
    control.sequence = keys.sequence();
    if (!keys.use()) {
      // A release and another press can both arrive before the next server tick.
      if (control.grip != null && control.accepted != 0 && control.accepted == control.grip.offer)
        control.grip.withdrawn = true;
      control.accepted = 0;
      int target = control.keys.target();
      if (target != 0 && player.serverLevel().getEntity(target) instanceof ServerPlayer climber) {
        var owner = CONTROLS.get(climber);
        if (owner != null && owner.grip != null && owner.grip.helper == player.getId())
          owner.grip.withdrawn = true;
      }
    } else if (!control.keys.use()
        && control.grip != null
        && !control.grip.withdrawn
        && control.grip.offer == keys.accepted()) {
      control.accepted = keys.accepted();
    }
    if (control.grip != null)
      control.grip.buttons.recordInput(keys.jump(), keys.sneak(), keys.separate(), keys.leap());
    // A ground press needs an airborne input, not just a burst of movement packets.
    // Once confirmed, keep the same hold armed across successful landings.
    boolean fresh = !control.reaching && keys.jump() && !player.onGround();
    control.reaching = keys.jump() && (control.reaching || fresh);
    control.keys = keys;
    control.received = player.tickCount;
    if (!keys.jump()) control.waitForRelease = false;
    // A fresh airborne tap may end before the next movement packet or server tick.
    if (fresh) tryCatch(player);
  }

  public static void hookJump(ServerPlayer player) {
    var control = CONTROLS.computeIfAbsent(player, p -> new Control());
    control.waitForRelease = control.keys.jump();
  }

  public static boolean fromHook(ServerPlayer player, Vec3 pivot) {
    var control = CONTROLS.computeIfAbsent(player, p -> new Control());
    if (control.grip != null || control.cooldown > 0) return false;
    return catchEdge(player, control, pivot);
  }

  public static boolean available(ServerPlayer player) {
    return !player.getAbilities().flying && availableForRope(player);
  }

  public static boolean availableForRope(ServerPlayer player) {
    return player.isAlive()
        && !Ropes.gripping(player)
        && !player.isSpectator()
        && (!player.getAbilities().flying || player.isCreative())
        && !player.isFallFlying()
        && !player.isPassenger()
        && !player.isInWaterOrBubble()
        && !GliderFlight.isOpen(player)
        && !ShipTravel.onZipline(player)
        && !ShipTravel.onHandle(player)
        && !ShipTravel.onConveyor(player);
  }

  private static boolean catchEdge(ServerPlayer player, Control control, @Nullable Vec3 hook) {
    if (player.onGround()
        || !available(player)
        || !StaminaReserve.get(player).hasAvailableStamina()
        || CarryHands.occupied(player)) return false;
    Vec3 velocity = player.getKnownMovement();
    if (velocity.lengthSqr() < 1.e-8) velocity = player.getDeltaMovement();
    var caught = LedgeSpace.find(player, Hooks.geometry().toWorldMotion(player, velocity), hook);
    if (caught == null) return false;
    if (hook == null) Hooks.recallFree(player);
    player.stopUsingItem();
    player.setSprinting(false);
    control.grip = new Grip(caught, control.keys, hook != null);
    control.cost = control.grip.route == null ? 3 : 7;
    return true;
  }

  // Choose a single payer before either player's stamina tick, independent of login order.
  @SubscribeEvent
  public static void prepare(ServerTickEvent.Pre event) {
    for (var level : event.getServer().getAllLevels()) prepare(level.players());
  }

  private static void prepare(java.util.List<ServerPlayer> players) {
    for (var player : players) {
      var control = CONTROLS.get(player);
      if (control == null) continue;
      control.cost = 0;
      if (control.cooldown > 0) control.cooldown--;
      if (player.tickCount - control.received > 10) {
        control.keys = LedgeNetwork.Input.IDLE;
        control.reaching = false;
      }
    }
    for (var player : players) {
      var control = CONTROLS.get(player);
      if (control == null) continue;
      if (control.grip != null) update(player, control, control.grip);
      else tryCatch(player);
    }
  }

  public static void tryCatch(ServerPlayer player) {
    var control = CONTROLS.get(player);
    if (control != null
        && control.grip == null
        && control.reaching
        && control.cooldown == 0
        && !control.waitForRelease
        && !Hooks.anchored(player)) catchEdge(player, control, null);
  }

  private static void update(ServerPlayer player, Control control, Grip grip) {
    var keys = control.keys;
    if (!available(player) || !grip.frame.valid(player.level())) {
      release(player, control, grip.motion);
      return;
    }
    grip.motion = grip.frame.motion(grip.edge.hand());
    var space = LedgeSpace.scan(player, grip.frame, grip.edge.hand());
    grip.edge = grip.edge.fit(space.shapes(), space.radius(), space.height(), grip.vault);
    if (grip.route == null) grip.feet = grip.edge.feet();
    if (!space.exposed(grip.edge) || !space.clear(grip.edge.feet(), grip.edge.feet())) {
      release(player, control, grip.motion);
      return;
    }
    // A catch between ticks has not yet placed the climber at the edge.
    if (!grip.contacted && !grip.fromHook && !grip.vault) {
      control.cost = 3;
      return;
    }

    boolean rested = StaminaReserve.get(player).hasAvailableStamina();
    var route = space.route(grip.edge, grip.vault);
    if (grip.route != null
        && (route == null
            || Math.abs(route.high().y - grip.route.high().y) > .01
            || Math.abs(route.landing().y - grip.route.landing().y) > .01
            || !rested && !grip.assisted)) {
      if (grip.vault) {
        release(player, control, grip.motion);
        return;
      }
      grip.cancel();
    }
    var helper = helper(player, grip, route);
    if (helper != null && !grip.assisted && keys.use() && control.accepted == grip.offer) {
      grip.assisted = true;
      grip.route = space.besideHelper(grip.edge, route, helper);
    }
    if (grip.assisted && (!keys.use() || control.accepted != grip.offer || helper == null))
      grip.cancel();
    boolean barrier = grip.edge.narrow() || route != null && route.railHand() != null;
    var action =
        grip.buttons.update(keys.jump(), keys.sneak(), rested && grip.route == null, barrier);
    grip.readiness = grip.buttons.readiness(barrier);
    grip.blocked = action == GripControls.Action.PULL && route == null;
    if (action == GripControls.Action.DROP || grip.buttons.losesGrip(rested, grip.assisted)) {
      release(player, control, grip.motion);
      return;
    }
    if (action == GripControls.Action.LEAP) {
      Vec3 look = Hooks.geometry().toWorldMotion(player, player.getLookAngle()).normalize();
      release(player, control, grip.motion.add(look.scale(.32)).add(0, .32, 0));
      return;
    }
    if (action == GripControls.Action.PULL && route != null) {
      grip.helper = grip.offer = 0;
      grip.route = route;
    }
    if (grip.route != null) {
      grip.readiness = 0;
      if (grip.assisted && helper != null) {
        // Recheck the chosen landing while the projected width changes on a turning ship.
        grip.route = space.toLanding(route, grip.route.landing());
        if (grip.route == null) {
          grip.cancel();
          control.cost = 3;
          return;
        }
        CONTROLS.get(helper).cost = grip.route.timing().cost(GripControls.ASSIST_TICKS);
        if (grip.assistedTicks < GripControls.ASSIST_TICKS) {
          grip.readiness = ++grip.assistedTicks / (float) GripControls.ASSIST_TICKS;
          return;
        }
      } else {
        grip.route =
            grip.fromHook || grip.vault || space.singleRail(grip.edge)
                ? route
                : route.solo(barrier);
        control.cost = grip.route.timing().cost(0);
      }
      grip.feet = grip.route.position(grip.edge.feet(), ++grip.progress);
      return;
    }
    control.cost = 3;
    if (rested && keys.side() != 0) {
      var step = grip.edge.step(space.supports(), keys.side(), space.radius());
      if (step != null && space.exposed(step) && space.clear(grip.feet, step.feet())) {
        grip.travel += keys.side() * grip.feet.distanceTo(step.feet());
        grip.edge = step;
        grip.feet = step.feet();
        control.cost = 5;
      }
    }
  }

  private static @Nullable ServerPlayer helper(
      ServerPlayer climber, Grip grip, @Nullable LedgeSpace.Route route) {
    if (grip.withdrawn) {
      grip.cancel();
      return null;
    }
    if (route != null && (grip.assisted || grip.route == null)) {
      for (var other : climber.serverLevel().players()) {
        var control = CONTROLS.get(other);
        if (other == climber
            || control == null
            || control.grip != null
            || grip.helper != 0 && grip.helper != other.getId()
            || !control.keys.use()
            || control.keys.target() != climber.getId()) continue;
        if (!hasFooting(other)
            || !available(other)
            || !freeHands(other)
            || Hooks.anchored(other)
            || !StaminaReserve.get(other).hasAvailableStamina()
            || !inReach(other, climber, grip.helper == 0)) continue;
        if (grip.helper == 0) {
          grip.helper = other.getId();
          grip.offer = ++offerSequence;
        }
        return other;
      }
    }
    if (grip.assisted) grip.cancel();
    grip.helper = grip.offer = 0;
    return null;
  }

  private static boolean hasFooting(ServerPlayer player) {
    if (!player.onGround()) return false;
    if (!player.level().noCollision(player, player.getBoundingBox().move(0, -.08, 0))) return true;

    // A moving deck lives in a separate plot, outside the terrain collision query.
    var geometry = Hooks.geometry();
    Vec3 feet = geometry.toWorld(player, player.position());
    var context = CollisionContext.of(player);
    double inset = player.getBbWidth() * .4;
    for (int x = -1; x <= 1; x++) {
      for (int z = -1; z <= 1; z++) {
        Vec3 point = feet.add(x * inset, 0, z * inset);
        var hit =
            geometry.trace(player.level(), point.add(0, .06, 0), point.add(0, -.08, 0), context);
        if (hit != null && hit.normal().y > .5 && hit.contact().valid(player.level())) return true;
      }
    }
    return false;
  }

  private static boolean inReach(ServerPlayer helper, ServerPlayer climber, boolean aiming) {
    Vec3 eyes = helper.getEyePosition();
    double reach = Math.min(3, helper.entityInteractionRange());
    Vec3 end =
        aiming
            ? eyes.add(helper.getLookAngle().scale(reach))
            : climber.position().add(0, climber.getBbHeight() - .02, 0);
    var box = climber.getBoundingBox().inflate(.03);
    Vec3 point = box.contains(eyes) ? eyes : box.clip(eyes, end).orElse(null);
    if (point == null || eyes.distanceToSqr(point) > reach * reach) return false;
    var geometry = Hooks.geometry();
    return geometry.trace(
            helper.level(),
            geometry.toWorld(helper, eyes),
            geometry.toWorld(climber, point),
            CollisionContext.of(helper))
        == null;
  }

  public static void tick(ServerPlayer player) {
    var control = CONTROLS.get(player);
    if (control == null || control.grip == null) return;
    var grip = control.grip;
    grip.contacted = true;
    Vec3 position = Hooks.geometry().toPlayerCoordinates(player, grip.frame.world(grip.feet));
    player.setPos(position);
    player.connection.resetPosition();
    player.serverLevel().getChunkSource().move(player);
    player.setDeltaMovement(Vec3.ZERO);
    player.setOnGround(false);
    player.resetFallDistance();
    player.connection.aboveGroundTickCount = 0;
    if (grip.route != null && grip.progress >= grip.route.duration()) {
      release(player, control, Vec3.ZERO);
      player.setOnGround(true);
      return;
    }
    Vec3 reach =
        grip.frame
            .world(grip.edge.hand())
            .subtract(grip.frame.world(grip.edge.feet()))
            .subtract(0, player.getBbHeight() * .78, 0)
            .normalize();
    Vec3 hand = LedgeSpace.visibleHand(player, grip.frame, grip.edge);
    PacketDistributor.sendToPlayersTrackingEntityAndSelf(
        player,
        new LedgeNetwork.State(
            player.getId(),
            player.level().dimension().location(),
            position,
            reach,
            grip.frame.ship() == null
                ? null
                : new HookGeometry.MovingPoint(0, grip.frame.ship(), grip.feet, grip.motion),
            grip.offer,
            grip.helper,
            grip.assisted,
            !grip.assisted && grip.buttons.slipping(),
            grip.route == null ? hand : grip.route.hand(hand, grip.progress),
            LedgePath.vector(grip.edge.out()),
            grip.travel,
            grip.motionType(),
            grip.readiness,
            grip.blocked,
            grip.route == null ? 0 : grip.route.timing().progress(grip.progress),
            grip.route == null ? 0 : grip.route.duration(),
            grip.route == null ? 0 : grip.route.timing().animationTick(grip.progress, grip.vault)));
  }

  private static void release(ServerPlayer player, Control control, Vec3 velocity) {
    var grip = control.grip;
    control.grip = null;
    boolean landed = grip.route != null && grip.progress >= grip.route.duration();
    control.cooldown = landed ? 0 : 6;
    control.waitForRelease = !landed && control.keys.jump();
    if (player.isAlive() && !player.isPassenger()) {
      player.connection.teleport(
          player.getX(),
          player.getY(),
          player.getZ(),
          player.getYRot(),
          player.getXRot(),
          Set.of(RelativeMovement.Y_ROT, RelativeMovement.X_ROT));
    }
    player.setDeltaMovement(Hooks.geometry().toPlayerMotion(player, velocity));
    player.hurtMarked = true;
    PacketDistributor.sendToPlayersTrackingEntityAndSelf(
        player,
        new LedgeNetwork.State(
            player.getId(),
            player.level().dimension().location(),
            player.position(),
            Vec3.ZERO,
            grip.frame.ship() == null || !grip.frame.valid(player.level())
                ? null
                : new HookGeometry.MovingPoint(0, grip.frame.ship(), grip.feet, grip.motion),
            0,
            0,
            false,
            false,
            Vec3.ZERO,
            Vec3.ZERO,
            0,
            LedgeNetwork.Motion.HANG,
            0,
            false,
            0,
            0,
            0));
  }

  @SubscribeEvent
  public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
    CONTROLS.remove(event.getEntity());
  }

  @SubscribeEvent
  public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
    CONTROLS.remove(event.getEntity());
  }

  @SubscribeEvent
  public static void death(LivingDeathEvent event) {
    if (event.getEntity() instanceof ServerPlayer player) {
      var control = CONTROLS.remove(player);
      if (control != null && control.grip != null) release(player, control, Vec3.ZERO);
    }
  }
}
