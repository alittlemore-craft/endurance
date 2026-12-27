package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.event.CurioCanEquipEvent;

final class CuriosTether {
  private CuriosTether() {}

  static void register() {
    NeoForge.EVENT_BUS.addListener(CuriosTether::validate);
  }

  private static void validate(CurioCanEquipEvent event) {
    // Curios also accepts a generic curio in any tagged slot, and vice versa.
    var stack = event.getStack();
    boolean tether =
        stack.is(RopeItems.TETHER.get()) || stack.is(RopeItems.REINFORCED_TETHER.get());
    if (tether != event.getSlotContext().identifier().equals("safety_tether"))
      event.setEquipResult(TriState.FALSE);
  }

  static ItemStack equipped(Player player) {
    return CuriosApi.getCuriosInventory(player)
        .flatMap(handler -> handler.getStacksHandler("safety_tether"))
        .filter(slot -> slot.getSlots() > 0 && slot.getActiveStates().get(0))
        .map(slot -> slot.getStacks().getStackInSlot(0))
        .orElse(ItemStack.EMPTY);
  }
}
