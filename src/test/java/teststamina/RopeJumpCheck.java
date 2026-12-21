package teststamina;

import com.mojang.logging.LogUtils;
import io.github.alittlemorecraft.endurance.rope.Ropes;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;

/**
 * With -Dendurance.check=rope-jump, take a rope on foot, climb clear of the floor and press Jump
 * once. Leave Use untouched until the client acknowledges the release.
 */
@EventBusSubscriber(modid = "teststamina", value = Dist.CLIENT)
public final class RopeJumpCheck {
  private static boolean down;
  private static int remaining;

  private RopeJumpCheck() {}

  @SubscribeEvent
  public static void reset(ClientPlayerNetworkEvent.LoggingIn event) {
    down = false;
    remaining = 0;
  }

  @SubscribeEvent
  public static void input(MovementInputUpdateEvent event) {
    if (!"rope-jump".equals(System.getProperty("endurance.check"))) return;
    var game = Minecraft.getInstance();
    var player = event.getEntity();
    boolean pressed = game.options.keyJump.isDown();
    boolean edge = pressed && !down;
    down = pressed;
    if (remaining > 0) {
      if (!Ropes.gripping(player)) {
        remaining = 0;
        LogUtils.getLogger().info("Rope Jump release confirmed");
      } else if (--remaining == 0) {
        throw new AssertionError("Still gripping after Jump in suspension");
      }
      return;
    }
    // setPos during ascent can leave the client ground flag set for the entire climb.
    if (edge
        && game.screen == null
        && Ropes.suspended(player)
        && player.level().noCollision(player, player.getBoundingBox().move(0, -.04, 0))) {
      LogUtils.getLogger().info("Suspended Jump with onGround={}", player.onGround());
      remaining = 12;
    }
  }
}
