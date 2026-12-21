package io.github.alittlemorecraft.endurance.movement;

import io.github.alittlemorecraft.endurance.EnduranceMod;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.INBTSerializable;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = EnduranceMod.MOD_ID)
public final class StaminaReserve implements INBTSerializable<CompoundTag> {
  private static final double HUMAN_RESERVE = 1000;
  private static final ResourceLocation RESERVE_ID = id("stamina_reserve");
  private static final AttachmentType<StaminaReserve> RESERVE =
      AttachmentType.serializable(holder -> new StaminaReserve((Player) holder)).build();
  public static final DeferredHolder<Attribute, Attribute> MAX_STAMINA = attribute("max_stamina");
  public static final DeferredHolder<Attribute, Attribute> EFFICIENCY =
      attribute("stamina_efficiency");
  public static final DeferredHolder<Attribute, Attribute> RECOVERY = attribute("stamina_recovery");
  public static final DeferredHolder<Attribute, Attribute> EXERTION_COST =
      attribute("stamina_cost_multiplier");
  public static final DeferredHolder<Attribute, Attribute> HOOK_COST =
      attribute("hook_stamina_cost_multiplier");
  public static final DeferredHolder<Attribute, Attribute> MOVEMENT_COST =
      attribute("movement_stamina_cost_multiplier");
  public static final DeferredHolder<Attribute, Attribute> CLIMB_COST =
      attribute("climb_stamina_cost_multiplier");
  public static final DeferredHolder<Attribute, Attribute> JUMP_COST =
      attribute("ground_jump_stamina_cost");
  public static final DeferredHolder<Attribute, Attribute> GLIDING_EFFICIENCY =
      attribute("paragliding_stamina_efficiency");
  public static final DeferredHolder<Attribute, Attribute> RUNNING_EFFICIENCY =
      attribute("running_stamina_efficiency");
  public static final DeferredHolder<Attribute, Attribute> SWIMMING_EFFICIENCY =
      attribute("swimming_stamina_efficiency");
  private static final List<DeferredHolder<Attribute, Attribute>> ATTRIBUTES =
      List.of(
          MAX_STAMINA,
          EFFICIENCY,
          RECOVERY,
          EXERTION_COST,
          HOOK_COST,
          MOVEMENT_COST,
          CLIMB_COST,
          JUMP_COST,
          GLIDING_EFFICIENCY,
          RUNNING_EFFICIENCY,
          SWIMMING_EFFICIENCY);

  private final Player player;
  private final Pool pool;
  private double syncedCapacity = -1;
  private boolean syncedEnabled = true;
  private StaminaApi.Snapshot observed;
  private boolean notifying;
  StaminaNetwork.Update sent;

  private StaminaReserve(Player player) {
    this.player = player;
    pool = new Pool(maxStamina(), 0, false);
    observed = snapshot();
  }

  public static StaminaReserve get(Player player) {
    return player.getData(RESERVE);
  }

  public double stamina() {
    return pool.regular;
  }

  public double maxStamina() {
    if (syncedCapacity >= 0) return syncedCapacity;
    var capacity = player.getAttribute(MAX_STAMINA);
    return capacity == null ? HUMAN_RESERVE : capacity.getValue();
  }

  public double extraStamina() {
    return pool.extra;
  }

  boolean isEnabled() {
    return player.level().isClientSide() ? syncedEnabled : StaminaConfig.isEnabled();
  }

  public boolean isDepleted() {
    return isEnabled() && pool.depleted;
  }

  public boolean canAfford(double baseCost) {
    if (!isEnabled() || player.isCreative()) return true;
    double cost = SharedStamina.exertionCost(player, baseCost, null);
    return cost == 0 || !pool.depleted && cost - Math.min(pool.regular, maxStamina()) <= pool.extra;
  }

  public boolean hasAvailableStamina() {
    return !isEnabled()
        || player.isCreative()
        || !pool.depleted && (pool.regular > 0 || pool.extra > 0);
  }

  public void setStamina(double stamina) {
    pool.regular = Math.min(positiveFinite(stamina), maxStamina());
    observeChanges();
  }

  public void setExtraStamina(double stamina) {
    pool.extra = positiveFinite(stamina);
    observeChanges();
  }

  public void setDepleted(boolean depleted) {
    pool.depleted = depleted;
    observeChanges();
  }

  double restore(double amount) {
    double restored = pool.restore(amount, maxStamina());
    observeChanges();
    return restored;
  }

  double grantTemporary(double amount) {
    double granted = pool.grantTemporary(amount);
    observeChanges();
    return granted;
  }

  void tick(double delta, int delay) {
    pool.tick(delta, delay, maxStamina());
    observeChanges();
  }

  boolean trySpend(double cost, int delay) {
    boolean spent = pool.trySpend(cost, delay, maxStamina());
    observeChanges();
    return spent;
  }

  StaminaApi.Snapshot snapshot() {
    return new StaminaApi.Snapshot(stamina(), extraStamina(), maxStamina(), isDepleted());
  }

  void observeChanges() {
    if (!(player instanceof ServerPlayer server)) return;
    var previous = observed;
    if (previous.regular() == stamina()
        && previous.temporary() == extraStamina()
        && previous.capacity() == maxStamina()
        && previous.depleted() == isDepleted()) return;
    observed = snapshot();
    if (notifying) return;
    notifying = true;
    try {
      NeoForge.EVENT_BUS.post(new StaminaChangedEvent(server, previous, observed));
    } finally {
      notifying = false;
    }
  }

  void receive(StaminaNetwork.Update update) {
    syncedEnabled = update.enabled();
    syncedCapacity = update.capacity();
    pool.regular = update.regular();
    pool.extra = update.extra();
    pool.depleted = update.depleted();
  }

  @Override
  public CompoundTag serializeNBT(HolderLookup.Provider registries) {
    var tag = new CompoundTag();
    tag.putDouble("stamina", pool.regular);
    tag.putDouble("extraStamina", pool.extra);
    tag.putBoolean("depleted", pool.depleted);
    return tag;
  }

  @Override
  public void deserializeNBT(HolderLookup.Provider registries, CompoundTag tag) {
    // A mod can restore capacity modifiers after attachment deserialization.
    pool.regular = positiveFinite(tag.getDouble("stamina"));
    pool.extra = positiveFinite(tag.getDouble("extraStamina"));
    pool.depleted = tag.getBoolean("depleted");
    observed = snapshot();
  }

  @SubscribeEvent
  public static void registerContent(RegisterEvent event) {
    event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, RESERVE_ID, () -> RESERVE);
    event.register(
        Registries.ATTRIBUTE,
        helper -> {
          for (var attribute : ATTRIBUTES) {
            double base = attribute == MAX_STAMINA ? HUMAN_RESERVE : attribute == JUMP_COST ? 5 : 1;
            double minimum =
                attribute == MAX_STAMINA
                        || attribute == EXERTION_COST
                        || attribute == HOOK_COST
                        || attribute == MOVEMENT_COST
                        || attribute == CLIMB_COST
                        || attribute == JUMP_COST
                    ? 0
                    : -Double.MAX_VALUE;
            String description = "attribute.endurance." + attribute.getId().getPath();
            helper.register(
                attribute.getId(),
                new RangedAttribute(description, base, minimum, Double.MAX_VALUE)
                    .setSyncable(attribute == MAX_STAMINA));
          }
        });
  }

  @SubscribeEvent
  public static void addPlayerAttributes(EntityAttributeModificationEvent event) {
    for (var attribute : ATTRIBUTES) event.add(EntityType.PLAYER, attribute);
  }

  private static DeferredHolder<Attribute, Attribute> attribute(String name) {
    return DeferredHolder.create(Registries.ATTRIBUTE, id(name));
  }

  static ResourceLocation id(String name) {
    return ResourceLocation.fromNamespaceAndPath(EnduranceMod.MOD_ID, name);
  }

  private static double positiveFinite(double value) {
    return Double.isFinite(value) ? Math.max(0, value) : 0;
  }

  static final class Pool {
    double regular;
    double extra;
    boolean depleted;
    private int recoveryDelay;

    Pool(double regular, double extra, boolean depleted) {
      this.regular = regular;
      this.extra = extra;
      this.depleted = depleted;
    }

    double restore(double amount, double capacity) {
      double previous = regular;
      regular = Math.min(capacity, regular + amount);
      updateDepleted(capacity);
      return Math.max(0, regular - previous);
    }

    double grantTemporary(double amount) {
      double previous = extra;
      extra = Math.max(amount, extra);
      return extra - previous;
    }

    void tick(double delta, int delay, double capacity) {
      regular = Math.min(regular, capacity);
      if (delta < 0 && !depleted) {
        consume(-delta);
      } else if (delta >= 0) {
        if (recoveryDelay > 0) recoveryDelay--;
        else regular = Math.min(capacity, regular + delta);
      }
      recoveryDelay = Math.max(recoveryDelay, delay);
      updateDepleted(capacity);
    }

    boolean trySpend(double cost, int delay, double capacity) {
      if (cost == 0) return true;
      if (depleted || cost - Math.min(regular, capacity) > extra) return false;
      regular = Math.min(regular, capacity);
      consume(cost);
      recoveryDelay = Math.max(recoveryDelay, delay);
      updateDepleted(capacity);
      return true;
    }

    private void consume(double cost) {
      double fromRegular = Math.min(regular, cost);
      regular -= fromRegular;
      extra = Math.max(0, extra - (cost - fromRegular));
    }

    private void updateDepleted(double capacity) {
      if (depleted) {
        if (capacity > 0 && regular >= Math.min(capacity, 3000)) depleted = false;
      } else if (regular <= 0 && extra <= 0) {
        depleted = true;
      }
    }
  }
}
