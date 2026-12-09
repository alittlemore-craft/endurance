package io.github.alittlemorecraft.endurance.movement.glider;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

final class GliderItem extends Item {
  private final GliderTiers.Tier tier;

  GliderItem(Properties properties, GliderTiers.Tier tier) {
    super(properties.stacksTo(1));
    this.tier = tier;
  }

  GliderTiers.Tier tier() {
    return tier;
  }

  @Override
  public void appendHoverText(
      ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
    lines.add(
        Component.translatable("endurance.glider.hint.deploy").withStyle(ChatFormatting.GRAY));
    lines.add(
        Component.translatable("endurance.glider.hint.toggle", Component.keybind("key.use"))
            .withStyle(ChatFormatting.GRAY));
    lines.add(
        Component.translatable(
                tier == GliderTiers.Tier.BASIC
                    ? "endurance.glider.hint.draft_basic"
                    : "endurance.glider.hint.draft_lift")
            .withStyle(ChatFormatting.GRAY));
    lines.add(
        Component.translatable("endurance.glider.hint.exhaustion").withStyle(ChatFormatting.GRAY));
  }

  @Override
  public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
    var stack = player.getItemInHand(hand);
    return hand == InteractionHand.MAIN_HAND && GliderFlight.toggle(player)
        ? InteractionResultHolder.sidedSuccess(stack, level.isClientSide())
        : InteractionResultHolder.pass(stack);
  }

  @Override
  public InteractionResult useOn(UseOnContext context) {
    return context.getHand() == InteractionHand.MAIN_HAND
            && context.getPlayer() != null
            && GliderFlight.toggle(context.getPlayer())
        ? InteractionResult.sidedSuccess(context.getLevel().isClientSide())
        : InteractionResult.PASS;
  }
}
