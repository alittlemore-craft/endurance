package io.github.alittlemorecraft.endurance.rope;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = "endurance")
final class RopeNetwork {
  private RopeNetwork() {}

  @SubscribeEvent
  public static void register(RegisterPayloadHandlersEvent event) {
    var registrar = event.registrar("7");
    registrar.playToServer(
        Input.TYPE,
        Input.CODEC,
        (msg, ctx) -> {
          if (ctx.player() instanceof ServerPlayer player) Ropes.input(player, msg);
        });
    registrar.playToClient(View.TYPE, View.CODEC, (msg, ctx) -> RopeClient.update(msg));
    registrar.playToClient(Hold.TYPE, Hold.CODEC, (msg, ctx) -> RopeClient.position(msg));
  }

  enum Action {
    USE,
    ATTACK,
    MOVE,
    STOP,
    CONTINUE,
    THROW,
    TRANSFER,
    MOUNT,
    CUT,
    CLIP,
    PLACE_STOPPER,
    REMOVE_STOPPER,
    PICKS,
    TAP,
    TIE,
    DROP,
    PAY_OUT
  }

  static final int IN = 1,
      OUT = 2,
      LEFT = 4,
      RIGHT = 8,
      FORWARD = 16,
      BACK = 32,
      JUMP = 64,
      AIR = 128,
      HOLD_USE = 256,
      HOLD_JUMP = 512;
  static final UUID NONE = new UUID(0, 0);

  record Input(Action action, InteractionHand hand, UUID id, int revision, double index, int keys)
      implements CustomPacketPayload {
    static final Type<Input> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("endurance", "rope_input"));
    static final StreamCodec<RegistryFriendlyByteBuf, Input> CODEC =
        StreamCodec.of(
            (b, m) -> {
              b.writeEnum(m.action);
              b.writeEnum(m.hand);
              b.writeUUID(m.id);
              b.writeVarInt(m.revision);
              b.writeFloat((float) m.index);
              b.writeVarInt(m.keys);
            },
            b ->
                new Input(
                    b.readEnum(Action.class),
                    b.readEnum(InteractionHand.class),
                    b.readUUID(),
                    b.readVarInt(),
                    b.readFloat(),
                    b.readVarInt()));

    @Override
    public Type<Input> type() {
      return TYPE;
    }
  }

  record Fitting(int index, RopeLine.Kind kind, BlockPos block, Direction face) {}

  record View(
      ResourceLocation dimension,
      UUID id,
      int revision,
      List<Vec3> points,
      List<Fitting> fittings,
      Map<Integer, RopeLine.Stopper> stoppers)
      implements CustomPacketPayload {
    View(
        ResourceLocation dimension,
        UUID id,
        int revision,
        List<Vec3> points,
        List<Fitting> fittings) {
      this(dimension, id, revision, points, fittings, Map.of());
    }

    static final Type<View> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("endurance", "rope_view"));
    static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC =
        StreamCodec.of(View::write, View::read);

    private static void write(RegistryFriendlyByteBuf b, View m) {
      b.writeResourceLocation(m.dimension);
      b.writeUUID(m.id);
      b.writeVarInt(m.revision);
      b.writeVarInt(m.points.size());
      if (m.points.isEmpty()) return;
      Vec3 start = m.points.getFirst();
      b.writeVec3(start);
      for (int i = 1; i < m.points.size(); i++) {
        Vec3 offset = m.points.get(i).subtract(start);
        b.writeVarInt((int) Math.round(offset.x * 256));
        b.writeVarInt((int) Math.round(offset.y * 256));
        b.writeVarInt((int) Math.round(offset.z * 256));
      }
      b.writeVarInt(m.stoppers.size());
      m.stoppers.forEach(
          (index, kind) -> {
            b.writeVarInt(index);
            b.writeEnum(kind);
          });
      b.writeVarInt(m.fittings.size());
      for (var s : m.fittings) {
        b.writeVarInt(s.index);
        b.writeEnum(s.kind);
        b.writeBlockPos(s.block);
        b.writeEnum(s.face);
        if (s.index != 0) b.writeVec3(m.points.get(s.index));
      }
    }

    private static View read(RegistryFriendlyByteBuf b) {
      var dim = b.readResourceLocation();
      var id = b.readUUID();
      int revision = b.readVarInt();
      int size = b.readVarInt();
      if (size == 0) return new View(dim, id, revision, List.of(), List.of());
      if (size < 0 || size > 2 * RopeLine.LIMIT + 1)
        throw new DecoderException("Invalid rope size");
      var points = new ArrayList<Vec3>(size);
      Vec3 start = b.readVec3();
      points.add(start);
      for (int i = 1; i < size; i++)
        points.add(start.add(b.readVarInt() / 256., b.readVarInt() / 256., b.readVarInt() / 256.));
      int rings = b.readVarInt();
      if (rings < 0 || rings > size) throw new DecoderException("Invalid stopper count");
      var stoppers = new java.util.TreeMap<Integer, RopeLine.Stopper>();
      for (int i = 0; i < rings; i++) {
        int index = b.readVarInt();
        if (index < 0 || index >= size) throw new DecoderException("Invalid stopper position");
        stoppers.put(index, b.readEnum(RopeLine.Stopper.class));
      }
      int count = b.readVarInt();
      if (count < 0 || count > size) throw new DecoderException("Invalid fitting count");
      var fittings = new ArrayList<Fitting>();
      for (int i = 0; i < count; i++) {
        int index = b.readVarInt();
        if (index < 0 || index >= size) throw new DecoderException("Invalid fitting position");
        fittings.add(
            new Fitting(
                index,
                b.readEnum(RopeLine.Kind.class),
                b.readBlockPos(),
                b.readEnum(Direction.class)));
        if (index != 0) points.set(index, b.readVec3());
      }
      return new View(dim, id, revision, points, fittings, stoppers);
    }

    @Override
    public Type<View> type() {
      return TYPE;
    }
  }

  record Hold(
      ResourceLocation dimension,
      int player,
      boolean active,
      Vec3 feet,
      UUID line,
      double index,
      RiderState.Mode mode,
      boolean tether,
      boolean resting,
      boolean reinforcedTether,
      boolean reinforcedTrolley,
      int release,
      int crossing,
      Vec3 anchor,
      PickStroke picks,
      RopeCarry carry)
      implements CustomPacketPayload {
    static final Type<Hold> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("endurance", "rope_hold"));
    static final StreamCodec<RegistryFriendlyByteBuf, Hold> CODEC =
        StreamCodec.of(
            (b, m) -> {
              b.writeResourceLocation(m.dimension);
              b.writeVarInt(m.player);
              b.writeBoolean(m.active);
              b.writeVec3(m.feet);
              b.writeUUID(m.line);
              b.writeDouble(m.index);
              b.writeEnum(m.mode);
              b.writeBoolean(m.tether);
              b.writeBoolean(m.resting);
              b.writeBoolean(m.reinforcedTether);
              b.writeBoolean(m.reinforcedTrolley);
              b.writeVarInt(m.release);
              b.writeVarInt(m.crossing);
              b.writeBoolean(m.anchor != null);
              if (m.anchor != null) b.writeVec3(m.anchor);
              b.writeBoolean(m.picks != null);
              if (m.picks != null) {
                b.writeEnum(m.picks.face());
                b.writeVarInt(m.picks.beat());
                b.writeVec3(m.picks.left());
                b.writeVec3(m.picks.right());
              }
              b.writeBoolean(m.carry != null);
              if (m.carry != null) {
                b.writeVec3(m.carry.pivot());
                b.writeDouble(m.carry.length());
                b.writeBoolean(m.carry.second() != null);
                if (m.carry.second() != null) {
                  b.writeVec3(m.carry.second());
                  b.writeDouble(m.carry.remaining());
                }
              }
            },
            b ->
                new Hold(
                    b.readResourceLocation(),
                    b.readVarInt(),
                    b.readBoolean(),
                    b.readVec3(),
                    b.readUUID(),
                    b.readDouble(),
                    b.readEnum(RiderState.Mode.class),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readBoolean() ? b.readVec3() : null,
                    b.readBoolean()
                        ? new PickStroke(
                            b.readEnum(Direction.class), b.readVarInt(), b.readVec3(), b.readVec3())
                        : null,
                    b.readBoolean() ? readCarry(b) : null));

    private static RopeCarry readCarry(RegistryFriendlyByteBuf b) {
      Vec3 pivot = b.readVec3();
      double length = b.readDouble();
      return b.readBoolean()
          ? new RopeCarry(pivot, length, b.readVec3(), b.readDouble())
          : new RopeCarry(pivot, length);
    }

    @Override
    public Type<Hold> type() {
      return TYPE;
    }
  }
}
