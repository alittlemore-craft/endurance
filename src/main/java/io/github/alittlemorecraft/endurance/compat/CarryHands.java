package io.github.alittlemorecraft.endurance.compat;

import java.lang.reflect.Method;
import java.util.function.Predicate;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;
import org.slf4j.LoggerFactory;

public final class CarryHands {
  private static final Predicate<Player> OCCUPIED = lookup();

  private CarryHands() {}

  public static boolean occupied(Player player) {
    return OCCUPIED.test(player);
  }

  private static Predicate<Player> lookup() {
    if (!ModList.get().isLoaded("carryon")) return player -> false;
    try {
      Method data =
          Class.forName("tschipp.carryon.common.carry.CarryOnDataManager")
              .getMethod("getCarryData", Player.class);
      Method carrying =
          Class.forName("tschipp.carryon.common.carry.CarryOnData").getMethod("isCarrying");
      return player -> {
        try {
          return (boolean) carrying.invoke(data.invoke(null, player));
        } catch (ReflectiveOperationException error) {
          throw new IllegalStateException("Cannot check Carry On cargo", error);
        }
      };
    } catch (ReflectiveOperationException error) {
      LoggerFactory.getLogger(CarryHands.class)
          .warn("Cannot identify Carry On cargo, disabling ledge assistance", error);
      return player -> true;
    }
  }
}
