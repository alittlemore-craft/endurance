package io.github.alittlemorecraft.endurance.movement.glider;

import io.github.alittlemorecraft.endurance.EnduranceMod;
import io.github.alittlemorecraft.endurance.hook.Hooks;
import io.github.alittlemorecraft.endurance.movement.SharedStamina;
import io.github.alittlemorecraft.endurance.movement.StaminaReserve;
import io.github.alittlemorecraft.endurance.movement.glider.GliderDescent.Phase;
import io.netty.handler.codec.DecoderException;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = EnduranceMod.MOD_ID)
public final class GliderFlight {
  private static final TagKey<Block> GEYSERS =
      TagKey.create(Registries.BLOCK, GliderTiers.id("geyser_updrafts"));
  private static final Map<ServerPlayer, ServerFlight> SERVER = new WeakHashMap<>();
  private static final Map<Player, Phase> CLIENT = new WeakHashMap<>();
  private static final Map<Player, Integer> CLIENT_WAKE = new WeakHashMap<>();
  private static final int WAKE_TICKS = 20;
  private static final double STEEP_SINK = 0.20;
  private static final double AUTO_DEPLOY_DISTANCE = 1.45;

  private GliderFlight() {}

  public static boolean update(ServerPlayer player, boolean hasStamina) {
    var tier = GliderTiers.tier(player.getMainHandItem());
    var flight = SERVER.get(player);
    if (flight == null) {
      if (tier == null) return false;
      flight = new ServerFlight(player);
      SERVER.put(player, flight);
    }
    var previous = flight.descent.phase();
    boolean endsDescent = endsDescent(player);
    double climbed = player.getY() - flight.previousHeight;
    flight.previousHeight = player.getY();
    flight.descending = !endsDescent && (climbed < -0.001 || falling(player));
    boolean available =
        !endsDescent
            && tier != null
            && !player.onClimbable()
            && !SharedStamina.blocksGlider(player);
    // Once open, a moment of upward or level travel cannot fold the canopy.
    boolean canDeploy =
        available
            && (previous != Phase.FOLDED
                || flight.descending && player.fallDistance >= AUTO_DEPLOY_DISTANCE);
    flight.descent.update(endsDescent, canDeploy, hasStamina);
    var phase = flight.descent.setSteep(player.tickCount < flight.steepUntil);
    if (phase != Phase.STEEP) flight.steepUntil = 0;
    if (phase != previous) changedPhase(player, previous, phase);
    if (phase != Phase.FOLDED && tier != null) {
      if (player.connection != null) player.connection.aboveGroundTickCount = 0;
      player.setDeltaMovement(
          glideMovement(player, player.getDeltaMovement(), tier, phase, hasStamina));
    }
    return phase != Phase.FOLDED;
  }

  public static boolean isOpen(Player player) {
    return GliderTiers.isGlider(player.getMainHandItem()) && phase(player) != Phase.FOLDED;
  }

  /** Server-side entry point for a short updraft from a passing whale. */
  public static boolean catchWhaleWake(Player player) {
    if (!(player instanceof ServerPlayer server)
        || phase(player) != Phase.GLIDING
        || !isOpen(player)
        || endsDescent(player)
        || !StaminaReserve.get(player).hasAvailableStamina()) return false;
    var flight = SERVER.get(server);
    if (flight.steepUntil > player.tickCount || flight.wakeUntil > player.tickCount) return false;
    flight.wakeUntil = player.tickCount + WAKE_TICKS;
    if (server.connection != null && server.connection.hasChannel(FlightState.TYPE))
      PacketDistributor.sendToPlayer(server, state(server, Phase.GLIDING));
    return true;
  }

  public static float steering(Player player) {
    var tier = GliderTiers.tier(player.getMainHandItem());
    return tier != null && isOpen(player) ? tier.steering : 1.0F;
  }

  static boolean acceptsInput(Player player) {
    return !endsDescent(player) && (isOpen(player) || falling(player));
  }

  static boolean toggle(Player player) {
    if (endsDescent(player)) return false;
    boolean canDeploy = falling(player);
    if (!(player instanceof ServerPlayer server)) return isOpen(player) || canDeploy;
    boolean hasStamina = StaminaReserve.get(server).hasAvailableStamina();
    var flight = SERVER.computeIfAbsent(server, ServerFlight::new);
    boolean canReopen =
        (canDeploy || flight.descending)
            && !player.onClimbable()
            && !SharedStamina.blocksGlider(server);
    var previous = flight.descent.phase();
    if (!flight.descent.toggle(canReopen, hasStamina)) return false;
    flight.steepUntil = 0;
    changedPhase(server, previous, flight.descent.phase());
    return true;
  }

  @SubscribeEvent
  public static void land(LivingFallEvent event) {
    if (event.getEntity() instanceof Player player && isOpen(player)) event.setCanceled(true);
  }

  @SubscribeEvent
  public static void offhandItem(PlayerInteractEvent.RightClickItem event) {
    blockOffhand(event, event);
  }

  @SubscribeEvent
  public static void offhandBlock(PlayerInteractEvent.RightClickBlock event) {
    blockOffhand(event, event);
  }

  @SubscribeEvent
  public static void offhandEntity(PlayerInteractEvent.EntityInteract event) {
    blockOffhand(event, event);
  }

  @SubscribeEvent
  public static void offhandSpecificEntity(PlayerInteractEvent.EntityInteractSpecific event) {
    blockOffhand(event, event);
  }

  private static void blockOffhand(PlayerInteractEvent event, ICancellableEvent cancellable) {
    if (event.getHand() == InteractionHand.OFF_HAND && isOpen(event.getEntity()))
      cancellable.setCanceled(true);
  }

  @SubscribeEvent
  public static void offhandStartUse(LivingEntityUseItemEvent.Start event) {
    if (event.getEntity() instanceof Player player && isOpen(player)) event.setCanceled(true);
  }

  public static Vec3 controlMovement(Player player, Vec3 velocity) {
    if (endsDescent(player) || player.onClimbable()) return velocity;
    var phase = phase(player);
    var tier = GliderTiers.tier(player.getMainHandItem());
    if (phase == Phase.FOLDED || tier == null) return velocity;
    boolean hasStamina = player.isCreative() || StaminaReserve.get(player).hasAvailableStamina();
    return glideMovement(player, velocity, tier, phase, hasStamina);
  }

  public static void sendDescent(Player player, boolean held) {
    Phase current = phase(player);
    if (current != Phase.GLIDING && current != Phase.STEEP) return;
    if (held || current == Phase.STEEP) {
      PacketDistributor.sendToServer(new DescentControl(held));
      CLIENT.put(player, held ? Phase.STEEP : Phase.GLIDING);
    }
  }

  private static void descend(ServerPlayer player, boolean held) {
    var flight = SERVER.get(player);
    if (flight == null || !isOpen(player)) return;
    flight.steepUntil = held ? player.tickCount + 5 : 0;
  }

  @SubscribeEvent
  public static void network(RegisterPayloadHandlersEvent event) {
    event
        .registrar("3")
        .playToServer(
            DescentControl.TYPE,
            DescentControl.CODEC,
            (payload, context) -> {
              if (context.player() instanceof ServerPlayer player) descend(player, payload.held());
            })
        .playToClient(
            FlightState.TYPE,
            FlightState.STREAM_CODEC,
            (payload, context) -> {
              if (context.player().level().getEntity(payload.entityId()) instanceof Player player) {
                if (payload.phase() == Phase.FOLDED) CLIENT.remove(player);
                else CLIENT.put(player, payload.phase());
                if (payload.wakeTicks() > 0)
                  CLIENT_WAKE.put(player, player.tickCount + payload.wakeTicks());
                else CLIENT_WAKE.remove(player);
              }
            });
  }

  @SubscribeEvent
  public static void beginTracking(PlayerEvent.StartTracking event) {
    if (event.getEntity() instanceof ServerPlayer watcher
        && event.getTarget() instanceof ServerPlayer tracked
        && watcher.connection != null
        && watcher.connection.hasChannel(FlightState.TYPE)
        && isOpen(tracked)) {
      PacketDistributor.sendToPlayer(watcher, state(tracked, phase(tracked)));
    }
  }

  @SubscribeEvent
  public static void dimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
    if (event.getEntity() instanceof ServerPlayer server && SERVER.remove(server) != null)
      broadcast(server, Phase.FOLDED);
  }

  @SubscribeEvent
  public static void loggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
    if (event.getEntity() instanceof ServerPlayer server) SERVER.remove(server);
  }

  private static Phase phase(Player player) {
    if (player instanceof ServerPlayer server) {
      var flight = SERVER.get(server);
      return flight == null ? Phase.FOLDED : flight.descent.phase();
    }
    return CLIENT.getOrDefault(player, Phase.FOLDED);
  }

  private static void broadcast(ServerPlayer player, Phase phase) {
    if (player.connection != null && player.connection.hasChannel(FlightState.TYPE))
      PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, state(player, phase));
  }

  private static void changedPhase(ServerPlayer player, Phase previous, Phase current) {
    if (previous == Phase.FOLDED && current != Phase.FOLDED) Hooks.recallFree(player);
    if (current != Phase.GLIDING) SERVER.get(player).wakeUntil = 0;
    broadcast(player, current);
  }

  private static FlightState state(ServerPlayer player, Phase phase) {
    var flight = SERVER.get(player);
    return new FlightState(
        player.getId(),
        phase,
        flight == null ? 0 : Math.max(0, flight.wakeUntil - player.tickCount));
  }

  private static boolean endsDescent(Player player) {
    return player.onGround()
        || player.isInWaterOrBubble()
        || player.isPassenger()
        || player.isFallFlying()
        || player.isSpectator()
        || !player.isAlive()
        || player.getAbilities().flying;
  }

  private static boolean falling(Player player) {
    return !player.onClimbable() && player.getDeltaMovement().y < -0.02;
  }

  private static Vec3 glideMovement(
      Player player, Vec3 velocity, GliderItem tier, Phase phase, boolean hasStamina) {
    double targetY =
        phase == Phase.GLIDING ? tier.verticalSpeed(hasStamina ? updraft(player) : 0) : -tier.sink;
    if (!Double.isFinite(targetY)) targetY = -tier.sink;
    double y =
        phase == Phase.STEEP ? -Math.max(STEEP_SINK, tier.sink) : Math.max(velocity.y, targetY);
    player.fallDistance = 0;
    if (player.isUsingItem()) player.stopUsingItem();
    return new Vec3(velocity.x, y, velocity.z);
  }

  private static double updraft(Player player) {
    int wakeUntil =
        player instanceof ServerPlayer server
            ? SERVER.get(server).wakeUntil
            : CLIENT_WAKE.getOrDefault(player, 0);
    if (wakeUntil > player.tickCount) return 1;
    var level = player.level();
    var center = player.blockPosition();
    double strength = 0;
    BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    for (int x = -1; x <= 1; x++) {
      for (int z = -1; z <= 1; z++) {
        pos.setWithOffset(center, x, 0, z);
        if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
        for (int depth = 0; depth <= 10; depth++) {
          pos.setWithOffset(center, x, -depth, z);
          var state = level.getBlockState(pos);
          int height = 0;
          if (state.getBlock() instanceof BaseFireBlock
              || state.getBlock() instanceof CampfireBlock && state.getValue(CampfireBlock.LIT)) {
            height = 10;
          } else if (state.is(GEYSERS)) {
            var active = state.getBlock().getStateDefinition().getProperty("active");
            if (active instanceof BooleanProperty lit && state.getValue(lit)) height = 8;
          }
          double distance = player.getY() - pos.getY();
          if (height > 0 && distance <= height) {
            strength = Math.max(strength, (height + 1 - distance) / (height + 1));
          }
          if (height > 0 || state.isFaceSturdy(level, pos, Direction.UP)) break;
        }
      }
    }
    return strength;
  }

  private static final class ServerFlight {
    private final GliderDescent descent = new GliderDescent();
    private double previousHeight;
    private boolean descending;
    private int steepUntil;
    private int wakeUntil;

    ServerFlight(ServerPlayer player) {
      previousHeight = player.getY();
    }
  }

  private record DescentControl(boolean held) implements CustomPacketPayload {
    static final Type<DescentControl> TYPE = new Type<>(GliderTiers.id("glider_descent"));
    static final StreamCodec<RegistryFriendlyByteBuf, DescentControl> CODEC =
        StreamCodec.composite(ByteBufCodecs.BOOL, DescentControl::held, DescentControl::new);

    @Override
    public Type<DescentControl> type() {
      return TYPE;
    }
  }

  private record FlightState(int entityId, Phase phase, int wakeTicks)
      implements CustomPacketPayload {
    private static final Type<FlightState> TYPE = new Type<>(GliderTiers.id("glider_state"));
    private static final StreamCodec<RegistryFriendlyByteBuf, FlightState> STREAM_CODEC =
        StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            FlightState::entityId,
            ByteBufCodecs.VAR_INT.map(FlightState::decodePhase, Phase::ordinal),
            FlightState::phase,
            ByteBufCodecs.VAR_INT,
            FlightState::wakeTicks,
            FlightState::new);

    private static Phase decodePhase(int index) {
      var phases = Phase.values();
      if (index < 0 || index >= phases.length) {
        throw new DecoderException("Unknown glider phase " + index);
      }
      return phases[index];
    }

    @Override
    public Type<FlightState> type() {
      return TYPE;
    }
  }
}
