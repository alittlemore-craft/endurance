package io.github.alittlemorecraft.endurance.ledge;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

@EventBusSubscriber(modid = "endurance", value = Dist.CLIENT)
public final class LedgeBindings {
  private static final KeyMapping CATCH = binding("key.endurance.catch_ledge", "key.jump");
  private static final KeyMapping ASSIST =
      binding("key.endurance.assist_climb", "key.endurance.use_default");
  private static final ModConfigSpec.EnumValue<GripControls.Mode> MODE;
  private static final ModConfigSpec SPEC;

  static {
    var config = new ModConfigSpec.Builder();
    MODE =
        config
            .translation("endurance.configuration.catchMode")
            .defineEnum("catchMode", GripControls.Mode.BOTH);
    SPEC = config.build();
  }

  private LedgeBindings() {}

  public static void configure(ModContainer container) {
    container.registerConfig(ModConfig.Type.CLIENT, SPEC);
  }

  @SubscribeEvent
  public static void keys(RegisterKeyMappingsEvent event) {
    event.register(CATCH);
    event.register(ASSIST);
  }

  // An unassigned override follows the player's current key, including future rebinds.
  private static KeyMapping binding(String action, String fallback) {
    return new KeyMapping(action, InputConstants.UNKNOWN.getValue(), "key.categories.endurance") {
      @Override
      public Component getTranslatedKeyMessage() {
        return isUnbound() ? Component.translatable(fallback) : super.getTranslatedKeyMessage();
      }
    };
  }

  static GripControls.Mode mode() {
    return MODE.get();
  }

  static KeyMapping grip(Options options) {
    return CATCH.isUnbound() ? options.keyJump : CATCH;
  }

  static KeyMapping assist(Options options) {
    return ASSIST.isUnbound() ? options.keyUse : ASSIST;
  }
}
