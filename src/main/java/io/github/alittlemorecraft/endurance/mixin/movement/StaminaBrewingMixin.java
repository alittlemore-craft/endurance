package io.github.alittlemorecraft.endurance.mixin.movement;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.alittlemorecraft.endurance.movement.StaminaBrewingSync;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.Connection;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.alchemy.PotionBrewing;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientPacketListener.class)
abstract class StaminaBrewingMixin {
  @WrapOperation(
      method = "<init>",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/world/item/alchemy/PotionBrewing;bootstrap(Lnet/minecraft/world/flag/FeatureFlagSet;Lnet/minecraft/core/RegistryAccess;)Lnet/minecraft/world/item/alchemy/PotionBrewing;"))
  private PotionBrewing endurance$useServerBrewingRules(
      FeatureFlagSet features,
      RegistryAccess registries,
      Operation<PotionBrewing> original,
      @Local(argsOnly = true) Connection connection) {
    return StaminaBrewingSync.clientBootstrap(
        connection, () -> original.call(features, registries));
  }
}
