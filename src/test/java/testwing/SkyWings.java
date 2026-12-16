package testwing;

import io.github.alittlemorecraft.endurance.movement.glider.GliderItem;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod("testwing")
public final class SkyWings {
  public SkyWings(IEventBus bus) {
    var items = DeferredRegister.createItems("testwing");
    items.registerItem(
        "sky_glider",
        properties ->
            new GliderItem(
                properties,
                ResourceLocation.fromNamespaceAndPath("testwing", "item/sky_open"),
                1.2F,
                0.04,
                0xFF7AD9FF,
                true) {
              @Override
              public double verticalSpeed(double updraft) {
                return -0.04 + 0.4 * updraft * updraft;
              }
            });
    items.register(bus);
  }
}
