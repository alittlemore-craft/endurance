package io.github.alittlemorecraft.endurance.movement;

import io.github.alittlemorecraft.endurance.EnduranceMod;
import io.github.alittlemorecraft.endurance.compat.ShipTravel;
import io.github.alittlemorecraft.endurance.hook.Hooks;
import io.github.alittlemorecraft.endurance.ledge.Ledges;
import io.github.alittlemorecraft.endurance.movement.glider.GliderFlight;
import io.github.alittlemorecraft.endurance.rope.Ropes;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = EnduranceMod.MOD_ID)
public final class SharedStamina {
  private static final int GRACE_TICKS = 18;
  private static final AttributeModifier EXHAUSTION =
      new AttributeModifier(
          StaminaReserve.id("stamina_exhaustion"),
          -0.3,
          AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

  private static final Map<ServerPlayer, Sample> SAMPLES = new WeakHashMap<>();

  private SharedStamina() {}

  @SubscribeEvent
  public static void groundJump(LivingEvent.LivingJumpEvent event) {
    if (!(event.getEntity() instanceof ServerPlayer player)
        || !player.onGround()
        || !player.isAlive()
        || player.isCreative()
        || !StaminaConfig.isEnabled()
        || (!Ledges.available(player) && !Ropes.gripping(player))
        || Ledges.hanging(player)
        || player.onClimbable()
        || player.isInLava()) return;
    // A ground takeoff replaces that tick's sprint charge, including batched movement packets.
    sample(player).jumped = true;
  }

  @SubscribeEvent
  public static void playerTick(PlayerTickEvent.Post event) {
    Player player = event.getEntity();
    if (player instanceof ServerPlayer server) {
      tick(server);
    } else if (player.isLocalPlayer() && blocksFastMovement(player)) {
      stopFastMovement(player);
    }
  }

  private static void tick(ServerPlayer player) {
    if (!player.isAlive()) return;
    var reserve = StaminaReserve.get(player);
    Sample sample = beforeUpdate(player, reserve);
    boolean gliding = GliderFlight.update(player, reserve.hasAvailableStamina());
    if (!reserve.isEnabled()) {
      sample.jumped = false;
      reserve.observeChanges();
      sample.warning.reset();
      applyExhaustionSpeed(player, false);
      StaminaNetwork.sync(player, reserve);
      return;
    }
    var activity = activity(player, sample, gliding);
    sample.jumped = false;
    var custom =
        activity == Activity.RUNNING
                || activity == Activity.SUPPORTED
                || activity == Activity.UNSUPPORTED && !sample.holding
            ? sustainedActivity(player, sample.conveyor)
            : null;
    if (custom != null) {
      sample.warning.pause();
      double cost = player.isCreative() ? 0 : exertionCost(player, custom.cost(), null);
      reserve.tick(-cost, custom.recoveryDelay());
    } else {
      double change = delta(player, activity);
      double before = reserve.stamina();
      reserve.tick(change, activity == Activity.ROPE && change > 0 ? 0 : activity.recoveryDelay);
      if (activity == Activity.SUPPORTED
          && (reserve.stamina() > before || reserve.stamina() >= reserve.maxStamina())) {
        sample.warning.reset();
      } else if (!reserve.isDepleted()
          && (activity == Activity.LEDGE
              || activity == Activity.ROPE
              || activity == Activity.HOOK
              || activity == Activity.HANDLE
              || activity == Activity.GLIDING)) {
        if (sample.warning.due(reserve.stamina() + reserve.extraStamina(), -change)) {
          player.playNotifySound(
              SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.8F, 0.65F);
        }
      } else {
        sample.warning.pause();
      }
    }
    afterUpdate(player, reserve, activity);
    StaminaNetwork.sync(player, reserve);
  }

  private static Activity activity(ServerPlayer player, Sample sample, boolean gliding) {
    if (player.isSpectator()) return Activity.UNSUPPORTED;
    if (player.getAbilities().flying)
      return player.isCreative() ? Activity.SUPPORTED : Activity.UNSUPPORTED;
    if (player.isFallFlying()) return Activity.UNSUPPORTED;
    if (sample.jumped && !player.onGround()) return Activity.JUMP;
    if (Ropes.suspended(player)) return Activity.ROPE;
    if (Ledges.hanging(player) || Ledges.cost(player) > 0) return Activity.LEDGE;
    if (sample.zipline) return Activity.ZIPLINE;
    if (sample.handle) return Activity.HANDLE;
    if (sample.conveyor || player.isPassenger()) return Activity.SUPPORTED;
    if (sample.hook) return Activity.HOOK;
    if (player.isSwimming()) return Activity.SWIMMING;
    if (player.isInWater())
      return player.onGround() && !player.isUnderWater() ? Activity.SUPPORTED : Activity.WADING;
    if (sample.ascending) return Activity.CLIMBING;
    if (sample.holding) return Activity.UNSUPPORTED;
    if (gliding) return Activity.GLIDING;
    if (player.isSprinting() && !player.isUsingItem() && !sample.falling) return Activity.RUNNING;
    return player.onGround() ? Activity.SUPPORTED : Activity.UNSUPPORTED;
  }

  private static double delta(ServerPlayer player, Activity activity) {
    double rate =
        switch (activity) {
          case LEDGE -> -Ledges.cost(player);
          case ROPE -> -Ropes.cost(player);
          case HOOK -> Hooks.hangingRate(player, activity.rate);
          case RUNNING -> -StaminaConfig.SPRINT.get();
          case JUMP -> -player.getAttributeValue(StaminaReserve.JUMP_COST);
          case SWIMMING -> -StaminaConfig.SWIM.get();
          case CLIMBING -> -StaminaConfig.CLIMB.get();
          default -> activity.rate;
        };
    if (rate > 0) return adjusted(rate, player.getAttributeValue(StaminaReserve.RECOVERY) - 1);
    if (rate == 0 || player.isCreative()) return 0;
    double cost = exertionCost(player, -rate, activity.efficiency);
    double multiplier =
        switch (activity) {
          case HOOK -> player.getAttributeValue(StaminaReserve.HOOK_COST);
          case RUNNING, JUMP, SWIMMING, WADING ->
              player.getAttributeValue(StaminaReserve.MOVEMENT_COST);
          case LEDGE, CLIMBING, ROPE -> player.getAttributeValue(StaminaReserve.CLIMB_COST);
          default -> 1;
        };
    return -Math.min(Double.MAX_VALUE, cost * multiplier);
  }

  static double exertionCost(
      Player player, double baseCost, @Nullable Holder<Attribute> activityEfficiency) {
    if (!StaminaReserve.get(player).isEnabled() || baseCost == 0) return 0;
    double efficiency = player.getAttributeValue(StaminaReserve.EFFICIENCY) - 1;
    if (activityEfficiency != null) efficiency += player.getAttributeValue(activityEfficiency) - 1;
    double multiplier = player.getAttributeValue(StaminaReserve.EXERTION_COST);
    if (multiplier == 0) return 0;
    return Math.min(Double.MAX_VALUE, -adjusted(-baseCost, efficiency) * multiplier);
  }

  private static StaminaActivityEvent.Claim sustainedActivity(
      ServerPlayer player, boolean onConveyor) {
    if (player.isSpectator()
        || player.getAbilities().flying
        || player.isFallFlying()
        || player.isPassenger()
        || onConveyor) return null;
    return NeoForge.EVENT_BUS.post(new StaminaActivityEvent(player)).claim();
  }

  private static double adjusted(double delta, double efficiency) {
    if (!Double.isFinite(efficiency)) return delta;
    double factor = 1 + Math.abs(efficiency);
    return (delta > 0) == (efficiency > 0) ? delta * factor : delta / factor;
  }

  public static boolean blocksFastMovement(Player player) {
    return Ropes.preventsSprint(player)
        || !player.isCreative() && !player.isPassenger() && StaminaReserve.get(player).isDepleted();
  }

  @SubscribeEvent
  public static void loggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
    if (event.getEntity() instanceof ServerPlayer player) clear(player);
  }

  @SubscribeEvent
  public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
    if (event.getEntity() instanceof ServerPlayer player) clear(player);
  }

  private static void clear(ServerPlayer player) {
    SAMPLES.remove(player);
    ShipTravel.clear(player);
  }

  public static boolean slippingOnClimbable(Player player) {
    return !player.isCreative()
        && !player.onGround()
        && !player.isPassenger()
        && player.onClimbable()
        && StaminaReserve.get(player).isDepleted();
  }

  public static boolean blocksGlider(ServerPlayer player) {
    Sample sample = sample(player);
    return Ledges.hanging(player)
        || Ropes.gripping(player)
        || Hooks.loadBearing(player)
        || sample.hook
            && sample.slippingHook != null
            && Hooks.anchorIdentity(player) == sample.slippingHook
        || sample.holding
        || sample.zipline
        || sample.handle
        || sample.conveyor;
  }

  private static Sample beforeUpdate(ServerPlayer player, StaminaReserve reserve) {
    Sample sample = sample(player);
    boolean supported = player.onGround() || player.isPassenger();
    sample.zipline = ShipTravel.onZipline(player);
    sample.conveyor = !sample.zipline && ShipTravel.onConveyor(player);
    if ((supported && !sample.zipline) || !reserve.isDepleted()) {
      sample.exhaustionTick = Integer.MIN_VALUE;
      sample.warned = null;
    }
    sample.ascent(player);
    sample.hook = Hooks.loadBearing(player);
    if (reserve.isEnabled()
        && !supported
        && sample.slippingHook != null
        && sample.slippingHook == Hooks.anchorIdentity(player)) {
      sample.hook = true;
    } else {
      sample.slippingHook = null;
    }
    sample.handle =
        !supported
            && !sample.conveyor
            && !player.getAbilities().flying
            && !player.isInWaterOrBubble()
            && ShipTravel.onHandle(player);
    if (blocksFastMovement(player)) stopFastMovement(player);
    return sample;
  }

  private static void afterUpdate(ServerPlayer player, StaminaReserve reserve, Activity activity) {
    if (blocksFastMovement(player)) stopFastMovement(player);
    applyExhaustionSpeed(
        player, reserve.isDepleted() && !player.isCreative() && !player.isSpectator());
    if (player.isCreative() || !reserve.isDepleted()) return;
    switch (activity) {
      case HOOK -> exhausted(player, Restraint.HOOK);
      case HANDLE -> exhausted(player, Restraint.HANDLE);
      case ZIPLINE -> exhausted(player, Restraint.ZIPLINE);
      default -> {}
    }
  }

  private static void applyExhaustionSpeed(ServerPlayer player, boolean exhausted) {
    var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
    if (speed == null) return;
    if (exhausted) {
      if (!speed.hasModifier(EXHAUSTION.id())) speed.addTransientModifier(EXHAUSTION);
    } else {
      speed.removeModifier(EXHAUSTION.id());
    }
  }

  private static void stopFastMovement(Player player) {
    if (player.isSprinting()) player.setSprinting(false);
    if (player.isSwimming()) player.setSwimming(false);
  }

  private static void exhausted(ServerPlayer player, Restraint restraint) {
    Sample sample = sample(player);
    if (sample.exhaustionTick == Integer.MIN_VALUE) sample.exhaustionTick = player.tickCount;
    if (sample.warned != restraint) {
      sample.warned = restraint;
      player.displayClientMessage(Component.translatable(restraint.warning), true);
    }

    if (player.tickCount - sample.exhaustionTick < GRACE_TICKS) {
      if (restraint == Restraint.HOOK && sample.hook) {
        sample.slippingHook = Hooks.anchorIdentity(player);
        Hooks.slip(player);
      }
      return;
    }

    switch (restraint) {
      case HOOK -> {
        if (sample.hook) Hooks.release(player);
        sample.slippingHook = null;
      }
      case HANDLE -> ShipTravel.releaseHandle(player);
      case ZIPLINE -> ShipTravel.releaseZipline(player);
    }
  }

  private static Sample sample(ServerPlayer player) {
    return SAMPLES.computeIfAbsent(player, key -> new Sample());
  }

  private enum Activity {
    SUPPORTED(20, 0, null),
    UNSUPPORTED(0, 0, null),
    RUNNING(0, 10, StaminaReserve.RUNNING_EFFICIENCY),
    JUMP(0, 10, null),
    SWIMMING(0, 10, StaminaReserve.SWIMMING_EFFICIENCY),
    WADING(-3, 10, null),
    CLIMBING(0, 10, null),
    LEDGE(0, 10, null),
    ROPE(0, 10, null),
    HOOK(-3, 10, null),
    HANDLE(-3, 10, null),
    ZIPLINE(-0.5, 10, null),
    GLIDING(-3, 10, StaminaReserve.GLIDING_EFFICIENCY);

    private final double rate;
    private final int recoveryDelay;
    private final @Nullable Holder<Attribute> efficiency;

    Activity(double rate, int recoveryDelay, @Nullable Holder<Attribute> efficiency) {
      this.rate = rate;
      this.recoveryDelay = recoveryDelay;
      this.efficiency = efficiency;
    }
  }

  private enum Restraint {
    HOOK("endurance.stamina.hook_slip"),
    HANDLE("endurance.stamina.handle_slip"),
    ZIPLINE("endurance.stamina.zipline_slip");

    private final String warning;

    Restraint(String warning) {
      this.warning = warning;
    }
  }

  private static final class Sample {
    private Level level;
    private Object body;
    private boolean climbing;
    private boolean jumped;
    private double height;
    private boolean ascending;
    private boolean falling;
    private boolean holding;
    private boolean hook;
    private Object slippingHook;
    private boolean handle;
    private boolean zipline;
    private boolean conveyor;
    private int exhaustionTick = Integer.MIN_VALUE;
    private Restraint warned;
    private final StaminaWarning warning = new StaminaWarning();

    private void ascent(ServerPlayer player) {
      var currentLevel = player.level();
      var frame = ShipTravel.climbFrame(player);
      Object currentBody = frame.body();
      double currentHeight = frame.height();
      double rise = currentHeight - height;
      boolean sameBody = level == currentLevel && body == currentBody;
      falling = !player.onGround() && (player.fallDistance > 0 || sameBody && rise < 0);
      boolean onClimbable =
          !player.isInWaterOrBubble() && !player.isPassenger() && player.onClimbable();
      ascending =
          onClimbable && climbing && sameBody && !player.onGround() && rise > 0.01 && rise <= 0.32;
      holding = onClimbable && !player.onGround();
      level = currentLevel;
      body = currentBody;
      climbing = onClimbable;
      height = currentHeight;
    }
  }
}
