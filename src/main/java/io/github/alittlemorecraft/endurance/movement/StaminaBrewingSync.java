package io.github.alittlemorecraft.endurance.movement;

import io.github.alittlemorecraft.endurance.EnduranceMod;
import io.netty.util.AttributeKey;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = EnduranceMod.MOD_ID)
public final class StaminaBrewingSync {
  private static final AttributeKey<Boolean> PROGRESSION =
      AttributeKey.valueOf(StaminaBrewingSync.class, "progression");
  private static final ThreadLocal<Boolean> CLIENT_BOOTSTRAP = new ThreadLocal<>();

  private StaminaBrewingSync() {}

  @SubscribeEvent
  public static void register(RegisterPayloadHandlersEvent event) {
    event
        .registrar("1")
        .configurationToClient(
            Rules.TYPE,
            Rules.CODEC,
            (rules, context) ->
                context.connection().channel().attr(PROGRESSION).set(rules.enabled()));
  }

  @SubscribeEvent
  public static void configure(RegisterConfigurationTasksEvent event) {
    var listener = event.getListener();
    if (!listener.getConnection().isMemoryConnection() && listener.hasChannel(Rules.TYPE)) {
      event.register(new SendRules(listener));
    }
  }

  // Brewing registration runs inside the play listener's constructor, before client login.
  // Scope the server's setting to this one bootstrap, even after a failed connection.
  public static PotionBrewing clientBootstrap(
      Connection connection, Supplier<PotionBrewing> build) {
    var enabled = connection.channel().attr(PROGRESSION).get();
    if (enabled == null) return build.get();
    CLIENT_BOOTSTRAP.set(enabled);
    try {
      return build.get();
    } finally {
      CLIENT_BOOTSTRAP.remove();
    }
  }

  static boolean acquisitionEnabled() {
    var enabled = CLIENT_BOOTSTRAP.get();
    return enabled != null ? enabled : StaminaConfig.acquisitionEnabled();
  }

  private record Rules(boolean enabled) implements CustomPacketPayload {
    private static final Type<Rules> TYPE = new Type<>(StaminaReserve.id("brewing_rules"));
    private static final StreamCodec<FriendlyByteBuf, Rules> CODEC =
        StreamCodec.composite(ByteBufCodecs.BOOL, Rules::enabled, Rules::new);

    @Override
    public Type<Rules> type() {
      return TYPE;
    }
  }

  private record SendRules(ServerConfigurationPacketListener listener)
      implements ICustomConfigurationTask {
    private static final Type TYPE = new Type(Rules.TYPE.id());

    @Override
    public Type type() {
      return TYPE;
    }

    @Override
    public void run(Consumer<CustomPacketPayload> sender) {
      sender.accept(new Rules(StaminaConfig.acquisitionEnabled()));
      listener.finishCurrentTask(TYPE);
    }
  }
}
