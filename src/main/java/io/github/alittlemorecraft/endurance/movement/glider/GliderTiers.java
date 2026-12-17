package io.github.alittlemorecraft.endurance.movement.glider;

import io.github.alittlemorecraft.endurance.EnduranceMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

public final class GliderTiers {
  private static final DeferredRegister.Items ITEMS =
      DeferredRegister.createItems(EnduranceMod.MOD_ID);
  static final DeferredItem<GliderItem> BASIC =
      ITEMS.registerItem(
          "basic_glider",
          properties ->
              new GliderItem(
                  properties, id("item/basic_glider_open"), 0.65F, 0.10, 0xFFD2A57B, false));
  static final DeferredItem<GliderItem> WOVEN =
      ITEMS.registerItem(
          "woven_glider",
          properties ->
              new GliderItem(
                  properties, id("item/woven_glider_open"), 1.0F, 0.05, 0xFFE9D6A7, true));
  static final DeferredItem<GliderItem> REINFORCED =
      ITEMS.registerItem(
          "reinforced_glider",
          properties ->
              new GliderItem(
                  properties, id("item/reinforced_glider_open"), 1.35F, 0.025, 0xFFD1E4D9, true));
  static final DeferredItem<Item> WOVEN_CANOPY = ITEMS.registerSimpleItem("woven_glider_canopy");
  static final DeferredItem<Item> REINFORCED_CANOPY =
      ITEMS.registerSimpleItem("reinforced_glider_canopy");

  private GliderTiers() {}

  public static void register(IEventBus bus) {
    ITEMS.register(bus);
    GliderDecoration.register(bus);
    bus.addListener(GliderTiers::creativeContents);
  }

  private static void creativeContents(BuildCreativeModeTabContentsEvent event) {
    if (event.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) {
      event.accept(BASIC);
      event.accept(WOVEN);
      event.accept(REINFORCED);
    } else if (event.getTabKey().equals(CreativeModeTabs.INGREDIENTS)) {
      event.accept(WOVEN_CANOPY);
      event.accept(REINFORCED_CANOPY);
    }
  }

  static boolean builtIn(Item item) {
    return item == BASIC.get() || item == WOVEN.get() || item == REINFORCED.get();
  }

  public static boolean isGlider(ItemStack stack) {
    return !stack.isEmpty() && stack.getItem() instanceof GliderItem;
  }

  static @Nullable GliderItem tier(ItemStack stack) {
    return isGlider(stack) ? (GliderItem) stack.getItem() : null;
  }

  static ResourceLocation id(String path) {
    return ResourceLocation.fromNamespaceAndPath(EnduranceMod.MOD_ID, path);
  }
}
