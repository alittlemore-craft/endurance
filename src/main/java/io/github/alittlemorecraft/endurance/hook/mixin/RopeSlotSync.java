package io.github.alittlemorecraft.endurance.hook.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MultiPlayerGameMode.class)
public interface RopeSlotSync {
  @Invoker("ensureHasSentCarriedItem")
  void endurance$syncSlot();
}
