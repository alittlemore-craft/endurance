package io.github.alittlemorecraft.endurance.ledge;

import io.github.alittlemorecraft.endurance.hook.HookGeometry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = "endurance")
public final class LedgeNetwork {
  private LedgeNetwork() {}

  @SubscribeEvent
  public static void register(RegisterPayloadHandlersEvent event) {
    var registrar = event.registrar("2");
    registrar.playToServer(
        Input.TYPE,
        Input.CODEC,
        (input, context) -> {
          if (context.player() instanceof ServerPlayer player) Ledges.input(player, input);
        });
    registrar
        .versioned("3")
        .playToClient(State.TYPE, State.CODEC, (state, context) -> LedgeClient.accept(state));
  }

  public record Input(
      boolean jump,
      boolean sneak,
      int side,
      boolean use,
      int target,
      int accepted,
      boolean separate,
      boolean leap,
      int sequence)
      implements CustomPacketPayload {
    public Input(boolean jump, boolean sneak, int side, boolean use, int target, int accepted) {
      this(jump, sneak, side, use, target, accepted, false, false, 0);
    }

    public Input stamped(int number) {
      return new Input(jump, sneak, side, use, target, accepted, separate, leap, number);
    }

    static final Input IDLE = new Input(false, false, 0, false, 0, 0);
    static final Type<Input> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("endurance", "ledge_input"));
    static final StreamCodec<RegistryFriendlyByteBuf, Input> CODEC =
        StreamCodec.of(
            (buf, input) -> {
              buf.writeBoolean(input.jump);
              buf.writeBoolean(input.sneak);
              buf.writeByte(input.side);
              buf.writeBoolean(input.use);
              buf.writeVarInt(input.target);
              buf.writeVarInt(input.accepted);
              buf.writeBoolean(input.separate);
              buf.writeBoolean(input.leap);
              buf.writeVarInt(input.sequence);
            },
            buf ->
                new Input(
                    buf.readBoolean(),
                    buf.readBoolean(),
                    Integer.signum(buf.readByte()),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readVarInt()));

    @Override
    public Type<Input> type() {
      return TYPE;
    }
  }

  public enum Motion {
    HANG,
    PULL,
    VAULT,
    BARRIER,
    ASSIST,
    HOOK
  }

  public record State(
      int owner,
      ResourceLocation dimension,
      Vec3 feet,
      Vec3 reach,
      @Nullable HookGeometry.MovingPoint deck,
      int offer,
      int helper,
      boolean assisted,
      boolean slipping,
      Vec3 hand,
      Vec3 out,
      double travel,
      Motion motion,
      float readiness,
      boolean blocked,
      float progress,
      int duration,
      float animationTick)
      implements CustomPacketPayload {
    static final Type<State> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("endurance", "ledge_state"));
    static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC =
        StreamCodec.of(
            (buf, state) -> {
              buf.writeVarInt(state.owner);
              buf.writeResourceLocation(state.dimension);
              buf.writeVec3(state.feet);
              buf.writeVec3(state.reach);
              buf.writeNullable(
                  state.deck,
                  (b, p) -> {
                    b.writeUUID(p.ship());
                    b.writeVec3(p.local());
                  });
              buf.writeVarInt(state.offer);
              buf.writeVarInt(state.helper);
              buf.writeBoolean(state.assisted);
              buf.writeBoolean(state.slipping);
              buf.writeVec3(state.hand);
              buf.writeVec3(state.out);
              buf.writeDouble(state.travel);
              buf.writeEnum(state.motion);
              buf.writeFloat(state.readiness);
              buf.writeBoolean(state.blocked);
              buf.writeFloat(state.progress);
              buf.writeVarInt(state.duration);
              buf.writeFloat(state.animationTick);
            },
            buf ->
                new State(
                    buf.readVarInt(),
                    buf.readResourceLocation(),
                    buf.readVec3(),
                    buf.readVec3(),
                    buf.readNullable(
                        b ->
                            new HookGeometry.MovingPoint(0, b.readUUID(), b.readVec3(), Vec3.ZERO)),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readVec3(),
                    buf.readVec3(),
                    buf.readDouble(),
                    buf.readEnum(Motion.class),
                    buf.readFloat(),
                    buf.readBoolean(),
                    buf.readFloat(),
                    buf.readVarInt(),
                    buf.readFloat()));

    @Override
    public Type<State> type() {
      return TYPE;
    }
  }
}
