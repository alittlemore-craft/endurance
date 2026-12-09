package io.github.alittlemorecraft.endurance.hook;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class HookItems {
  private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("endurance");
  private static final Map<Material, DeferredItem<Item>> HEADS = new EnumMap<>(Material.class);
  private static final List<DeferredItem<HookItem>> HOOKS;

  static {
    ITEMS.registerSimpleItem("grappling_hook_handle");
    HOOKS = Arrays.stream(Material.values()).map(HookItems::registerMaterial).toList();
  }

  private HookItems() {}

  public static void register(IEventBus modBus) {
    ITEMS.register(modBus);
    modBus.addListener(HookItems::addCreativeItems);
  }

  private static void addCreativeItems(BuildCreativeModeTabContentsEvent event) {
    if (event.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) {
      ITEMS.getEntries().forEach(holder -> event.accept(holder.get()));
    }
  }

  public static List<HookItem> hooks() {
    return HOOKS.stream().map(DeferredItem::get).toList();
  }

  public static ItemStack head(ItemStack stack) {
    return stack.getItem() instanceof HookItem hook ? new ItemStack(head(hook)) : ItemStack.EMPTY;
  }

  static Item head(HookItem hook) {
    return HEADS.get(hook.material()).get();
  }

  private static DeferredItem<HookItem> registerMaterial(Material material) {
    Item.Properties hookProperties = new Item.Properties().durability(material.durability);
    Item.Properties headProperties = new Item.Properties();
    if (material.fireResistant) {
      hookProperties.fireResistant();
      headProperties.fireResistant();
    }
    HEADS.put(material, ITEMS.registerSimpleItem(material.id + "_hook_head", headProperties));
    return ITEMS.registerItem(
        material.id + "_grappling_hook",
        properties -> new HookItem(properties, material),
        hookProperties);
  }

  enum Material {
    COPPER("copper", 42, 10, 4, "ingots/copper", false),
    IRON("iron", 72, 12, 6, "ingots/iron", false),
    GOLD("gold", 24, 17, 20, "ingots/gold", false),
    DIAMOND("diamond", 156, 21, 12, "gems/diamond", false),
    NETHERITE("netherite", 384, 26, 15, "ingots/netherite", true);

    private final String id;
    private final int durability;
    private final boolean fireResistant;
    final int range;
    final int enchantability;
    final TagKey<Item> repairMaterial;

    Material(
        String id,
        int durability,
        int range,
        int enchantability,
        String repairMaterial,
        boolean fireResistant) {
      this.id = id;
      this.durability = durability;
      this.range = range;
      this.enchantability = enchantability;
      this.fireResistant = fireResistant;
      this.repairMaterial =
          ItemTags.create(ResourceLocation.fromNamespaceAndPath("c", repairMaterial));
    }
  }
}
