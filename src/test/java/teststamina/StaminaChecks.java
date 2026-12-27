package teststamina;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import io.github.alittlemorecraft.endurance.movement.StaminaActivityEvent;
import io.github.alittlemorecraft.endurance.movement.StaminaApi;
import io.github.alittlemorecraft.endurance.movement.StaminaChangedEvent;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Run on a disposable standalone server with -Dendurance.check=enabled, suspended, restored or off.
 * Use premade with permanent progression enabled and acquisition disabled.
 */
@Mod("teststamina")
public final class StaminaChecks {
  private static final Path SAVE = Path.of("teststamina.nbt");
  private static final GameProfile PROFILE =
      new GameProfile(UUID.fromString("9a016041-62f8-4958-83a8-ae8d54783e92"), "StaminaTest");
  private FakePlayer subject;
  private int notifications;
  private int claims;
  private StaminaChangedEvent last;

  public StaminaChecks() {
    if (System.getProperty("endurance.check") == null) return;
    NeoForge.EVENT_BUS.addListener(this::verify);
    NeoForge.EVENT_BUS.addListener(this::changed);
    NeoForge.EVENT_BUS.addListener(this::claim);
  }

  private void changed(StaminaChangedEvent event) {
    if (event.player() != subject) return;
    last = event;
    if (++notifications == 1) StaminaApi.grantTemporary(subject, 300);
  }

  private void claim(StaminaActivityEvent event) {
    if (event.player() != subject) return;
    require(event.claim(10, 0) && !event.claim(10, 0), "Only the first activity can claim");
    claims++;
  }

  private void verify(ServerStartedEvent event) {
    if (!event.getServer().isDedicatedServer()) return;
    var level = event.getServer().overworld();
    String mode = System.getProperty("endurance.check");
    try {
      switch (mode) {
        case "rope" -> RopeChecks.verify(level, false);
        case "rope-return" -> RopeChecks.verify(level, true);
        case "enabled" -> {
          GliderChecks.verify(level);
          grants(level, true);
          recipes(level, true);
          progress(level);
        }
        case "premade" -> {
          recipes(level, false);
          progress(level);
          var creative = new FakePlayer(level, PROFILE);
          creative.getAbilities().instabuild = true;
          drink(creative, "vitality_elixir_1", false);
          drink(creative, "vitality_elixir_2", false);
          require(StaminaApi.read(creative).capacity() == 2000, "Both ranks in creative");
        }
        case "suspended" -> {
          grants(level, true);
          recipes(level, false);
          drink(new FakePlayer(level, PROFILE), "vitality_elixir_1", false);
          reload(level, 1000);
        }
        case "restored" -> reload(level, 2000);
        case "off" -> {
          grants(level, false);
          drink(new FakePlayer(level, PROFILE), "efficiency_elixir", false);
          drink(new FakePlayer(level, PROFILE), "vitality_elixir_1", false);
        }
        default -> throw new IllegalArgumentException(mode);
      }
    } catch (IOException error) {
      throw new UncheckedIOException(error);
    }
    LogUtils.getLogger().info("Endurance stamina check passed: {}", mode);
  }

  private void grants(ServerLevel level, boolean enabled) {
    subject = new FakePlayer(level, PROFILE);
    // NeoForge checks channel attributes even when the peer has not negotiated a payload.
    var channel = new EmbeddedChannel(subject.connection.getConnection());
    try {
      var initial = StaminaApi.read(subject);
      require(StaminaApi.trySpend(subject, 200, 0), "Payment");
      if (!enabled) {
        require(StaminaApi.restore(subject, 200) == 0, "Disabled restoration");
        require(StaminaApi.grantTemporary(subject, 500) == 0, "Disabled extra");
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(subject));
        require(
            claims == 0 && notifications == 0 && initial.equals(StaminaApi.read(subject)),
            "Disabled activity");
        return;
      }
      require(notifications == 1 && last.previous().equals(initial), "Nonrecursive notification");
      require(
          last.current().regular() == 800 && last.current().temporary() == 0, "Immutable event");
      require(StaminaApi.restore(subject, 500) == 200, "Restoration capped at 1000");
      require(StaminaApi.grantTemporary(subject, 200) == 0, "Weaker offer");
      require(StaminaApi.grantTemporary(subject, 500) == 200, "Top up temporary reserve");
      require(notifications == 3, "No event on unchanged amount");
      NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(subject));
      require(claims == 1 && StaminaApi.read(subject).regular() == 990, "Sustained charge");
      require(StaminaApi.trySpend(subject, 1190, 0), "Partial extra use");
      require(StaminaApi.grantTemporary(subject, 500) == 200, "Replace spent extra");
    } finally {
      channel.finishAndReleaseAll();
      subject = null;
    }
  }

  private static void recipes(ServerLevel level, boolean enabled) {
    var nether = level.getServer().getLevel(Level.NETHER);
    loot(level, BuiltInLootTables.ABANDONED_MINESHAFT, "heartroot", enabled);
    loot(level, BuiltInLootTables.JUNGLE_TEMPLE, "heartroot", enabled);
    loot(level, BuiltInLootTables.RUINED_PORTAL, "emberheart", enabled);
    loot(nether, BuiltInLootTables.RUINED_PORTAL, "emberheart", false);
    loot(nether, BuiltInLootTables.BASTION_TREASURE, "emberheart", enabled);
    loot(nether, BuiltInLootTables.BASTION_OTHER, "emberheart", enabled);
    var brewing = level.potionBrewing();
    require(
        brewing.hasMix(item("enduring_elixir_2"), new ItemStack(Items.GLOWSTONE_DUST)),
        "Temporary recipe");
    require(!brewing.hasMix(item("enduring_elixir_2"), item("emberheart")), "Wrong ingredient");
    var base = item("energizing_elixir_2");
    var redstone = new ItemStack(Items.REDSTONE);
    require(brewing.hasMix(base, redstone), "Efficiency brewing");
    require(!brewing.hasMix(item("energizing_elixir_1"), redstone), "Requires Energizing II");
    batch(level, redstone, "energizing_elixir_2", "efficiency_elixir");
    var player = new FakePlayer(level, PROFILE);
    require(StaminaApi.trySpend(player, 100, 0), "Spend before drinking");
    var before = StaminaApi.read(player);
    drink(player, "efficiency_elixir", true);
    require(before.equals(StaminaApi.read(player)), "No direct stamina grant");
    var effect =
        BuiltInRegistries.MOB_EFFECT
            .getHolder(ResourceLocation.fromNamespaceAndPath("endurance", "stamina_efficiency"))
            .orElseThrow();
    var active = player.getEffect(effect);
    require(
        active != null && active.getDuration() == 3600 && active.getAmplifier() == 0,
        "Efficiency I for three minutes");
    require(
        StaminaApi.trySpend(player, 150, 0)
            && StaminaApi.read(player).regular() == before.regular() - 100,
        "Efficiency saves one third of the cost");
    brew(level, "heartroot", "enduring_elixir_2", "vitality_elixir_1", enabled);
    brew(level, "emberheart", "enduring_elixir_3", "vitality_elixir_2", enabled);
  }

  private static void loot(
      ServerLevel level, ResourceKey<LootTable> key, String ingredient, boolean expected) {
    var table = level.getServer().reloadableRegistries().getLootTable(key);
    var params =
        new LootParams.Builder(level)
            .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
            .create(LootContextParamSets.CHEST);
    var find = item(ingredient).getItem();
    for (int seed = 1; seed <= 1024; seed++) {
      if (table.getRandomItems(params, seed).stream().anyMatch(stack -> stack.is(find))) {
        require(expected, "Unexpected " + ingredient + " in " + key);
        return;
      }
    }
    require(!expected, "Missing " + ingredient + " in " + key);
  }

  private static void brew(
      ServerLevel level, String find, String base, String result, boolean enabled) {
    var ingredient = item(find);
    var brewing = level.potionBrewing();
    require(brewing.hasMix(item(base), ingredient) == enabled, "Recipe for " + result);
    require(brewing.isIngredient(ingredient) == enabled, "Ingredient " + find);
    var tooltip = new ArrayList<Component>();
    ingredient
        .getItem()
        .appendHoverText(ingredient, Item.TooltipContext.of(level), tooltip, TooltipFlag.NORMAL);
    require(!tooltip.isEmpty() == enabled, "Brewing hint for " + find);
    if (enabled) batch(level, ingredient, base, result);
  }

  private static void batch(ServerLevel level, ItemStack ingredient, String base, String result) {
    BlockPos position = level.getSharedSpawnPos().atY(level.getMaxBuildHeight() - 2);
    var state = Blocks.BREWING_STAND.defaultBlockState();
    require(level.isEmptyBlock(position), "Expected air for brewing fixture");
    level.setBlock(position, state, 2);
    try {
      var stand = (BrewingStandBlockEntity) level.getBlockEntity(position);
      stand.setItem(3, ingredient);
      stand.setItem(4, new ItemStack(Items.BLAZE_POWDER));
      for (int slot = 0; slot < 3; slot++) {
        require(stand.canPlaceItem(slot, item(base)), "Input slot");
        stand.setItem(slot, item(base));
      }
      for (int t = 0; t <= 400; t++)
        BrewingStandBlockEntity.serverTick(level, position, state, stand);
      require(stand.getItem(3).isEmpty(), "One ingredient per batch");
      for (int slot = 0; slot < 3; slot++) {
        require(stand.getItem(slot).is(item(result).getItem()), "Batch output " + slot);
      }
      stand.clearContent();
    } finally {
      level.setBlock(position, Blocks.AIR.defaultBlockState(), 2);
    }
  }

  private static void progress(ServerLevel level) throws IOException {
    var player = new FakePlayer(level, PROFILE);
    drink(player, "vitality_elixir_2", false);
    drink(player, "vitality_elixir_1", true);
    require(StaminaApi.read(player).capacity() == 1500, "First rank");
    drink(player, "vitality_elixir_1", false);
    drink(player, "vitality_elixir_2", true);
    drink(player, "vitality_elixir_2", false);
    var status = StaminaApi.read(player);
    require(status.capacity() == 2000 && status.temporary() == 0, "Both ranks");
    require(StaminaApi.trySpend(player, status.regular(), 0), "Empty regular reserve");
    drink(player, "energizing_elixir_1", true);
    require(
        StaminaApi.read(player).regular() == 1000 && StaminaApi.read(player).depleted(),
        "Still exhausted");
    require(
        StaminaApi.restore(player, 1000) == 1000 && !StaminaApi.read(player).depleted(),
        "Full recovery");
    var respawned = new FakePlayer(level, PROFILE);
    respawned.restoreFrom(player, false);
    NeoForge.EVENT_BUS.post(new EntityJoinLevelEvent(respawned, level));
    require(StaminaApi.read(respawned).capacity() == 2000, "Death keeps both ranks");
    NbtIo.write(respawned.saveWithoutId(new CompoundTag()), SAVE);
    reload(level, 2000);
  }

  private static void reload(ServerLevel level, int expected) throws IOException {
    var loaded = new FakePlayer(level, PROFILE);
    loaded.load(NbtIo.read(SAVE));
    for (int i = 0; i < 2; i++) {
      NeoForge.EVENT_BUS.post(new EntityJoinLevelEvent(loaded, level));
      require(StaminaApi.read(loaded).capacity() == expected, "Reload at capacity " + expected);
    }
    NbtIo.write(loaded.saveWithoutId(new CompoundTag()), SAVE);
  }

  private static void drink(FakePlayer player, String name, boolean consume) {
    var stack = item(name);
    var result = stack.finishUsingItem(player.level(), player);
    require(
        result.is(consume ? Items.GLASS_BOTTLE : item(name).getItem()) && result.getCount() == 1,
        name);
  }

  private static ItemStack item(String name) {
    var stack =
        new ItemStack(
            BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("endurance", name)));
    require(!stack.isEmpty(), "Unknown test item " + name);
    return stack;
  }

  private static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }
}
