package io.github.alittlemorecraft.endurance.hook;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.Level;

public final class HookItem extends Item {
  private static final ResourceKey<Enchantment> LONG_REACH = enchantment("long_reach");
  private static final ResourceKey<Enchantment> AGILITY = enchantment("agility");
  private static final ResourceKey<Enchantment> GENTLE_TOUCH = enchantment("gentle_touch");
  public static final float REEL_IN = 0.115F;
  public static final float REEL_OUT = 0.1725F;

  private final HookItems.Material material;

  HookItem(Properties properties, HookItems.Material material) {
    super(properties);
    this.material = material;
  }

  @Override
  public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
    ItemStack stack = player.getItemInHand(hand);
    if (player instanceof ServerPlayer serverPlayer) Hooks.use(serverPlayer, hand);
    return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
  }

  @Override
  public int getEnchantmentValue(ItemStack stack) {
    return material.enchantability;
  }

  @Override
  public boolean isValidRepairItem(ItemStack stack, ItemStack ingredient) {
    return ingredient.is(material.repairMaterial);
  }

  @Override
  public void appendHoverText(
      ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
    int range = range(stack, context.registries());
    tooltip.add(
        Component.translatable("item.endurance.hook.range", range).withStyle(ChatFormatting.GRAY));
    tooltip.add(Component.translatable("item.endurance.hook.use").withStyle(ChatFormatting.GRAY));
    tooltip.add(
        Component.translatable(
                "item.endurance.hook.reel",
                Component.keybind("key.endurance.reel_in"),
                Component.keybind("key.endurance.reel_out"))
            .withStyle(ChatFormatting.GRAY));
  }

  public float range(ItemStack stack, Level level) {
    return range(stack, level.registryAccess());
  }

  private int range(ItemStack stack, HolderLookup.Provider registries) {
    return material.range + (int) (3.5 * enchantmentLevel(stack, registries, LONG_REACH));
  }

  public float reelSpeed(ItemStack stack, Level level) {
    return REEL_IN + 0.041F * agilityLevel(stack, level);
  }

  public int agilityLevel(ItemStack stack, Level level) {
    return enchantmentLevel(stack, level.registryAccess(), AGILITY);
  }

  public float gentleTouch(ItemStack stack, Level level) {
    return enchantmentLevel(stack, level.registryAccess(), GENTLE_TOUCH);
  }

  HookItems.Material material() {
    return material;
  }

  private static int enchantmentLevel(
      ItemStack stack, HolderLookup.Provider registries, ResourceKey<Enchantment> enchantment) {
    if (registries == null) return 0;
    return registries
        .lookup(Registries.ENCHANTMENT)
        .flatMap(registry -> registry.get(enchantment))
        .map(stack::getEnchantmentLevel)
        .orElse(0);
  }

  private static ResourceKey<Enchantment> enchantment(String name) {
    return ResourceKey.create(
        Registries.ENCHANTMENT, ResourceLocation.fromNamespaceAndPath("endurance", name));
  }
}
