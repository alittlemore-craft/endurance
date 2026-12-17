package io.github.alittlemorecraft.endurance.movement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.alittlemorecraft.endurance.EnduranceMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemConditionType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = EnduranceMod.MOD_ID)
public final class StaminaProgression {
  static final int BONUS = 250;
  private static final ResourceLocation VITALITY = StaminaReserve.id("vitality");
  // Only the rank survives death. The ordinary reserve keeps its existing respawn rules.
  private static final AttachmentType<Integer> LEVEL =
      AttachmentType.builder(() -> 0).serialize(Codec.intRange(0, 2)).copyOnDeath().build();

  private StaminaProgression() {}

  @SubscribeEvent
  public static void register(RegisterEvent event) {
    event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, VITALITY, () -> LEVEL);
    event.register(
        Registries.LOOT_CONDITION_TYPE,
        StaminaReserve.id("progression_enabled"),
        () -> Enabled.TYPE);
  }

  @SubscribeEvent
  public static void join(EntityJoinLevelEvent event) {
    if (event.getEntity() instanceof ServerPlayer player && player.hasData(LEVEL)) {
      apply(player, player.getData(LEVEL));
    }
  }

  static boolean upgrade(ServerPlayer player, int level) {
    if (!StaminaConfig.progressionEnabled() || level != player.getData(LEVEL) + 1) return false;
    player.setData(LEVEL, level);
    apply(player, level);
    StaminaReserve.get(player).observeChanges();
    return true;
  }

  private static void apply(ServerPlayer player, int level) {
    var capacity = player.getAttribute(StaminaReserve.MAX_STAMINA);
    if (capacity == null) return;
    if (level == 0 || !StaminaConfig.progressionEnabled()) {
      capacity.removeModifier(VITALITY);
    } else {
      capacity.addOrUpdateTransientModifier(
          new AttributeModifier(VITALITY, level * BONUS, AttributeModifier.Operation.ADD_VALUE));
    }
  }

  private enum Enabled implements LootItemCondition {
    INSTANCE;

    private static final LootItemConditionType TYPE =
        new LootItemConditionType(MapCodec.unit(INSTANCE));

    @Override
    public LootItemConditionType getType() {
      return TYPE;
    }

    @Override
    public boolean test(LootContext context) {
      return StaminaConfig.acquisitionEnabled();
    }
  }
}
