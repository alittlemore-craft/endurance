package io.github.alittlemorecraft.endurance.rope;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

class ClimbingGear extends Item {
  static final ResourceLocation WRENCH = ResourceLocation.fromNamespaceAndPath("create", "wrench");
  private static final String WEAR = "endurance_wear";
  private final String name;

  ClimbingGear(Properties props, String name) {
    super(props);
    this.name = name;
  }

  static Item tether(Properties props) {
    return ModList.get().isLoaded("curios")
        ? new ClimbingGear(props, "safety_tether")
        : new ChestTether(props);
  }

  static ItemStack worn(Player p) {
    ItemStack gear =
        ModList.get().isLoaded("curios")
            ? CuriosTether.equipped(p)
            : p.getItemBySlot(EquipmentSlot.CHEST);
    return gear.is(RopeItems.TETHER.get()) || gear.is(RopeItems.REINFORCED_TETHER.get())
        ? gear
        : ItemStack.EMPTY;
  }

  static boolean wrench(ItemStack stack) {
    return !stack.isEmpty() && WRENCH.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
  }

  static boolean ridingTool(ItemStack stack) {
    return stack.is(RopeItems.TROLLEY.get())
        || stack.is(RopeItems.REINFORCED_TROLLEY.get())
        || wrench(stack);
  }

  static boolean retained(Player player, ItemStack stack) {
    if (stack == null || stack.isEmpty()) return false;
    return player.getOffhandItem() == stack
        || player.getInventory().items.stream().anyMatch(s -> s == stack);
  }

  static boolean wear(ServerPlayer p, ItemStack stack, double amount) {
    if (stack.isEmpty()) return false;
    if (p.isCreative() || amount <= 0) return true;
    var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
    double accumulated = data.copyTag().getDouble(WEAR) + amount;
    int damage = (int) Math.floor(accumulated + 1.e-9);
    CustomData.update(
        DataComponents.CUSTOM_DATA,
        stack,
        tag -> tag.putDouble(WEAR, Math.max(0, accumulated - damage)));
    if (damage > 0)
      stack.hurtAndBreak(
          damage,
          p.serverLevel(),
          p,
          ignored ->
              p.level()
                  .playSound(
                      null, p.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 1, 1));
    return !stack.isEmpty();
  }

  @Override
  public int getEnchantmentValue(ItemStack stack) {
    return stack.isDamageableItem() ? 10 : 0;
  }

  @Override
  public void appendHoverText(
      ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
    RopeItems.hint(lines, name, "key.use", "key.attack");
    if (name.equals("zipline_trolley") || name.equals("safety_tether"))
      RopeItems.hint(lines, "detach", "key.use", "key.jump");
    if (name.equals("stopper_ring"))
      RopeItems.hint(lines, "pass", "key.endurance.reel_in", "key.endurance.reel_out", "key.use");
  }

  private static final class ChestTether extends ClimbingGear implements Equipable {
    ChestTether(Properties props) {
      super(props, "safety_tether");
    }

    @Override
    public EquipmentSlot getEquipmentSlot() {
      return EquipmentSlot.CHEST;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
      return swapWithEquipmentSlot(this, level, p, hand);
    }
  }
}
