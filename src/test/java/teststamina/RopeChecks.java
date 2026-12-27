package teststamina;

import com.mojang.authlib.GameProfile;
import io.github.alittlemorecraft.endurance.movement.StaminaApi;
import io.github.alittlemorecraft.endurance.movement.StaminaReserve;
import io.github.alittlemorecraft.endurance.movement.glider.GliderFlight;
import io.github.alittlemorecraft.endurance.rope.Ropes;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

final class RopeChecks {
  private RopeChecks() {}

  static void verify(ServerLevel level, boolean restore) {
    var p = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "RopeTest"));
    var channel = new EmbeddedChannel(p.connection.getConnection());
    try {
      if (restore) {
        savedRoute(level, true);
        return;
      }
      p.setPos(40, 260, 40);
      require(p.getAttributeValue(StaminaReserve.JUMP_COST) == 5, "Jump default");
      jump(p, false, 5);
      jump(p, true, 5);
      p.getAttribute(StaminaReserve.JUMP_COST).setBaseValue(0);
      jump(p, false, 0);
      jump(p, true, 0);
      rope(level, p);
      metrics(level, p);
      travel(level, p);
      RopeRecoveryChecks.verify(level);
      savedRoute(level, false);
      for (String wing : List.of("basic_glider", "woven_glider", "reinforced_glider")) {
        p.setItemInHand(
            InteractionHand.MAIN_HAND,
            new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("endurance:" + wing))));
        p.setOnGround(true);
        GliderFlight.update(p, true);
        require(!GliderFlight.catchWhaleWake(p), "No wake on ground");
        p.setOnGround(false);
        p.setDeltaMovement(0, -.3, 0);
        p.fallDistance = 3;
        require(GliderFlight.update(p, true), "Open wing");
        require(GliderFlight.catchWhaleWake(p) && !GliderFlight.catchWhaleWake(p), "Single wake");
        p.setDeltaMovement(0, -.3, 0);
        GliderFlight.update(p, true);
        double y = p.getDeltaMovement().y;
        require(wing.equals("basic_glider") ? y < 0 && y > -.1 : y > 0, "Wing lift " + wing);
      }
      var s = new ItemStack(Items.STRING);
      var i = new ItemStack(Items.IRON_INGOT);
      var n = new ItemStack(Items.IRON_NUGGET);
      var e = ItemStack.EMPTY;
      craft(level, "climbing_rope", 8, CraftingInput.of(3, 2, List.of(s, s, s, s, s, s)));
      craft(level, "iron_anchor", 3, CraftingInput.of(3, 3, List.of(e, e, i, e, i, e, n, e, e)));
      craft(level, "sliding_ring", 1, CraftingInput.of(3, 3, List.of(e, n, e, n, e, n, e, n, e)));
    } finally {
      channel.finishAndReleaseAll();
    }
  }

  private static void rope(ServerLevel level, FakePlayer p) {
    NetworkRegistry.configureMockConnection(p.connection.getConnection());
    var log = new BlockPos(40, 261, 42);
    var old = level.getBlockState(log);
    try {
      level.setBlockAndUpdate(log, Blocks.OAK_LOG.defaultBlockState());
      level.setBlockAndUpdate(new BlockPos(40, 259, 40), Blocks.STONE.defaultBlockState());
      p.absMoveTo(40.5, 260, 40.5, 0, 0);
      p.setYHeadRot(0);
      p.setOnGround(true);
      p.setSprinting(false);
      p.setItemInHand(
          InteractionHand.MAIN_HAND,
          new ItemStack(
              BuiltInRegistries.ITEM.get(ResourceLocation.parse("endurance:climbing_rope")), 4));
      click(p, null);
      var knot = Ropes.target(p).orElseThrow();
      require(knot.units() == 1 && p.getMainHandItem().getCount() == 3, "One paid unit");
      click(p, knot);
      var line = Ropes.target(p).orElseThrow();
      require(line.units() == 2 && p.getMainHandItem().getCount() == 2, "Paid extension");
      click(p, knot);
      require(p.getMainHandItem().getCount() == 2, "No stale extension");
      p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE_AXE));
      p.absMoveTo(40.5, 260, 39, 0, 0);
      p.setOnGround(false);
      click(p, line);
      require(!Ropes.gripping(p), "A jump cannot catch a rope beyond two blocks of the body");
      p.absMoveTo(40.5, 260, 41.4, 0, 0);
      click(p, line);
      require(Ropes.gripping(p), "Grab with held tool");
      var before = StaminaApi.read(p).regular();
      NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
      require(before - StaminaApi.read(p).regular() == 1.5, "Stationary suspended grip");
      click(p, null);
      require(!Ropes.gripping(p), "Release");
      var shears = new ItemStack(Items.SHEARS);
      p.setItemInHand(InteractionHand.MAIN_HAND, shears);
      click(p, line);
      click(p, line);
      require(
          Ropes.target(p).isEmpty() && shears.getDamageValue() == 1,
          "One cut even with two attempts");
    } finally {
      level.setBlockAndUpdate(log, old);
    }
  }

  private static void travel(ServerLevel level, FakePlayer builder) {
    var flyer =
        new FakePlayer(level, new GameProfile(UUID.randomUUID(), "RopeFlyer")) {
          @Override
          public boolean isCreative() {
            return true;
          }
        };
    var tick = new net.neoforged.neoforge.event.tick.LevelTickEvent.Post(() -> true, level);
    var fixtures = new java.util.ArrayList<BlockPos>();
    level.players().add(flyer);
    try {
      var ends = new Vec3[2];
      var lines = new Ropes.Selection[2];
      for (int i = 0; i < 2; i++) {
        int x = 140 + i;
        var floor = new BlockPos(x, 259, 40);
        var log = new BlockPos(x, 261, 42);
        fixtures.add(floor);
        fixtures.add(log);
        level.setBlockAndUpdate(log, Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        builder.absMoveTo(x + .5, 260, 40.5, 0, 0);
        builder.setYHeadRot(0);
        builder.setOnGround(true);
        builder.setItemInHand(
            InteractionHand.MAIN_HAND,
            new ItemStack(
                BuiltInRegistries.ITEM.get(ResourceLocation.parse("endurance:climbing_rope"))));
        click(builder, null);
        lines[i] = Ropes.target(builder).orElseThrow();
        ends[i] = new Vec3(x + .5, builder.getEyeY(), 41.925);
      }
      flyer.absMoveTo(141, 260, 41.45, 0, 0);
      flyer.setOnGround(false);
      flyer.getAbilities().flying = true;
      flyer.lookAt(EntityAnchorArgument.Anchor.EYES, ends[0]);
      click(flyer, lines[0]);
      require(Ropes.gripping(flyer) && !Ropes.suspended(flyer), "Creative pickup in flight");
      packet(flyer, null, 2, 1 | 64);
      Ropes.tick(tick);
      require(
          Ropes.gripping(flyer) && !Ropes.suspended(flyer) && Ropes.cost(flyer) == 0,
          "Flight keeps vertical controls");
      flyer.getAbilities().flying = false;
      Ropes.tick(tick);
      require(Ropes.suspended(flyer), "Turning flight off resumes suspension");
      flyer.lookAt(EntityAnchorArgument.Anchor.EYES, ends[1]);
      var second = lines[1];
      var stale =
          new Ropes.Selection(second.line(), second.revision() - 1, second.index(), second.units());
      packet(flyer, stale, 6, 0);
      require(Ropes.suspended(flyer), "A stale transfer must not drop the rider");
      var shears = new ItemStack(Items.SHEARS);
      flyer.setItemInHand(InteractionHand.MAIN_HAND, shears);
      packet(flyer, second, 6, 0);
      require(
          Ropes.suspended(flyer) && shears.getDamageValue() == 0,
          "A targeted transfer does not use the held tool");
      builder.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHEARS));
      for (int i = 0; i < 2; i++) {
        builder.absMoveTo(140.5 + i, 260, 40.5, 0, 0);
        builder.setYHeadRot(0);
        click(builder, lines[i]);
        require(
            Ropes.suspended(flyer) == (i == 0),
            "Only loss of the selected support drops the rider");
      }
      packet(flyer, second, 6, 0);
      require(!Ropes.gripping(flyer), "A late transfer cannot restore a released grip");
    } finally {
      if (Ropes.gripping(flyer)) click(flyer, null);
      for (var block : fixtures) level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
      Ropes.tick(tick);
      level.players().remove(flyer);
    }
  }

  // Run only in the disposable server world. Time the Endurance level listener in
  // isolation, including collisions and packet construction, not client rendering.
  private static void metrics(ServerLevel level, FakePlayer p) {
    var pads = new java.util.ArrayList<BlockPos>();
    var event = new net.neoforged.neoforge.event.tick.LevelTickEvent.Post(() -> true, level);
    level.players().add(p);
    try {
      for (int target : List.of(1, 8, 24)) {
        while (pads.size() < target) {
          int x = 40 + pads.size();
          var pos = new BlockPos(x, 261, 42);
          pads.add(pos);
          level.setBlockAndUpdate(pos, Blocks.OAK_LOG.defaultBlockState());
          p.absMoveTo(x + .5, 260, 40.5, 0, 0);
          p.setOnGround(true);
          level.setBlockAndUpdate(new BlockPos(x, 259, 40), Blocks.STONE.defaultBlockState());
          p.setYHeadRot(0);
          p.setItemInHand(
              InteractionHand.MAIN_HAND,
              new ItemStack(
                  BuiltInRegistries.ITEM.get(ResourceLocation.parse("endurance:climbing_rope")),
                  16));
          click(p, null);
          for (int j = 1; j < 16; j++) click(p, Ropes.target(p).orElseThrow());
          require(Ropes.target(p).orElseThrow().units() == 16, "Sixteen paid blocks");
        }
        long[] samples = new long[40];
        for (int i = -32; i < samples.length; i++) {
          p.tickCount++;
          long before = System.nanoTime();
          Ropes.tick(event);
          if (i >= 0) samples[i] = System.nanoTime() - before;
        }
        java.util.Arrays.sort(samples);
        com.mojang.logging.LogUtils.getLogger()
            .info(
                "rope metrics {} lines x16, median {} ms, p95 {} ms",
                target,
                samples[20] / 1e6,
                samples[37] / 1e6);
      }
    } finally {
      for (var pad : pads) level.setBlockAndUpdate(pad, Blocks.AIR.defaultBlockState());
      Ropes.tick(event);
      level.players().remove(p);
    }
  }

  private static void savedRoute(ServerLevel level, boolean restore) {
    var actor = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Returner"));
    var helper = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "CutTest"));
    // All NeoForge fake players share one dummy connection and its channel.
    NetworkRegistry.configureMockConnection(actor.connection.getConnection());
    var drops = new java.util.ArrayList<net.minecraft.world.entity.item.ItemEntity>();
    java.util.function.Consumer<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> capture =
        event -> {
          if (event.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item
              && event.getLevel() == level) drops.add(item);
        };
    NeoForge.EVENT_BUS.addListener(
        net.neoforged.neoforge.event.entity.EntityJoinLevelEvent.class, capture);
    try {
      for (var p : List.of(actor, helper)) {
        p.absMoveTo(88.5, 260, 40.5, 0, 0);
        p.setYHeadRot(0);
        p.setOnGround(true);
      }
      for (int x : List.of(88, 91))
        level.setBlockAndUpdate(new BlockPos(x, 259, 40), Blocks.STONE.defaultBlockState());
      var wall = new BlockPos(91, 261, 42);
      var eye = wall.north();
      var piton = BuiltInRegistries.ITEM.get(ResourceLocation.parse("endurance:iron_anchor"));
      helper.absMoveTo(91.29, 260, 40.5, 0, 0);
      if (!restore) {
        level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        helper.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(piton));
        click(helper, null);
        helper.setItemInHand(
            InteractionHand.MAIN_HAND,
            new ItemStack(
                BuiltInRegistries.ITEM.get(ResourceLocation.parse("endurance:climbing_rope")), 2));
        for (int i = 0; i < 2; i++) click(helper, Ropes.target(helper).orElseThrow());
      }
      var state = level.getBlockState(eye);
      require(
          state.getBlock().asItem() == piton
              && level.getBlockEntity(eye) != null
              && Math.abs(state.getShape(level, eye).bounds().getCenter().x - .29) < 1e-5
              && Ropes.target(helper).orElseThrow().units() == 2,
          "Piton, off-centre eye and paid length on both sides of restart");
      helper.absMoveTo(88.5, 260, 40.5, 0, 0);
      var log = new BlockPos(88, 261, 42);
      if (!restore) {
        level.setBlockAndUpdate(log, Blocks.OAK_LOG.defaultBlockState());
        actor.setItemInHand(
            InteractionHand.MAIN_HAND,
            new ItemStack(
                BuiltInRegistries.ITEM.get(ResourceLocation.parse("endurance:climbing_rope")), 6));
        click(actor, null);
        for (int i = 1; i < 6; i++) click(actor, Ropes.target(actor).orElseThrow());
        require(Ropes.target(actor).orElseThrow().units() == 6, "Six units before restart");
        return;
      }
      require(level.getBlockState(log).is(Blocks.OAK_LOG), "Log survives restart");
      var target = Ropes.target(actor).orElseThrow();
      require(target.units() == 6, "Rope survives restart");
      require(
          target.line().equals(Ropes.target(helper).orElseThrow().line()),
          "Same line for late join");
      level.players().add(actor);
      try {
        actor.absMoveTo(88.5, 260, 41, 0, 0);
        click(actor, target);
        require(Ropes.gripping(actor), "Late join grip");
        packet(helper, target, 1, 0);
        require(Ropes.target(helper).orElseThrow().units() == 6, "Cannot haul rider");
        helper.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHEARS));
        click(helper, target);
        require(!Ropes.gripping(actor) && Ropes.target(helper).isEmpty(), "Cut drops rider");
        require(helper.getMainHandItem().getDamageValue() == 1, "One cut consumed");
        actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHEARS));
        click(actor, target);
        require(
            actor.getMainHandItem().getDamageValue() == 0,
            "Competing cutter cannot cut the same line twice");
        // At ServerStarted the remote chunk is loaded but not yet entity-ticking.
        int units =
            drops.stream()
                .filter(
                    e ->
                        !e.isRemoved()
                            && new net.minecraft.world.phys.AABB(log)
                                .inflate(4)
                                .contains(e.position()))
                .filter(
                    e ->
                        e.getItem()
                            .is(
                                BuiltInRegistries.ITEM.get(
                                    ResourceLocation.parse("endurance:climbing_rope"))))
                .mapToInt(e -> e.getItem().getCount())
                .sum();
        require(units == 6, "All six units fall at cut, got " + units);
      } finally {
        level.players().remove(actor);
      }
    } finally {
      NeoForge.EVENT_BUS.unregister(capture);
    }
  }

  private static void click(FakePlayer p, Ropes.Selection target) {
    packet(p, target, 0, 0);
  }

  static void packet(FakePlayer p, Ropes.Selection target, int action, int keys) {
    packet(p, target, action, keys, InteractionHand.MAIN_HAND);
  }

  static void packet(
      FakePlayer p, Ropes.Selection target, int action, int keys, InteractionHand hand) {
    var buf =
        new RegistryFriendlyByteBuf(Unpooled.buffer(), p.registryAccess(), ConnectionType.NEOFORGE);
    try {
      buf.writeVarInt(action);
      buf.writeEnum(hand);
      buf.writeUUID(target == null ? new UUID(0, 0) : target.line());
      buf.writeVarInt(target == null ? 0 : target.revision());
      buf.writeFloat(target == null ? 0 : (float) target.index());
      buf.writeVarInt(keys);
      var codec =
          NetworkRegistry.getCodec(
              ResourceLocation.parse("endurance:rope_input"),
              ConnectionProtocol.PLAY,
              PacketFlow.SERVERBOUND);
      NetworkRegistry.handleModdedPayload(
          p.connection, new ServerboundCustomPayloadPacket(codec.decode(buf)));
    } finally {
      buf.release();
    }
  }

  private static void jump(FakePlayer p, boolean sprint, int cost) {
    p.setOnGround(true);
    p.setSprinting(sprint);
    var before = StaminaApi.read(p).regular();
    p.jumpFromGround();
    p.setOnGround(false);
    NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
    require(
        before - StaminaApi.read(p).regular() == cost,
        "Expected a single takeoff cost " + cost + " sprint=" + sprint);
  }

  private static void craft(ServerLevel level, String name, int count, CraftingInput grid) {
    var holder =
        level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow();
    var output = holder.value().assemble(grid, level.registryAccess());
    require(
        output.is(BuiltInRegistries.ITEM.get(ResourceLocation.parse("endurance:" + name)))
            && output.getCount() == count,
        "Recipe " + name);
    require(
        holder.value().getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty),
        "Consumed inputs");
  }

  private static void require(boolean condition, String reason) {
    if (!condition) throw new IllegalStateException(reason);
  }
}
