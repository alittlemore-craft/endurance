package io.github.alittlemorecraft.endurance.compat;

import net.neoforged.fml.ModList;

public final class EmfHookSupport {
  private static final boolean SUPPORTED =
      hasVersion("entity_model_features", "3.3.12")
          && hasVersion("entity_texture_features", "7.2.6");

  private EmfHookSupport() {}

  public static boolean isSupported() {
    // Older EMF builds lack the animation hook type used by the adapter.
    return SUPPORTED;
  }

  private static boolean hasVersion(String mod, String expected) {
    return ModList.get()
        .getModContainerById(mod)
        .map(container -> expected.equals(container.getModInfo().getVersion().toString()))
        .orElse(false);
  }
}
