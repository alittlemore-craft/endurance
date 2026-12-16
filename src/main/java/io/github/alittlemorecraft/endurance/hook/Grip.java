package io.github.alittlemorecraft.endurance.hook;

import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

enum Grip implements StringRepresentable {
  STANDARD,
  SOFT,
  STABILIZING;

  private static final DeferredRegister.DataComponents COMPONENTS =
      DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, "endurance");
  private static final DeferredHolder<DataComponentType<?>, DataComponentType<Grip>> TYPE =
      COMPONENTS.registerComponentType(
          "grip", builder -> builder.persistent(StringRepresentable.fromEnum(Grip::values)));

  static void register(IEventBus bus) {
    COMPONENTS.register(bus);
    GripRefit.register(bus);
  }

  @Override
  public String getSerializedName() {
    return name().toLowerCase(Locale.ROOT);
  }

  static Grip of(ItemStack hook) {
    return hook.getOrDefault(TYPE.get(), STANDARD);
  }

  ItemStack fit(ItemStack hook) {
    ItemStack result = hook.copyWithCount(1);
    if (this == STANDARD) result.remove(TYPE.get());
    else result.set(TYPE.get(), this);
    return result;
  }

  Component description() {
    return Component.translatable("item.endurance.grip." + getSerializedName())
        .withStyle(ChatFormatting.GRAY);
  }

  static final class Handle extends Item {
    final Grip grip;

    Handle(Properties properties, Grip grip) {
      super(properties);
      this.grip = grip;
    }

    @Override
    public void appendHoverText(
        ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
      lines.add(grip.description());
      lines.add(Component.translatable("item.endurance.grip.refit").withStyle(ChatFormatting.GRAY));
      lines.add(
          Component.translatable("item.endurance.grip.replace").withStyle(ChatFormatting.GRAY));
    }
  }
}
