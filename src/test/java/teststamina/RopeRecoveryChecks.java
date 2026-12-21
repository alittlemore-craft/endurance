package teststamina;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import io.github.alittlemorecraft.endurance.movement.StaminaApi;
import io.github.alittlemorecraft.endurance.movement.StaminaReserve;
import io.github.alittlemorecraft.endurance.rope.Ropes;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

final class RopeRecoveryChecks {
  private static final int USE = 0,
      ATTACK = 1,
      MOVE = 2,
      STOP = 3,
      CONTINUE = 4,
      THROW = 5,
      FORWARD = 16;
  private static final Item ROPE = item("climbing_rope"),
      ANCHOR = item("iron_anchor"),
      RING = item("sliding_ring");

  private static Item item(String path) {
    return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("endurance", path));
  }

  private final ServerLevel level;
  private final LevelTickEvent.Post tick;
  private final FakePlayer actor;
  private final FakePlayer peer;

  private RopeRecoveryChecks(ServerLevel level) {
    this.level = level;
    tick = new LevelTickEvent.Post(() -> true, level);
    actor = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Climber"));
    peer = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Belayer"));
  }

  static void verify(ServerLevel level) {
    var checks = new RopeRecoveryChecks(level);
    level.players().add(checks.actor);
    level.players().add(checks.peer);
    try {
      checks.groundCosts();
      checks.extensions();
      checks.boundaries();
      checks.ascent(1);
      checks.ascent(.5);
      checks.walkBack();
      checks.fitting(ANCHOR, true);
      checks.fitting(RING, true);
      checks.fitting(RING, false);
      checks.cast(52, 0, 5);
      checks.cast(62, 20, 45);
      checks.cast(72, 20, 11);
      checks.concurrentFeed();
    } finally {
      level.players().remove(checks.actor);
      level.players().remove(checks.peer);
    }
  }

  private void step() {
    actor.tickCount++;
    peer.tickCount++;
    Ropes.tick(tick);
  }

  private Ropes.Selection payOut(int count, boolean piton) {
    if (piton) {
      equip(ANCHOR, 1);
      RopeChecks.packet(actor, null, USE, 0);
      require(actor.getMainHandItem().isEmpty(), "One iron piton");
    }
    equip(ROPE, count);
    for (int unit = 1; unit <= count; unit++) {
      RopeChecks.packet(actor, Ropes.target(actor).orElse(null), USE, 0);
      require(actor.getMainHandItem().getCount() == count - unit, "One item per paid unit");
    }
    RopeChecks.packet(actor, null, STOP, 0);
    var paid = Ropes.target(actor).orElseThrow();
    require(paid.units() == count, "Paid length");
    return paid;
  }

  private void equip(Item item, int count) {
    actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, count));
  }

  private void cast(int x, int ticks, int budget) {
    for (var block : BlockPos.betweenClosed(x - 2, 259, 39, x + 2, 259, 45))
      level.setBlockAndUpdate(block, Blocks.STONE.defaultBlockState());
    level.setBlockAndUpdate(new BlockPos(x, 261, 44), Blocks.OAK_FENCE.defaultBlockState());
    actor.absMoveTo(x + .5, 260, 40.5, 0, 0);
    actor.setYHeadRot(0);
    actor.setDeltaMovement(Vec3.ZERO);
    actor.setOnGround(true);
    StaminaApi.restore(actor, 10000);
    var line = payOut(8, false);
    var nodes = snapshot(line.line());
    actor.absMoveTo(actor.getX(), 260, 43.12, 0, 0);
    actor.lookAt(EntityAnchorArgument.Anchor.EYES, point(nodes, nodes.size() - 1));
    RopeChecks.packet(actor, Ropes.target(actor).orElseThrow(), USE, 0);
    require(Ropes.gripping(actor), "Grip before throw");
    double initial = StaminaApi.read(actor).regular();
    RopeChecks.packet(actor, null, ATTACK, 0);
    RopeChecks.packet(actor, null, STOP, 0);
    RopeChecks.packet(actor, null, THROW, 0);
    require(
        Ropes.gripping(actor) && StaminaApi.read(actor).regular() == initial,
        "Cancelled release has no cost");
    RopeChecks.packet(actor, null, ATTACK, 0);
    actor.setOnGround(false);
    RopeChecks.packet(actor, null, THROW, 0);
    actor.setOnGround(true);
    require(
        Ropes.gripping(actor) && StaminaApi.read(actor).regular() == initial,
        "Footing lost during charge");
    RopeChecks.packet(actor, null, ATTACK, 0);
    for (int i = 0; i < ticks; i++) {
      RopeChecks.packet(actor, null, MOVE, 0);
      RopeChecks.packet(actor, null, CONTINUE, 0);
      step();
    }
    if (budget == 11)
      require(
          StaminaApi.trySpend(actor, StaminaApi.read(actor).regular() - budget, 1),
          "Limit available charge");
    double before = StaminaApi.read(actor).regular();
    RopeChecks.packet(actor, null, THROW, 0);
    RopeChecks.packet(actor, null, THROW, 0);
    double cost = before - StaminaApi.read(actor).regular();
    require(
        !Ropes.gripping(actor) && Math.abs(cost - budget) < 1e-5,
        "Release once within budget " + budget + " actual " + cost);
  }

  private Ropes.Selection end(FakePlayer player, Ropes.Selection route) {
    var points = snapshot(route.line());
    player.lookAt(EntityAnchorArgument.Anchor.EYES, point(points, points.size() - 1));
    return new Ropes.Selection(
        route.line(), route.revision(), points.size() - 1, (points.size() - 1) / 2);
  }

  private void extensions() {
    var log = new BlockPos(110, 261, 44);
    var floor = new BlockPos(110, 259, 42);
    level.setBlockAndUpdate(log, Blocks.OAK_LOG.defaultBlockState());
    level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
    for (var p : java.util.List.of(actor, peer)) {
      p.absMoveTo(110.5, 260, 42.98, 0, 0);
      p.setOnGround(true);
      p.setYHeadRot(0);
    }
    var route = payOut(8, false);
    peer.setPos(110.08, 260, 42.7);
    Vec3 knot = point(snapshot(route.line()), 0);
    peer.lookAt(EntityAnchorArgument.Anchor.EYES, knot);
    equip(ROPE, 6);
    var free = end(actor, route);
    RopeChecks.packet(actor, free, USE, 0);
    RopeChecks.packet(actor, null, STOP, 0);
    require(
        snapshot(route.line()).size() == 19 && actor.getMainHandItem().getCount() == 5,
        "One new unit at the loose end");
    peer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ROPE, 3));
    RopeChecks.packet(peer, route, USE, 0);
    require(peer.getMainHandItem().getCount() == 3, "Stale second edit rejected");
    route = Ropes.target(peer).orElseThrow();
    // An air click can arrive at the server after landing.
    RopeChecks.packet(actor, end(actor, route), USE, 128);
    require(
        Ropes.gripping(actor) && actor.getMainHandItem().getCount() == 5,
        "Catch wins after landing");
    RopeChecks.packet(actor, null, USE, 0);
    actor.setPos(actor.position().add(0, .25, 0));
    actor.setOnGround(false);
    RopeChecks.packet(actor, end(actor, route), USE, 0);
    require(
        Ropes.suspended(actor) && actor.getMainHandItem().getCount() == 5,
        "Server rejects airborne payment");
    RopeChecks.packet(actor, end(actor, route), ATTACK, 0);
    RopeChecks.packet(actor, null, STOP, 0);
    require(
        Ropes.suspended(actor) && actor.getMainHandItem().getCount() == 4,
        "Extend while suspended");
    route = Ropes.target(peer).orElseThrow();
    RopeChecks.packet(peer, route, USE, 0);
    RopeChecks.packet(peer, null, STOP, 0);
    require(
        snapshot(route.line()).size() == 23 && peer.getMainHandItem().getCount() == 2,
        "Peer extends the base "
            + route
            + " ground="
            + peer.onGround()
            + " peer grip="
            + Ropes.gripping(peer));
    route = Ropes.target(peer).orElseThrow();
    RopeChecks.packet(peer, end(peer, route), USE, 0);
    RopeChecks.packet(peer, null, STOP, 0);
    require(
        snapshot(route.line()).size() == 25
            && peer.getMainHandItem().getCount() == 1
            && Ropes.suspended(actor),
        "Peer extends free end without releasing rider");
    peer.lookAt(EntityAnchorArgument.Anchor.EYES, knot);
    RopeChecks.packet(peer, Ropes.target(peer).orElseThrow(), ATTACK, 0);
    require(snapshot(route.line()).size() == 25, "No retrieval under load");
    peer.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    RopeChecks.packet(actor, null, USE, 0);
    level.setBlockAndUpdate(log, Blocks.AIR.defaultBlockState());
    level.setBlockAndUpdate(floor, Blocks.AIR.defaultBlockState());
    step();
  }

  private void concurrentFeed() {
    var post = new BlockPos(130, 261, 44);
    var floor = new BlockPos(130, 259, 42);
    level.setBlockAndUpdate(post, Blocks.OAK_LOG.defaultBlockState());
    level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
    for (var p : java.util.List.of(actor, peer)) {
      p.absMoveTo(130.5, 260, 42.95, 0, 0);
      p.setOnGround(true);
      p.setYHeadRot(0);
    }
    for (int i = 0; i < 509; i++) {
      if (i % 64 == 0) equip(ROPE, Math.min(64, 509 - i));
      RopeChecks.packet(actor, Ropes.target(actor).orElse(null), USE, 0);
    }
    var route = Ropes.target(actor).orElseThrow();
    require(
        route.units() == 509 && actor.getMainHandItem().isEmpty(), "Stock before concurrent feed");
    equip(ROPE, 3);
    peer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ROPE, 3));
    RopeChecks.packet(actor, route, USE, 0);
    RopeChecks.packet(peer, end(peer, Ropes.target(actor).orElseThrow()), USE, 0);
    require(
        actor.getMainHandItem().getCount() == 2 && peer.getMainHandItem().getCount() == 2,
        "Both ends may be fed");
    for (int i = 0; i < 8; i++) {
      RopeChecks.packet(actor, null, CONTINUE, 0);
      RopeChecks.packet(peer, null, CONTINUE, 0);
      step();
    }
    require(
        snapshot(route.line()).size() == 1025
            && actor.getMainHandItem().getCount() + peer.getMainHandItem().getCount() == 3,
        "Only one payment for the last unit at the length limit");
    RopeChecks.packet(actor, null, STOP, 0);
    RopeChecks.packet(peer, null, STOP, 0);
    level.setBlockAndUpdate(post, Blocks.AIR.defaultBlockState());
    level.setBlockAndUpdate(floor, Blocks.AIR.defaultBlockState());
    step();
  }

  private void boundaries() {
    var post = new BlockPos(115, 261, 44);
    var floor = new BlockPos(115, 259, 42);
    level.setBlockAndUpdate(post, Blocks.OAK_LOG.defaultBlockState());
    level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
    actor.absMoveTo(115.5, 260, 42.9, 0, 0);
    actor.setYHeadRot(0);
    actor.setOnGround(true);
    var route = payOut(2, false);
    var tip = point(snapshot(route.line()), 4);
    var wall = new BlockPos(115, 261, 43);
    level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
    RopeChecks.packet(actor, end(actor, route), USE, 0);
    require(!Ropes.gripping(actor), "No grab through wall");
    level.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
    actor.setOnGround(false);
    actor.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(ROPE, 6));
    var size = actor.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.SCALE);
    for (double scale : new double[] {1, .7}) {
      size.setBaseValue(scale);
      actor.refreshDimensions();
      for (boolean above : new boolean[] {true, false}) {
        for (double gap : new double[] {2.02, 2, 1.98, 1.02, .98}) {
          actor.setPos(tip.x, above ? tip.y - actor.getBbHeight() - gap : tip.y + gap, tip.z);
          RopeChecks.packet(actor, end(actor, route), USE, 128, InteractionHand.OFF_HAND);
          require(
              Ropes.gripping(actor) == (gap <= 2) && actor.getOffhandItem().getCount() == 6,
              "Offhand reach distance=" + gap + " scale=" + scale + " above=" + above);
          if (Ropes.gripping(actor)) RopeChecks.packet(actor, null, USE, 0);
        }
      }
    }
    size.setBaseValue(1);
    actor.refreshDimensions();
    actor.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
    actor.absMoveTo(115.5, 260, 42.9, 0, 0);
    actor.setOnGround(true);
    equip(ROPE, 4);
    RopeChecks.packet(actor, end(actor, route), USE, 0);
    actor.setOnGround(false);
    for (int i = 0; i < 5; i++) {
      RopeChecks.packet(actor, null, CONTINUE, 0);
      step();
    }
    require(actor.getMainHandItem().getCount() == 3, "Takeoff stops repeated extension");
    actor.setOnGround(true);
    actor.lookAt(EntityAnchorArgument.Anchor.EYES, point(snapshot(route.line()), 0));
    var base = Ropes.target(actor).orElseThrow();
    RopeChecks.packet(actor, new Ropes.Selection(route.line(), base.revision(), 0, 3), USE, 0);
    require(actor.getMainHandItem().getCount() == 2, "Start repeat at base");
    equip(ROPE, 5);
    for (int i = 0; i < 5; i++) {
      RopeChecks.packet(actor, null, CONTINUE, 0);
      step();
    }
    require(actor.getMainHandItem().getCount() == 5, "Changing stacks interrupts repeat");
    level.setBlockAndUpdate(post, Blocks.AIR.defaultBlockState());
    level.setBlockAndUpdate(floor, Blocks.AIR.defaultBlockState());
    step();
  }

  private void ascent(double rate) {
    var post = new BlockPos(120, 275, 44);
    var floor = new BlockPos(120, 273, 42);
    level.setBlockAndUpdate(post, Blocks.OAK_LOG.defaultBlockState());
    level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
    actor.absMoveTo(120.5, 274, 42.98, 0, 0);
    actor.setYHeadRot(0);
    actor.setOnGround(true);
    var route = payOut(18, false);
    level.setBlockAndUpdate(floor, Blocks.AIR.defaultBlockState());
    for (int i = 0; i < 200; i++) step();
    var tip = point(snapshot(route.line()), 36);
    actor.absMoveTo(tip.x - .48, 256.2, tip.z - .516, 0, 0);
    actor.setLastSectionPos(SectionPos.of(actor));
    actor.setOnGround(false);
    StaminaApi.restore(actor, 10000);
    actor.getAttribute(StaminaReserve.CLIMB_COST).setBaseValue(rate);
    RopeChecks.packet(actor, end(actor, route), USE, 0);
    require(Ropes.suspended(actor), "Catch before ascent");
    actor.setYRot(0);
    double y = actor.getY(), before = StaminaApi.read(actor).regular();
    int ticks = 0;
    while (actor.getY() - y < 15 && ticks < 140) {
      RopeChecks.packet(actor, null, MOVE, 1);
      step();
      Ropes.travel(actor);
      NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(actor));
      ticks++;
    }
    double spent = before - StaminaApi.read(actor).regular();
    LogUtils.getLogger()
        .info(
            "Ascent multiplier={} height={} ticks={} reserve={} cost={}",
            rate,
            actor.getY() - y,
            ticks,
            before,
            spent);
    require(
        Ropes.suspended(actor) && actor.getY() - y >= 15 && spent == ticks * 3 * rate,
        "15-block climb and measured stamina");
    RopeChecks.packet(actor, null, USE, 0);
    actor.getAttribute(StaminaReserve.CLIMB_COST).setBaseValue(1);
    level.setBlockAndUpdate(post, Blocks.AIR.defaultBlockState());
    step();
  }

  private void groundCosts() {
    var post = new BlockPos(86, 261, 44);
    var floor = new BlockPos(86, 259, 42);
    level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
    level.setBlockAndUpdate(post, Blocks.OAK_LOG.defaultBlockState());
    for (var player : java.util.List.of(actor, peer)) {
      player.absMoveTo(86.5, 260, 42.95, 0, 0);
      player.setYHeadRot(0);
      player.setOnGround(true);
    }
    var route = payOut(8, false);
    var tip = point(snapshot(route.line()), 16);
    require(StaminaApi.trySpend(actor, StaminaApi.read(actor).regular(), 0), "Exhaust carrier");
    actor.lookAt(EntityAnchorArgument.Anchor.EYES, tip);
    RopeChecks.packet(actor, Ropes.target(actor).orElseThrow(), USE, 0);
    require(Ropes.gripping(actor) && Ropes.cost(actor) == 0, "Pickup at zero on the ground");
    RopeChecks.packet(actor, null, ATTACK, 0);
    RopeChecks.packet(actor, null, THROW, 0);
    require(Ropes.gripping(actor), "Exhausted carrier cannot throw");
    RopeChecks.packet(peer, route, USE, 0);
    step();
    require(Ropes.gripping(actor) && Ropes.gripping(peer), "Both carriers keep their grips");
    NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(actor));
    require(StaminaApi.read(actor).regular() == 20, "Ordinary rest while holding the rope");
    actor.setPos(actor.position().add(1, 0, 0));
    actor.setOnGround(false);
    step();
    require(!Ropes.gripping(actor) && Ropes.gripping(peer), "Only exhausted carrier falls");
    StaminaApi.restore(actor, 10000);
    actor.absMoveTo(86.5, 260, 42.95, 0, 0);
    actor.setOnGround(true);
    RopeChecks.packet(peer, null, USE, 0);
    var nodes = snapshot(route.line());
    actor.lookAt(EntityAnchorArgument.Anchor.EYES, point(nodes, 16));
    RopeChecks.packet(actor, Ropes.target(actor).orElseThrow(), USE, 0);
    actor.setSprinting(true);
    double before = StaminaApi.read(actor).regular();
    NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(actor));
    require(
        Ropes.gripping(actor) && !actor.isSprinting() && before == StaminaApi.read(actor).regular(),
        "No sprint during carry");
    actor.setSprinting(false);
    actor.jumpFromGround();
    actor.setPos(actor.position().add(0, .25, 0));
    actor.setOnGround(false);
    NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(actor));
    require(
        Ropes.gripping(actor) && before - StaminaApi.read(actor).regular() == 5,
        "Single grounded jump cost with grip");
    RopeChecks.packet(actor, null, USE, 0);
    RopeChecks.packet(actor, end(actor, route), USE, 128);
    require(Ropes.suspended(actor), "Catch in midair under load");
    actor.getAttribute(StaminaReserve.CLIMB_COST).setBaseValue(.5);
    for (int input : new int[] {0, 1}) {
      RopeChecks.packet(actor, null, MOVE, input);
      step();
      before = StaminaApi.read(actor).regular();
      NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(actor));
      require(
          before - StaminaApi.read(actor).regular() == (input == 0 ? .75 : 1.5), "Climber rate");
    }
    actor.getAttribute(StaminaReserve.CLIMB_COST).setBaseValue(1);
    RopeChecks.packet(actor, null, USE, 0);
    level.setBlockAndUpdate(post, Blocks.AIR.defaultBlockState());
    level.setBlockAndUpdate(floor, Blocks.AIR.defaultBlockState());
    step();
  }

  private void walkBack() {
    var origin = new BlockPos(42, 261, 44);
    for (var block : BlockPos.betweenClosed(39, 259, 39, 46, 259, 45))
      level.setBlockAndUpdate(block, Blocks.STONE.defaultBlockState());
    level.setBlockAndUpdate(origin, Blocks.OAK_FENCE.defaultBlockState());
    actor.absMoveTo(42.5, 260, 40.5, 0, 0);
    // A turn packet has reached the server but serverAiStep has not caught up yet.
    var oldTarget = new BlockPos(41, 261, 40);
    level.setBlockAndUpdate(oldTarget, Blocks.STONE.defaultBlockState());
    actor.setYHeadRot(90);
    actor.setOnGround(true);
    var route = payOut(8, false);
    level.setBlockAndUpdate(oldTarget, Blocks.AIR.defaultBlockState());
    actor.absMoveTo(42.5, 260, 43.12, 0, 0);
    actor.setYHeadRot(0);
    actor.setLastSectionPos(SectionPos.of(actor));
    var nodes = snapshot(route.line());
    actor.lookAt(EntityAnchorArgument.Anchor.EYES, point(nodes, nodes.size() - 1));
    RopeChecks.packet(actor, Ropes.target(actor).orElseThrow(), USE, 0);
    require(Ropes.gripping(actor), "Grab the visible loose end");
    actor.setYRot(0);
    // Take the loose end away from the post before walking back.
    for (int n = 0; n < 19; n++) {
      actor.setPos(actor.position().add(0, 0, -.14));
      step();
      Ropes.travel(actor);
    }
    Vec3 still = actor.position();
    for (int i = 0; i < 10; i++) {
      RopeChecks.packet(actor, null, MOVE, 0);
      step();
      Ropes.travel(actor);
    }
    double creep = actor.position().distanceTo(still);
    LogUtils.getLogger().info("Loose rope moved idle carrier {} blocks in ten ticks", creep);
    require(creep < 1e-5, "Slack must not pull idle carrier: " + creep);
    for (int i = 0; i < 19; i++) {
      double z = actor.getZ();
      RopeChecks.packet(actor, null, MOVE, FORWARD);
      // Carrying accepts normal move packets, as opposed to a server-driven climb.
      require(!Ropes.suspended(actor), "Walking with slack must keep normal travel");
      actor.setPos(actor.position().add(0, 0, .14));
      step();
      Ropes.travel(actor);
      require(Math.abs(actor.getZ() - z - .14) < 1.e-6, "No step reversal with slack");
    }
    int recovered = actor.getInventory().countItem(ROPE);
    require(
        actor.getZ() > 42 && recovered > 0,
        "Walking toward support must gather slack " + actor.position() + " recovered=" + recovered);
    RopeChecks.packet(actor, null, USE, 0);
    require(
        !Ropes.gripping(actor) && actor.getDeltaMovement().z > 0,
        "Release preserves walking velocity");
    peer.absMoveTo(42.5, 260, 40.5, 0, 0);
    peer.setYHeadRot(0);
    peer.setOnGround(true);
    var knot = Ropes.target(peer).orElseThrow();
    require(knot.units() + recovered == 8, "Walking preserves the stock");
    actor.absMoveTo(42.5, 260, 40.5, 0, 0);
    actor.setYHeadRot(0);
    RopeChecks.packet(peer, knot, ATTACK, 0);
    RopeChecks.packet(actor, knot, ATTACK, 0);
    require(
        actor.getInventory().countItem(ROPE) == recovered
            && peer.getInventory().countItem(ROPE) == 1,
        "One owner of concurrent retrieval");
    for (int i = 0; i < 32; i++) {
      RopeChecks.packet(peer, null, CONTINUE, 0);
      step();
    }
    require(Ropes.target(peer).isEmpty(), "Continued retrieval unties the post");
    require(
        peer.getInventory().countItem(ROPE) + actor.getInventory().countItem(ROPE) == 8,
        "Full eight recovered once");
    LogUtils.getLogger()
        .info(
            "Rope recovery walking {} peer {} of eight, knot gone",
            recovered,
            peer.getInventory().countItem(ROPE));
    level.setBlockAndUpdate(origin, Blocks.AIR.defaultBlockState());
  }

  private void fitting(Item hardware, boolean settle) {
    actor.getInventory().clearContent();
    peer.getInventory().clearContent();
    for (var p : BlockPos.betweenClosed(17, 216, 11, 22, 216, 17))
      level.setBlockAndUpdate(p, Blocks.GRASS_BLOCK.defaultBlockState());
    for (var p : BlockPos.betweenClosed(18, 217, 16, 20, 221, 17))
      level.setBlockAndUpdate(p, Blocks.STONE_BRICKS.defaultBlockState());
    actor.absMoveTo(19.5, 217, 14.15, 0, -42);
    actor.setYHeadRot(0);
    actor.setOnGround(true);
    var paid = payOut(6, true);
    var eye = point(snapshot(paid.line()), 0);
    var mounted = BlockPos.containing(eye);
    var state = level.getBlockState(mounted);
    require(
        state.getBlock().asItem() == ANCHOR && level.getBlockEntity(mounted) != null,
        "The iron piton occupies the cell next to its support");
    var offset = eye.subtract(Vec3.atLowerCornerOf(mounted));
    require(
        Math.abs(offset.y - .5) > .04 && state.getShape(level, mounted).bounds().contains(offset),
        "The block outline follows the off-centre eye " + offset);
    for (int i = 0; i < 36; i++) step();
    actor.absMoveTo(19.5, 217, 14.95, 0, 0);
    equip(hardware, 1);
    actor.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(19.5, 217.65, 15.925));
    var low = Ropes.target(actor).orElseThrow();
    require(low.index() >= 4, "Aim at hanging section");
    RopeChecks.packet(actor, low, USE, 0);
    require(Ropes.gripping(actor), "Grip before installing");
    require(
        !Ropes.suspended(actor), "Taking hold of the middle must leave a grounded player standing");
    var grounded = actor.position();
    Ropes.travel(actor);
    require(actor.position().equals(grounded), "A middle grip pulled the player off their feet");
    actor.setPos(actor.position().add(0, .25, 0));
    actor.setOnGround(false);
    require(level.noCollision(actor, actor.getBoundingBox().move(0, -.05, 0)), "No footing");
    actor.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(18.6, 218.65, 16));
    actor.setYHeadRot(90);
    double before = StaminaApi.read(actor).regular();
    RopeChecks.packet(actor, null, ATTACK, 0);
    require(
        before - StaminaApi.read(actor).regular() == 30 && actor.getMainHandItem().isEmpty(),
        "Single fitting and 30 stamina while hanging");
    RopeChecks.packet(actor, null, USE, 0);
    int freeLinks = 12 - (int) Math.round(low.index());
    boolean transferred = false;
    for (int n = 0; settle && n <= 240; n++) {
      var nodes = snapshot(paid.line());
      var tip = point(nodes, nodes.size() - 1);
      int support = nodes.size() - 1;
      while (support > 0 && !nodes.getCompound(support).contains("kind")) support--;
      require(support > 0 && nodes.size() == 13, "Two fittings and six units");
      var contact = point(nodes, support);
      // A ring can feed slack into the hanging side and then return it as the load settles.
      transferred |= nodes.size() - 1 - support != freeLinks;
      freeLinks = nodes.size() - 1 - support;
      if (n == 0 || n == 15 || n == 30 || n == 60 || n == 120 || n == 240) {
        LogUtils.getLogger()
            .info(
                "Rope {} t={} free links {} last three {} {} {}",
                hardware,
                n,
                freeLinks,
                point(nodes, nodes.size() - 3),
                point(nodes, nodes.size() - 2),
                tip);
      }
      if (hardware == ANCHOR)
        require(support == Math.round(low.index()), "Fixed anchor isolates the spans");
      if (n == 240) {
        if (hardware == RING) require(transferred, "Length transferred through ring");
        double expectedY = Math.max(217.04, contact.y - freeLinks * .5);
        require(
            Math.abs(tip.y - expectedY) < .18,
            "Loose end rests on floor or hangs taut " + tip + " expected " + expectedY);
      }
      step();
    }
    peer.absMoveTo(19.5, 217, 14.15, 0, -42);
    peer.setYHeadRot(0);
    var upper = Ropes.target(peer).orElseThrow();
    require(upper.units() == 6, "Installing did not consume rope");
    RopeChecks.packet(peer, upper, ATTACK, 0);
    int amount = hardware == RING && freeLinks >= 2 ? 1 : 0;
    require(peer.getInventory().countItem(ROPE) == amount, "Only ring allows retrieval through it");
    RopeChecks.packet(peer, null, STOP, 0);
    level.setBlockAndUpdate(new BlockPos(18, 218, 16), Blocks.AIR.defaultBlockState());
    step();
    var after = Ropes.target(peer).orElseThrow();
    require(after.units() == 6 - amount, "Removing redirect preserves held and deployed length");
    RopeChecks.packet(peer, after, ATTACK, 0);
    for (int n = 0; n < 26; n++) {
      RopeChecks.packet(peer, null, CONTINUE, 0);
      step();
    }
    require(
        peer.getInventory().countItem(ROPE) == 6 && Ropes.target(peer).isEmpty(),
        "Full recovery after fitting removal");
    require(level.getBlockState(mounted).equals(state), "Reeling leaves the iron piton mounted");
    actor.absMoveTo(19.5, 217, 14.15, 0, -42);
    actor.setYHeadRot(0);
    actor.setOnGround(true);
    equip(ANCHOR, 1);
    RopeChecks.packet(actor, null, USE, 0);
    require(actor.getMainHandItem().getCount() == 1, "Mounting twice does not consume iron");
    payOut(2, false);
    var drops = new ArrayList<ItemEntity>();
    Consumer<EntityJoinLevelEvent> capture =
        event -> {
          if (event.getLevel() == level && event.getEntity() instanceof ItemEntity item)
            drops.add(item);
        };
    NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, capture);
    try {
      require(level.destroyBlock(mounted, true, peer), "Mine a loaded piton");
      step();
      require(Ropes.target(peer).isEmpty(), "Breaking the last support frees the rope");
      require(
          dropped(drops, ANCHOR) == 1 && dropped(drops, ROPE) == 2,
          "Only one piton and both rope units may fall " + drops);
    } finally {
      NeoForge.EVENT_BUS.unregister(capture);
    }
  }

  private static int dropped(ArrayList<ItemEntity> drops, Item item) {
    return drops.stream()
        .filter(e -> !e.isRemoved() && e.getItem().is(item))
        .mapToInt(e -> e.getItem().getCount())
        .sum();
  }

  private ListTag snapshot(UUID id) {
    var lookup =
        new SavedData.Factory<SavedData>(
            () -> {
              throw new IllegalStateException("Missing route data");
            },
            (tag, reg) -> {
              throw new IllegalStateException("No live routes");
            });
    var data = level.getDataStorage().get(lookup, "endurance_ropes");
    var tag = data.save(new CompoundTag(), level.registryAccess());
    for (var entry : tag.getList("lines", Tag.TAG_COMPOUND)) {
      var line = (CompoundTag) entry;
      if (line.getUUID("id").equals(id)) return line.getList("points", Tag.TAG_COMPOUND);
    }
    throw new IllegalStateException("Route absent " + id);
  }

  private static Vec3 point(ListTag nodes, int index) {
    var tag = nodes.getCompound(index);
    return new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"));
  }

  private static void require(boolean condition, String message) {
    if (!condition) throw new IllegalStateException(message);
  }
}
