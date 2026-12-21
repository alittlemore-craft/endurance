package io.github.alittlemorecraft.endurance;

import io.github.alittlemorecraft.endurance.compat.SableHookGeometry;
import io.github.alittlemorecraft.endurance.hook.HookItems;
import io.github.alittlemorecraft.endurance.hook.Hooks;
import io.github.alittlemorecraft.endurance.movement.StaminaConfig;
import io.github.alittlemorecraft.endurance.movement.glider.GliderTiers;
import io.github.alittlemorecraft.endurance.rope.RopeItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(EnduranceMod.MOD_ID)
public final class EnduranceMod {
  public static final String MOD_ID = "endurance";

  public EnduranceMod(IEventBus modBus, ModContainer container) {
    HookItems.register(modBus);
    RopeItems.register(modBus);
    GliderTiers.register(modBus);
    var tabs = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);
    tabs.register(
        "endurance",
        () ->
            CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.endurance.endurance"))
                .icon(
                    () ->
                        new ItemStack(
                            BuiltInRegistries.ITEM.get(
                                ResourceLocation.fromNamespaceAndPath(
                                    MOD_ID, "iron_grappling_hook"))))
                .displayItems(
                    (parameters, output) -> {
                      for (var item : BuiltInRegistries.ITEM) {
                        if (BuiltInRegistries.ITEM.getKey(item).getNamespace().equals(MOD_ID)) {
                          output.accept(item);
                        }
                      }
                    })
                .build());
    tabs.register(modBus);
    container.registerConfig(ModConfig.Type.COMMON, StaminaConfig.COMMON_SPEC);
    container.registerConfig(ModConfig.Type.SERVER, StaminaConfig.SPEC);
    if (ModList.get().isLoaded("sable")) Hooks.setGeometry(new SableHookGeometry());
  }
}
