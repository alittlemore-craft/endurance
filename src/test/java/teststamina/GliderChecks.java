package teststamina;

import com.mojang.logging.LogUtils;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.network.connection.ConnectionType;

public final class GliderChecks {
  private GliderChecks() {}

  public static void verify(ServerLevel level) {
    var registry = level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
    var layers =
        new BannerPatternLayers.Builder()
            .add(registry.getOrThrow(BannerPatterns.STRIPE_TOP), DyeColor.ORANGE)
            .add(registry.getOrThrow(BannerPatterns.STRIPE_DOWNLEFT), DyeColor.RED)
            .add(registry.getOrThrow(BannerPatterns.CIRCLE_MIDDLE), DyeColor.WHITE)
            .add(registry.getOrThrow(BannerPatterns.SQUARE_TOP_LEFT), DyeColor.GREEN)
            .add(registry.getOrThrow(BannerPatterns.RHOMBUS_MIDDLE), DyeColor.YELLOW)
            .add(registry.getOrThrow(BannerPatterns.BORDER), DyeColor.BLACK)
            .build();
    var banner = new ItemStack(Items.BLUE_BANNER);
    banner.set(DataComponents.BANNER_PATTERNS, layers);
    var leather = new ItemStack(Items.LEATHER);
    var stick = new ItemStack(Items.STICK);
    var empty = ItemStack.EMPTY;
    var grid =
        CraftingInput.of(
            3, 3, List.of(empty, leather, empty, stick, leather, stick, stick, empty, stick));
    var base =
        level
            .getRecipeManager()
            .getRecipeFor(RecipeType.CRAFTING, grid, level)
            .orElseThrow()
            .value()
            .assemble(grid, level.registryAccess());
    base.set(DataComponents.CUSTOM_NAME, Component.literal("Flight check"));
    base.set(DataComponents.DYED_COLOR, new DyedItemColor(0x337722, true));
    for (var tier : List.of("basic_glider", "woven_glider", "reinforced_glider")) {
      require(base.is(item(tier).getItem()), "Tier " + tier);
      var before = base.copy();
      var input = CraftingInput.of(2, 2, List.of(banner, empty, empty, base));
      var recipe =
          level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow();
      var id = ResourceLocation.parse("endurance:decorate_" + tier);
      require(
          id.equals(recipe.id())
              && !recipe.value().isSpecial()
              && recipe.value().getIngredients().size() == 2,
          "Discoverable recipe " + tier);
      var award = level.getServer().getAdvancements().get(id.withPrefix("recipes/equipment/"));
      require(
          award != null && award.value().rewards().recipes().contains(id),
          "Recipe advancement " + tier);
      require(
          recipe.value().getRemainingItems(input).stream().allMatch(ItemStack::isEmpty),
          "Banner and glider consumed");
      require(
          !recipe.value().matches(CraftingInput.of(3, 1, List.of(base, banner, banner)), level)
              && !recipe.value().matches(CraftingInput.of(2, 1, List.of(base, base)), level)
              && !recipe
                  .value()
                  .matches(CraftingInput.of(3, 1, List.of(base, banner, stick)), level),
          "Extra ingredient");
      var result = recipe.value().assemble(input, level.registryAccess());
      require(ItemStack.matches(before, base), "Untouched input");
      var expected = before.copy();
      expected.set(DataComponents.BANNER_PATTERNS, layers);
      expected.set(
          DataComponents.DYED_COLOR,
          new DyedItemColor(DyeColor.BLUE.getTextureDiffuseColor() & 0xFFFFFF, true));
      require(ItemStack.matches(expected, result), "Name, background and all six layers " + tier);
      var buffer =
          new RegistryFriendlyByteBuf(
              Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE);
      try {
        RecipeHolder.STREAM_CODEC.encode(buffer, recipe);
        var roundTrip = RecipeHolder.STREAM_CODEC.decode(buffer);
        require(
            roundTrip.value() instanceof CraftingRecipe decoded
                && decoded.matches(input, level)
                && ItemStack.matches(result, decoded.assemble(input, level.registryAccess())),
            "Recipe network");
        ItemStack.STREAM_CODEC.encode(buffer, result);
        require(ItemStack.matches(result, ItemStack.STREAM_CODEC.decode(buffer)), "Stack network");
      } finally {
        buffer.release();
      }
      var redye = CraftingInput.of(2, 1, List.of(result, new ItemStack(Items.RED_DYE)));
      var mixed =
          level
              .getRecipeManager()
              .getRecipeFor(RecipeType.CRAFTING, redye, level)
              .orElseThrow()
              .value()
              .assemble(redye, level.registryAccess());
      require(
          layers.equals(mixed.get(DataComponents.BANNER_PATTERNS))
              && mixed.has(DataComponents.DYED_COLOR)
              && !result
                  .get(DataComponents.DYED_COLOR)
                  .equals(mixed.get(DataComponents.DYED_COLOR)),
          "Mix leaves design");
      var stored =
          ItemStack.parse(level.registryAccess(), mixed.save(level.registryAccess())).orElseThrow();
      require(ItemStack.matches(mixed, stored), "NBT storage");
      var plainInput = CraftingInput.of(2, 1, List.of(stored, new ItemStack(Items.WHITE_BANNER)));
      require(recipe.value().matches(plainInput, level), "Reverse order");
      var plain = recipe.value().assemble(plainInput, level.registryAccess());
      expected.remove(DataComponents.BANNER_PATTERNS);
      expected.set(
          DataComponents.DYED_COLOR,
          new DyedItemColor(DyeColor.WHITE.getTextureDiffuseColor() & 0xFFFFFF, true));
      require(ItemStack.matches(expected, plain), "Plain banner replaces design");
      wash(level, stored.copy(), 3);
      wash(level, plain.copy(), 1);
      if (tier.equals("reinforced_glider")) break;
      String next = tier.equals("basic_glider") ? "woven_glider" : "reinforced_glider";
      var iron =
          BuiltInRegistries.ITEM
              .getOptional(ResourceLocation.parse("aeroscapes_reimagine:forged_iron"))
              .orElse(Items.IRON_INGOT);
      var smith =
          new SmithingRecipeInput(
              item(next + "_canopy"),
              stored,
              next.equals("woven_glider") ? stick : new ItemStack(iron));
      base =
          level
              .getRecipeManager()
              .getRecipeFor(RecipeType.SMITHING, smith, level)
              .orElseThrow()
              .value()
              .assemble(smith, level.registryAccess());
      require(
          ItemStack.matches(stored.transmuteCopy(item(next).getItem()), base),
          "Smithing components " + next);
    }
    LogUtils.getLogger()
        .info(
            "Endurance glider decoration check passed: three tiers, six ordered layers, dye, plain"
                + " replacement, smithing, storage, network, cauldrons");
  }

  private static void wash(ServerLevel level, ItemStack stack, int water) {
    var player = FakePlayerFactory.getMinecraft(level);
    var hand = InteractionHand.MAIN_HAND;
    var saved = player.getItemInHand(hand);
    var pos = new BlockPos(2, level.getMaxBuildHeight() - 5, 2);
    var state = level.getBlockState(pos);
    require(state.isAir(), "Disposable cauldron fixture requires empty space");
    var clean = stack.copy();
    clean.remove(DataComponents.DYED_COLOR);
    clean.remove(DataComponents.BANNER_PATTERNS);
    var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
    try {
      player.setItemInHand(hand, stack);
      level.setBlockAndUpdate(
          pos,
          Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, water));
      var action = level.getBlockState(pos).useItemOn(stack, level, player, hand, hit);
      require(
          action.consumesAction() && ItemStack.matches(clean, player.getItemInHand(hand)),
          "Complete wash");
      var after = level.getBlockState(pos);
      require(
          water == 1
              ? after.is(Blocks.CAULDRON)
              : after.is(Blocks.WATER_CAULDRON)
                  && after.getValue(LayeredCauldronBlock.LEVEL) == water - 1,
          "Water consumption");
      if (water > 1) {
        require(
            !after.useItemOn(player.getItemInHand(hand), level, player, hand, hit).consumesAction()
                && after.equals(level.getBlockState(pos))
                && ItemStack.matches(clean, player.getItemInHand(hand)),
            "No cost when clean");
      }
    } finally {
      level.setBlockAndUpdate(pos, state);
      player.setItemInHand(hand, saved);
    }
  }

  private static ItemStack item(String path) {
    return new ItemStack(
        BuiltInRegistries.ITEM
            .getOptional(ResourceLocation.parse("endurance:" + path))
            .orElseThrow());
  }

  private static void require(boolean value, String message) {
    if (!value) throw new IllegalStateException("Glider: " + message);
  }
}
