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
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

@EventBusSubscriber(modid = "endurance")
final class HookNetwork {
  private HookNetwork() {}

  @SubscribeEvent
  public static void register(RegisterPayloadHandlersEvent event) {
    var registrar = event.registrar("6");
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

  record Controls(boolean in, boolean out, boolean jump, boolean steering, int sequence)
      implements CustomPacketPayload {
    static final Controls IDLE = new Controls(false, false, false, false, 0);
    static final Type<Controls> TYPE = new Type<>(Hooks.id("hook_controls"));
    static final StreamCodec<RegistryFriendlyByteBuf, Controls> CODEC =
        StreamCodec.of(
            (buffer, controls) -> {
              buffer.writeByte(
                  (controls.in ? 1 : 0)
                      | (controls.out ? 2 : 0)
                      | (controls.jump ? 4 : 0)
                      | (controls.steering ? 8 : 0));
              buffer.writeVarInt(controls.sequence);
            },
            buffer -> {
              int flags = buffer.readUnsignedByte();
              if ((flags & ~15) != 0) throw new DecoderException("Invalid Endurance hook controls");
              return new Controls(
                  (flags & 1) != 0,
                  (flags & 2) != 0,
                  (flags & 4) != 0,
                  (flags & 8) != 0,
                  buffer.readVarInt());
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
      List<HookGeometry.MovingPoint> moving,
      @Nullable Quaternionf localRotation,
      boolean anchored,
      double length,
      Vec3 velocity,
      @Nullable Vec3 supportReach,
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
      buffer.writeVarInt(snapshot.moving.size());
      for (var point : snapshot.moving) {
        buffer.writeVarInt(point.index());
        buffer.writeUUID(point.ship());
        buffer.writeVec3(point.local());
        buffer.writeVec3(point.motion());
        buffer.writeVarInt(point.part() + 1);
        if (point.part() >= 0) buffer.writeVarInt(point.entity());
      }
      buffer.writeNullable(
          snapshot.localRotation, (buf, rotation) -> buf.writeQuaternion(rotation));
      buffer.writeBoolean(snapshot.anchored);
      buffer.writeDouble(snapshot.length);
      if (snapshot.anchored) {
        buffer.writeNullable(snapshot.supportReach, (buf, reach) -> buf.writeVec3(reach));
      } else {
        buffer.writeVec3(snapshot.velocity);
      }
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
      int count = buffer.readVarInt();
      if (count < 0 || count > size) throw new DecoderException("Invalid moving contact count");
      var moving = new ArrayList<HookGeometry.MovingPoint>(count);
      int previous = -1;
      for (int i = 0; i < count; i++) {
        int index = buffer.readVarInt();
        if (index <= previous || index >= size)
          throw new DecoderException("Invalid moving contact index");
        var id = buffer.readUUID();
        Vec3 local = buffer.readVec3();
        Vec3 motion = buffer.readVec3();
        // Zero denotes a ship. Any bend, as well as the tip, can follow a whale part.
        int encodedPart = buffer.readVarInt();
        if (encodedPart < 0) throw new DecoderException("Invalid moving hook part");
        int part = encodedPart - 1;
        int entity = part < 0 ? 0 : buffer.readVarInt();
        moving.add(new HookGeometry.MovingPoint(index, id, local, motion, entity, part));
        previous = index;
      }
      Quaternionf rotation = buffer.readNullable(buf -> buf.readQuaternion());
      boolean anchored = buffer.readBoolean();
      return new Snapshot(
          owner,
          dimension,
          hand,
          head,
          List.copyOf(points),
          List.copyOf(moving),
          rotation,
          anchored,
          buffer.readDouble(),
          anchored ? Vec3.ZERO : buffer.readVec3(),
          anchored ? buffer.readNullable(buf -> buf.readVec3()) : null,
          buffer.readVarInt());
    }

    @Override
    public Type<Snapshot> type() {
      return TYPE;
    }
  }
}
