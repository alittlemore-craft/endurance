package testhook;

import io.github.alittlemorecraft.endurance.hook.HookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod("testhook")
public final class SlateHooks {
  public SlateHooks(IEventBus bus) {
    var items = DeferredRegister.createItems("testhook");
    var head = items.registerSimpleItem("slate_head");
    items.registerItem(
        "slate_hook",
        properties ->
            new HookItem(properties, head, 16, 8, stack -> stack.is(Items.AMETHYST_SHARD)) {
              @Override
              public boolean canAttach(BlockState state) {
                return !state.is(Blocks.SAND);
              }
            },
        new Item.Properties().durability(96));
    items.register(bus);
  }
}
