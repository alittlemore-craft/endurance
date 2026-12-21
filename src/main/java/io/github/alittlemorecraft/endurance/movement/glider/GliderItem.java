package io.github.alittlemorecraft.endurance.movement.glider;

import java.util.List;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

public class GliderItem extends Item {
  final ResourceLocation canopy;
  final float steering;
  final double sink;
  final int undyedColor;
  private final boolean lift;

  /** The canopy is an additional standalone model, e.g. mymod:item/sail_open. */
  public GliderItem(
      Properties properties,
      ResourceLocation canopy,
      float steering,
      double sink,
      int undyedColor,
      boolean lift) {
    super(properties.stacksTo(1));
    if (!Float.isFinite(steering) || steering <= 0 || !Double.isFinite(sink) || sink <= 0)
      throw new IllegalArgumentException("Invalid glider properties");
    this.canopy = Objects.requireNonNull(canopy);
    this.steering = steering;
    this.sink = sink;
    this.undyedColor = undyedColor;
    this.lift = lift;
  }

  /**
   * Normal flight speed in blocks per tick. Keep this deterministic on both sides. Updraft ranges
   * from zero (still air) to one. Positive values climb.
   */
  public double verticalSpeed(double updraft) {
    if (lift) return -sink + updraft * 0.30;
    double minimumSink = Math.min(0.02, sink);
    return -Math.max(minimumSink, sink - updraft * 0.15);
  }

  static GliderItem[] registered() {
    return BuiltInRegistries.ITEM.stream()
        .filter(GliderItem.class::isInstance)
        .map(GliderItem.class::cast)
        .toArray(GliderItem[]::new);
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
                "endurance.glider.hint.descend", Component.keybind("key.endurance.glider_descent"))
            .withStyle(ChatFormatting.GRAY));
    lines.add(
        Component.translatable(
                lift ? "endurance.glider.hint.draft_lift" : "endurance.glider.hint.draft_basic")
            .withStyle(ChatFormatting.GRAY));
    lines.add(
        Component.translatable("endurance.glider.hint.exhaustion").withStyle(ChatFormatting.GRAY));
    if (GliderTiers.builtIn(this)) {
      lines.add(
          Component.translatable("endurance.glider.hint.banner").withStyle(ChatFormatting.GRAY));
      if (GliderDecoration.decorated(stack)) {
        lines.add(
            Component.translatable("endurance.glider.hint.wash").withStyle(ChatFormatting.GRAY));
      }
    }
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
