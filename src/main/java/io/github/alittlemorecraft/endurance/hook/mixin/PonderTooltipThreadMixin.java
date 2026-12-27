package io.github.alittlemorecraft.endurance.hook.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import net.createmod.ponder.foundation.PonderTooltipHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PonderTooltipHandler.class, remap = false)
abstract class PonderTooltipThreadMixin {
  // Recipe indexing requests tooltips while resource reload replaces the font atlas.
  // Only a real hover should track the stack and measure Ponder's progress bar.
  @Inject(method = "addToTooltip", at = @At("HEAD"), cancellable = true)
  private static void endurance$renderTooltip(CallbackInfo ci) {
    if (!RenderSystem.isOnRenderThread()) ci.cancel();
  }
}
