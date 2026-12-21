package io.github.alittlemorecraft.endurance.rope;

import java.util.List;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class RopeItems {
  private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("endurance");
  private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("endurance");
  private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
      DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "endurance");
  static final Supplier<PitonBlock> PITON =
      BLOCKS.register(
          "iron_anchor",
          () ->
              new PitonBlock(
                  BlockBehaviour.Properties.of()
                      .noCollission()
                      .noOcclusion()
                      .dynamicShape()
                      .strength(1.2f)
                      .sound(SoundType.CHAIN)
                      .pushReaction(PushReaction.DESTROY)));
  static final Supplier<BlockEntityType<PitonBlock.Eye>> EYE =
      ENTITIES.register(
          "iron_anchor",
          () -> BlockEntityType.Builder.of(PitonBlock.Eye::new, PITON.get()).build(null));

  static final DeferredItem<Item> ROPE =
      ITEMS.registerItem(
          "climbing_rope",
          properties ->
              new Item(properties) {
                @Override
                public void appendHoverText(
                    ItemStack stack,
                    TooltipContext context,
                    List<Component> lines,
                    TooltipFlag flag) {
                  hint(lines, "tie", "key.use");
                  hint(lines, "grip", "key.use");
                  hint(lines, "climb", "key.endurance.reel_in", "key.endurance.reel_out");
                  hint(lines, "cross", "key.endurance.reel_in");
                  hint(lines, "extend", "key.use", "key.attack");
                  hint(lines, "throw", "key.attack", "key.jump");
                  hint(lines, "reel", "key.attack", "key.use");
                }
              });
  static final DeferredItem<Item> ANCHOR = fitting("iron_anchor");
  static final DeferredItem<Item> RING = fitting("sliding_ring");

  private RopeItems() {}

  static Item fitting(RopeLine.Kind kind) {
    return (kind == RopeLine.Kind.RING ? RING : ANCHOR).get();
  }

  private static DeferredItem<Item> fitting(String name) {
    return ITEMS.registerItem(
        name,
        properties ->
            new Item(properties) {
              @Override
              public void appendHoverText(
                  ItemStack stack,
                  TooltipContext context,
                  List<Component> lines,
                  TooltipFlag flag) {
                hint(lines, name);
                if (name.equals("iron_anchor")) {
                  hint(lines, "base", "key.use");
                  hint(lines, "piton_reel", "key.attack");
                }
                hint(lines, "fit", "key.attack");
              }
            });
  }

  private static void hint(List<Component> lines, String action, String... keys) {
    Object[] args = new Object[keys.length];
    for (int i = 0; i < keys.length; i++) args[i] = Component.keybind(keys[i]);
    lines.add(
        Component.translatable("endurance.rope." + action, args).withStyle(ChatFormatting.GRAY));
  }

  public static void register(IEventBus bus) {
    BLOCKS.register(bus);
    ENTITIES.register(bus);
    ITEMS.register(bus);
  }
}
