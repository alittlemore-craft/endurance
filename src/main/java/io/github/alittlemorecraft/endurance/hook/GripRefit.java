package io.github.alittlemorecraft.endurance.hook;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

final class GripRefit implements SmithingRecipe {
  private static final GripRefit INSTANCE = new GripRefit();
  private static final RecipeSerializer<GripRefit> SERIALIZER =
      new RecipeSerializer<>() {
        public MapCodec<GripRefit> codec() {
          return MapCodec.unit(INSTANCE);
        }

        public StreamCodec<RegistryFriendlyByteBuf, GripRefit> streamCodec() {
          return StreamCodec.unit(INSTANCE);
        }
      };

  static void register(IEventBus bus) {
    var serializers = DeferredRegister.create(Registries.RECIPE_SERIALIZER, "endurance");
    serializers.register("refit_grip", () -> SERIALIZER);
    serializers.register(bus);
  }

  @Override
  public boolean isTemplateIngredient(ItemStack stack) {
    return stack.isEmpty();
  }

  @Override
  public boolean isBaseIngredient(ItemStack stack) {
    return stack.getItem() instanceof HookItem;
  }

  @Override
  public boolean isAdditionIngredient(ItemStack stack) {
    return stack.getItem() instanceof Grip.Handle;
  }

  @Override
  public boolean matches(SmithingRecipeInput input, Level level) {
    return input.template().isEmpty()
        && isBaseIngredient(input.base())
        && input.addition().getItem() instanceof Grip.Handle handle
        && handle.grip != Grip.of(input.base());
  }

  @Override
  public ItemStack assemble(SmithingRecipeInput input, HolderLookup.Provider registries) {
    return ((Grip.Handle) input.addition().getItem()).grip.fit(input.base());
  }

  @Override
  public boolean isIncomplete() {
    return false;
  }

  @Override
  public boolean isSpecial() {
    return true;
  }

  @Override
  public ItemStack getResultItem(HolderLookup.Provider registries) {
    return ItemStack.EMPTY;
  }

  @Override
  public RecipeSerializer<?> getSerializer() {
    return SERIALIZER;
  }
}
