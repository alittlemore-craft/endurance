package io.github.alittlemorecraft.endurance.compat;

import dev.simulated_team.simulated.content.blocks.rope.strand.client.ZiplineClientManager;
import dev.simulated_team.simulated.index.SimClickInteractions;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = "endurance")
public final class SimulatedNetwork {
  private SimulatedNetwork() {}

  @SubscribeEvent
  public static void register(RegisterPayloadHandlersEvent event) {
    if (!ShipTravel.hasSimulated()) return;
    var registrar = event.registrar("1").optional();
    registrar.playToClient(
        DropRope.TYPE, DropRope.CODEC, (cue, context) -> Client.dropRope(cue.rope()));
    registrar.playToClient(
        DropHandle.TYPE, DropHandle.CODEC, (cue, context) -> Client.dropHandle(cue.position()));
  }

  static void dropRope(ServerPlayer player, UUID rope) {
    if (player.connection != null && player.connection.hasChannel(DropRope.TYPE)) {
      PacketDistributor.sendToPlayer(player, new DropRope(rope));
    }
  }

  static void dropHandle(ServerPlayer player, BlockPos position) {
    if (player.connection != null && player.connection.hasChannel(DropHandle.TYPE)) {
      PacketDistributor.sendToPlayer(player, new DropHandle(position));
    }
  }

  private record DropRope(UUID rope) implements CustomPacketPayload {
    private static final Type<DropRope> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("endurance", "stamina_drop_rope"));
    private static final StreamCodec<RegistryFriendlyByteBuf, DropRope> CODEC =
        StreamCodec.composite(UUIDUtil.STREAM_CODEC, DropRope::rope, DropRope::new);

    @Override
    public Type<DropRope> type() {
      return TYPE;
    }
  }

  private record DropHandle(BlockPos position) implements CustomPacketPayload {
    private static final Type<DropHandle> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("endurance", "stamina_drop_handle"));
    private static final StreamCodec<RegistryFriendlyByteBuf, DropHandle> CODEC =
        StreamCodec.composite(BlockPos.STREAM_CODEC, DropHandle::position, DropHandle::new);

    @Override
    public Type<DropHandle> type() {
      return TYPE;
    }
  }

  private static final class Client {
    private Client() {}

    private static void dropRope(UUID rope) {
      if (rope.equals(ZiplineClientManager.ridingRope)) ZiplineClientManager.disembark();
    }

    private static void dropHandle(BlockPos position) {
      var handle = SimClickInteractions.HANDLE_HANDLER;
      if (handle.isBlockActive(position)) handle.stop();
    }
  }
}
