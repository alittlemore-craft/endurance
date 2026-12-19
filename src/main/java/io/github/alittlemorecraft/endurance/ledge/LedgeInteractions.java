package io.github.alittlemorecraft.endurance.ledge;

import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid = "endurance")
final class LedgeInteractions {
  private LedgeInteractions() {}

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void use(PlayerInteractEvent.RightClickItem event) {
    if (Ledges.hanging(event.getEntity())) event.setCanceled(true);
  }

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void place(PlayerInteractEvent.RightClickBlock event) {
    if (Ledges.hanging(event.getEntity())) event.setCanceled(true);
  }

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void mine(PlayerInteractEvent.LeftClickBlock event) {
    if (Ledges.hanging(event.getEntity())) event.setCanceled(true);
  }

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void attack(AttackEntityEvent event) {
    if (Ledges.hanging(event.getEntity())) event.setCanceled(true);
  }

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void interact(PlayerInteractEvent.EntityInteract event) {
    if (Ledges.hanging(event.getEntity())
        || event.getTarget() instanceof Player other
            && Ledges.hanging(other)
            && Ledges.freeHands(event.getEntity())) event.setCanceled(true);
  }

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void target(PlayerInteractEvent.EntityInteractSpecific event) {
    if (Ledges.hanging(event.getEntity())
        || event.getTarget() instanceof Player other
            && Ledges.hanging(other)
            && Ledges.freeHands(event.getEntity())) event.setCanceled(true);
  }

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void start(LivingEntityUseItemEvent.Start event) {
    if (event.getEntity() instanceof Player player && Ledges.hanging(player))
      event.setCanceled(true);
  }
}
