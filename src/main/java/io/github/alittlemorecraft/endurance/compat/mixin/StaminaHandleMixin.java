package io.github.alittlemorecraft.endurance.compat.mixin;

import dev.simulated_team.simulated.content.blocks.handle.HandleBlockEntity;
import io.github.alittlemorecraft.endurance.compat.SimulatedTravel;
import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = HandleBlockEntity.class, remap = false)
public abstract class StaminaHandleMixin {
  @Inject(method = "startGrabbingServer", at = @At("HEAD"), cancellable = true, require = 1)
  private void endurance$trackGrip(UUID playerId, float desiredRange, CallbackInfo callback) {
    if (!SimulatedTravel.handleStarted((HandleBlockEntity) (Object) this, playerId)) {
      callback.cancel();
    }
  }

  @Inject(method = "stopGrabbingServer", at = @At("RETURN"), require = 1)
  private void endurance$stopGrip(UUID playerId, CallbackInfo callback) {
    SimulatedTravel.handleStopped((HandleBlockEntity) (Object) this, playerId);
  }
}
