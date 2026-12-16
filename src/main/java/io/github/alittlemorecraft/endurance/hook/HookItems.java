package io.github.alittlemorecraft.endurance.hook;

import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class HookItems {
  private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("endurance");

  static {
    for (Grip grip : Grip.values()) {
      String prefix = grip == Grip.STANDARD ? "" : grip.getSerializedName() + "_";
      ITEMS.registerItem(
          prefix + "grappling_hook_handle", properties -> new Grip.Handle(properties, grip));
    }
    for (Material material : Material.values()) registerMaterial(material);
  }

  private HookItems() {}

  public static void register(IEventBus modBus) {
    Grip.register(modBus);
    ITEMS.register(modBus);
    modBus.addListener(HookItems::addCreativeItems);
  }

  private static void addCreativeItems(BuildCreativeModeTabContentsEvent event) {
    if (event.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) {
      ITEMS.getEntries().forEach(holder -> event.accept(holder.get()));
    }
  }

  public static List<HookItem> hooks() {
    return BuiltInRegistries.ITEM.stream()
        .filter(HookItem.class::isInstance)
        .map(HookItem.class::cast)
        .toList();
  }

  public static ItemStack head(ItemStack stack) {
    return stack.getItem() instanceof HookItem hook ? new ItemStack(hook.head()) : ItemStack.EMPTY;
  }

  private static void registerMaterial(Material material) {
    Item.Properties hookProperties = new Item.Properties().durability(material.durability);
    Item.Properties headProperties = new Item.Properties();
    if (material.fireResistant) {
      hookProperties.fireResistant();
      headProperties.fireResistant();
    }
    var head = ITEMS.registerSimpleItem(material.id + "_hook_head", headProperties);
    ITEMS.registerItem(
        material.id + "_grappling_hook",
        properties ->
            new HookItem(
                properties,
                head,
                material.range,
                material.enchantability,
                stack -> stack.is(material.repairMaterial)),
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
