package io.github.alittlemorecraft.endurance;

import io.github.alittlemorecraft.endurance.ledge.LedgeBindings;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

@Mod(value = EnduranceMod.MOD_ID, dist = Dist.CLIENT)
public final class EnduranceClient {
  public EnduranceClient(ModContainer container) {
    LedgeBindings.configure(container);
    container.registerExtensionPoint(
        IConfigScreenFactory.class, (client, parent) -> new ConfigurationScreen(container, parent));
  }
}
