package io.github.alittlemorecraft.endurance.hook;

import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = "endurance")
final class HookNetwork {
  private HookNetwork() {}

  @SubscribeEvent
  public static void register(RegisterPayloadHandlersEvent event) {
    var registrar = event.registrar("2");
    registrar.playToServer(
        Controls.TYPE,
        Controls.CODEC,
        (payload, context) -> {
          if (context.player() instanceof ServerPlayer player) Hooks.input(player, payload);
        });
    registrar.playToClient(
        Snapshot.TYPE, Snapshot.CODEC, (payload, context) -> HookClient.accept(payload));
  }

  static void snapshot(ServerPlayer player, Snapshot snapshot) {
    PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, snapshot);
  }

  record Controls(boolean in, boolean out, boolean jump, int sequence)
      implements CustomPacketPayload {
    static final Controls IDLE = new Controls(false, false, false, 0);
    static final Type<Controls> TYPE = new Type<>(Hooks.id("hook_controls"));
    static final StreamCodec<RegistryFriendlyByteBuf, Controls> CODEC =
        StreamCodec.of(
            (buffer, controls) -> {
              buffer.writeByte(
                  (controls.in ? 1 : 0) | (controls.out ? 2 : 0) | (controls.jump ? 4 : 0));
              buffer.writeVarInt(controls.sequence);
            },
            buffer -> {
              int flags = buffer.readUnsignedByte();
              if ((flags & ~7) != 0) throw new DecoderException("Invalid Endurance hook controls");
              return new Controls(
                  (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, buffer.readVarInt());
            });

    @Override
    public Type<Controls> type() {
      return TYPE;
    }
  }

  record Snapshot(
      int owner,
      ResourceLocation dimension,
      InteractionHand hand,
      ResourceLocation head,
      List<Vec3> points,
      boolean anchored,
      double length,
      Vec3 velocity,
      int acknowledgedInput)
      implements CustomPacketPayload {
    static final Type<Snapshot> TYPE = new Type<>(Hooks.id("hook_snapshot"));
    static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC =
        StreamCodec.of(Snapshot::write, Snapshot::read);

    private static void write(RegistryFriendlyByteBuf buffer, Snapshot snapshot) {
      buffer.writeVarInt(snapshot.owner);
      buffer.writeResourceLocation(snapshot.dimension);
      buffer.writeEnum(snapshot.hand);
      buffer.writeResourceLocation(snapshot.head);
      buffer.writeVarInt(snapshot.points.size());
      for (Vec3 point : snapshot.points) buffer.writeVec3(point);
      buffer.writeBoolean(snapshot.anchored);
      buffer.writeDouble(snapshot.length);
      buffer.writeVec3(snapshot.velocity);
      buffer.writeVarInt(snapshot.acknowledgedInput);
    }

    private static Snapshot read(RegistryFriendlyByteBuf buffer) {
      int owner = buffer.readVarInt();
      ResourceLocation dimension = buffer.readResourceLocation();
      InteractionHand hand = buffer.readEnum(InteractionHand.class);
      ResourceLocation head = buffer.readResourceLocation();
      int size = buffer.readVarInt();
      if (size < 0 || size > RopePath.MAX_BENDS + 1) {
        throw new DecoderException("Invalid Endurance hook path size: " + size);
      }
      List<Vec3> points = new ArrayList<>(size);
      for (int index = 0; index < size; index++) points.add(buffer.readVec3());
      return new Snapshot(
          owner,
          dimension,
          hand,
          head,
          List.copyOf(points),
          buffer.readBoolean(),
          buffer.readDouble(),
          buffer.readVec3(),
          buffer.readVarInt());
    }

    @Override
    public Type<Snapshot> type() {
      return TYPE;
    }
  }
}
