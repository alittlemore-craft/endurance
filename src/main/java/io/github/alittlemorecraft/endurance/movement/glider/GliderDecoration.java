package io.github.alittlemorecraft.endurance.movement.glider;

import com.mojang.serialization.MapCodec;
import io.github.alittlemorecraft.endurance.EnduranceMod;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.cauldron.CauldronInteraction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.BannerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

final class GliderDecoration extends ShapelessRecipe {
  private static final RecipeSerializer<GliderDecoration> SERIALIZER =
      new RecipeSerializer<>() {
        @Override
        public MapCodec<GliderDecoration> codec() {
          return BuiltInRegistries.ITEM
              .byNameCodec()
              .fieldOf("glider")
              .xmap(GliderDecoration::new, recipe -> recipe.glider);
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, GliderDecoration> streamCodec() {
          return ByteBufCodecs.registry(Registries.ITEM)
              .map(GliderDecoration::new, recipe -> recipe.glider);
        }
      };

  private final Item glider;

  private GliderDecoration(Item glider) {
    super(
        "",
        CraftingBookCategory.EQUIPMENT,
        new ItemStack(glider),
        NonNullList.of(Ingredient.EMPTY, Ingredient.of(glider), Ingredient.of(ItemTags.BANNERS)));
    if (!(glider instanceof GliderItem)) throw new IllegalArgumentException("Expected a glider");
    this.glider = glider;
  }

  static void register(IEventBus bus) {
    var serializers = DeferredRegister.create(Registries.RECIPE_SERIALIZER, EnduranceMod.MOD_ID);
    serializers.register("decorate_glider", () -> SERIALIZER);
    serializers.register(bus);
    bus.addListener(GliderDecoration::registerWashing);
  }

  private static void registerWashing(FMLCommonSetupEvent event) {
    event.enqueueWork(
        () -> {
          CauldronInteraction wash =
              (state, level, pos, player, hand, stack) -> {
                if (!decorated(stack))
                  return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
                if (!level.isClientSide()) {
                  stack.remove(DataComponents.DYED_COLOR);
                  stack.remove(DataComponents.BANNER_PATTERNS);
                  LayeredCauldronBlock.lowerFillLevel(state, level, pos);
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide());
              };
          for (var item : List.of(GliderTiers.BASIC, GliderTiers.WOVEN, GliderTiers.REINFORCED)) {
            CauldronInteraction.WATER.map().put(item.get(), wash);
          }
        });
  }

  static boolean decorated(ItemStack stack) {
    return stack.has(DataComponents.DYED_COLOR)
        || !stack
            .getOrDefault(DataComponents.BANNER_PATTERNS, BannerPatternLayers.EMPTY)
            .layers()
            .isEmpty();
  }

  @Override
  public boolean matches(CraftingInput input, Level level) {
    return input.ingredientCount() == 2
        && input.items().stream().anyMatch(item -> item.is(glider))
        && input.items().stream()
            .anyMatch(item -> item.getItem() instanceof BannerItem && item.is(ItemTags.BANNERS));
  }

  @Override
  public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
    ItemStack base = ItemStack.EMPTY;
    ItemStack banner = ItemStack.EMPTY;
    for (var stack : input.items()) {
      if (stack.is(glider)) base = stack;
      else if (stack.getItem() instanceof BannerItem) banner = stack;
    }
    if (base.isEmpty() || !(banner.getItem() instanceof BannerItem item)) return ItemStack.EMPTY;
    var result = base.copyWithCount(1);
    result.set(
        DataComponents.DYED_COLOR,
        new DyedItemColor(item.getColor().getTextureDiffuseColor() & 0xFFFFFF, true));
    var layers = banner.getOrDefault(DataComponents.BANNER_PATTERNS, BannerPatternLayers.EMPTY);
    if (layers.layers().isEmpty()) result.remove(DataComponents.BANNER_PATTERNS);
    else result.set(DataComponents.BANNER_PATTERNS, layers);
    return result;
  }

  @Override
  public RecipeSerializer<?> getSerializer() {
    return SERIALIZER;
  }
}
