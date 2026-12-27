package io.github.alittlemorecraft.endurance.movement;

import io.github.alittlemorecraft.endurance.EnduranceMod;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = EnduranceMod.MOD_ID)
public final class StaminaElixirs {
  private static final String TOOLTIP = "endurance.stamina.elixir.";
  private static final DeferredHolder<Item, Item> ENERGIZING_MIXTURE = item("energizing_mixture");
  private static final DeferredHolder<Item, Item> ENDURING_MIXTURE = item("enduring_mixture");
  private static final DeferredHolder<Item, Item> HEARTROOT = item("heartroot");
  private static final DeferredHolder<Item, Item> EMBERHEART = item("emberheart");
  private static final DeferredHolder<MobEffect, MobEffect> EFFICIENCY_EFFECT =
      DeferredHolder.create(Registries.MOB_EFFECT, StaminaReserve.id("stamina_efficiency"));

  private StaminaElixirs() {}

  @SubscribeEvent
  public static void registerContent(RegisterEvent event) {
    event.register(
        Registries.ITEM,
        helper -> {
          helper.register(ENERGIZING_MIXTURE.getId(), new Item(bottle()));
          helper.register(ENDURING_MIXTURE.getId(), new Item(bottle()));
          helper.register(HEARTROOT.getId(), new BrewingFind(Formula.ENDURING_2));
          helper.register(EMBERHEART.getId(), new BrewingFind(Formula.ENDURING_3));
          for (var formula : Formula.values()) {
            helper.register(formula.item.getId(), new Elixir(bottle(), formula));
          }
        });
    event.register(Registries.MOB_EFFECT, EFFICIENCY_EFFECT.getId(), EfficiencyEffect::new);
  }

  @SubscribeEvent
  public static void creativeContents(BuildCreativeModeTabContentsEvent event) {
    if (event.getTabKey().equals(CreativeModeTabs.INGREDIENTS)) {
      event.accept(HEARTROOT.get());
      event.accept(EMBERHEART.get());
    }
    if (!event.getTabKey().equals(CreativeModeTabs.FOOD_AND_DRINKS)) return;
    event.accept(ENERGIZING_MIXTURE.get());
    event.accept(ENDURING_MIXTURE.get());
    for (var formula : Formula.values()) event.accept(formula.item.get());
  }

  @SubscribeEvent
  public static void registerBrewing(RegisterBrewingRecipesEvent event) {
    var water =
        DataComponentIngredient.of(
            false, DataComponents.POTION_CONTENTS, new PotionContents(Potions.WATER), Items.POTION);
    var builder = event.getBuilder();
    var carrot = Ingredient.of(Items.CARROT);
    var goldenCarrot = Ingredient.of(Items.GOLDEN_CARROT);
    var glowstone = Ingredient.of(Items.GLOWSTONE_DUST);
    builder.addRecipe(water, carrot, Formula.ENERGIZING_2.result());
    builder.addRecipe(
        Formula.ENERGIZING_2.ingredient(),
        Ingredient.of(Items.REDSTONE),
        Formula.EFFICIENCY.result());
    builder.addRecipe(Formula.ENERGIZING_2.ingredient(), glowstone, Formula.ENERGIZING_3.result());
    builder.addRecipe(Formula.ENERGIZING_2.ingredient(), goldenCarrot, Formula.ENDURING_2.result());
    builder.addRecipe(Formula.ENERGIZING_3.ingredient(), goldenCarrot, Formula.ENDURING_3.result());
    builder.addRecipe(Formula.ENDURING_2.ingredient(), glowstone, Formula.ENDURING_3.result());
    if (StaminaBrewingSync.acquisitionEnabled()) {
      builder.addRecipe(
          Formula.ENDURING_2.ingredient(),
          Ingredient.of(HEARTROOT.get()),
          Formula.VITALITY_1.result());
      builder.addRecipe(
          Formula.ENDURING_3.ingredient(),
          Ingredient.of(EMBERHEART.get()),
          Formula.VITALITY_2.result());
    }
  }

  private static Item.Properties bottle() {
    return new Item.Properties().stacksTo(1).craftRemainder(Items.GLASS_BOTTLE);
  }

  private static DeferredHolder<Item, Item> item(String name) {
    return DeferredHolder.create(Registries.ITEM, StaminaReserve.id(name));
  }

  private static final class BrewingFind extends Item {
    private final Formula base;

    BrewingFind(Formula base) {
      super(new Item.Properties());
      this.base = base;
    }

    @Override
    public void appendHoverText(
        ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
      var level = context.level();
      if (level != null && level.potionBrewing().hasMix(base.result(), stack)) {
        tooltip.add(Component.translatable(TOOLTIP + "brew", base.item.get().getDescription()));
      }
    }
  }

  private enum Formula {
    ENERGIZING_1("energizing_elixir_1", 1000, 0, -1, 0),
    ENERGIZING_2("energizing_elixir_2", 2000, 0, 0, 1200),
    ENERGIZING_3("energizing_elixir_3", 3000, 0, 1, 2400),
    EFFICIENCY("efficiency_elixir", 0, 0, 0, 3600),
    ENDURING_1("enduring_elixir_1", 0, 500, -1, 0),
    ENDURING_2("enduring_elixir_2", 0, 1000, -1, 0),
    ENDURING_3("enduring_elixir_3", 0, 2000, -1, 0),
    VITALITY_1("vitality_elixir_1", 1),
    VITALITY_2("vitality_elixir_2", 2);

    private final DeferredHolder<Item, Item> item;
    private final int restore;
    private final int extra;
    private final int efficiencyLevel;
    private final int efficiencyTicks;
    private final int level;

    Formula(String id, int restore, int extra, int efficiencyLevel, int efficiencyTicks) {
      this(id, restore, extra, efficiencyLevel, efficiencyTicks, 0);
    }

    Formula(String id, int level) {
      this(id, 0, 0, -1, 0, level);
    }

    Formula(
        String id, int restore, int extra, int efficiencyLevel, int efficiencyTicks, int level) {
      item = item(id);
      this.restore = restore;
      this.extra = extra;
      this.efficiencyLevel = efficiencyLevel;
      this.efficiencyTicks = efficiencyTicks;
      this.level = level;
    }

    private ItemStack result() {
      return new ItemStack(item.get());
    }

    private Ingredient ingredient() {
      return Ingredient.of(item.get());
    }
  }

  private static final class Elixir extends Item {
    private final Formula formula;

    private Elixir(Properties properties, Formula formula) {
      super(properties);
      this.formula = formula;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(
        Level level, Player player, InteractionHand hand) {
      var stack = player.getItemInHand(hand);
      if (!StaminaReserve.get(player).isEnabled()) return InteractionResultHolder.fail(stack);
      player.startUsingItem(hand);
      return InteractionResultHolder.consume(stack);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
      return UseAnim.DRINK;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity user) {
      return 12;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
      if (!(user instanceof ServerPlayer player)) return stack;
      var reserve = StaminaReserve.get(player);
      if (!reserve.isEnabled() || !player.isAlive() || player.isSpectator()) return stack;
      if (formula.level > 0 && !StaminaProgression.upgrade(player, formula.level)) {
        String reason = StaminaConfig.progressionEnabled() ? "order" : "disabled";
        player.displayClientMessage(Component.translatable(TOOLTIP + reason), true);
        return stack;
      }
      if (formula.restore > 0) StaminaApi.restore(player, formula.restore);
      if (formula.extra > 0) StaminaApi.grantTemporary(player, formula.extra);
      if (formula.efficiencyTicks > 0) {
        player.addEffect(
            new MobEffectInstance(
                EFFICIENCY_EFFECT, formula.efficiencyTicks, formula.efficiencyLevel));
      }
      player.awardStat(Stats.ITEM_USED.get(this));
      player.gameEvent(GameEvent.DRINK);
      if (player.hasInfiniteMaterials()) return stack;
      stack.shrink(1);
      var bottle = new ItemStack(Items.GLASS_BOTTLE);
      if (stack.isEmpty()) return bottle;
      if (!player.getInventory().add(bottle)) player.drop(bottle, false);
      return stack;
    }

    @Override
    public void appendHoverText(
        ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
      if (formula.restore > 0)
        tooltip.add(Component.translatable(TOOLTIP + "restore", formula.restore));
      if (formula.extra > 0) tooltip.add(Component.translatable(TOOLTIP + "extra", formula.extra));
      if (formula.level > 0) {
        tooltip.add(Component.translatable(TOOLTIP + "capacity", StaminaProgression.BONUS));
        tooltip.add(Component.translatable(TOOLTIP + "order"));
      }
      if (formula.efficiencyTicks > 0)
        tooltip.add(
            Component.translatable(
                TOOLTIP + "efficiency", formula.efficiencyLevel + 1, formula.efficiencyTicks / 20));
    }
  }

  @EventBusSubscriber(modid = EnduranceMod.MOD_ID, value = Dist.CLIENT)
  public static final class BottleTint {
    private BottleTint() {}

    @SubscribeEvent
    public static void colors(RegisterColorHandlersEvent.Item event) {
      event.register(
          (stack, layer) -> layer == 0 ? 0xff000000 | EFFICIENCY_EFFECT.value().getColor() : -1,
          Formula.EFFICIENCY.item.get());
    }
  }

  private static final class EfficiencyEffect extends MobEffect {
    private EfficiencyEffect() {
      super(MobEffectCategory.BENEFICIAL, 0x86D977);
      addAttributeModifier(
          StaminaReserve.EFFICIENCY,
          StaminaReserve.id("stamina_efficiency"),
          0.5,
          AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
    }
  }
}
