package io.github.alittlemorecraft.endurance.ledge;

import io.github.alittlemorecraft.endurance.hook.Hooks;
import io.github.alittlemorecraft.endurance.rope.Ropes;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = "endurance", value = Dist.CLIENT)
public final class LedgeClient {
  private static final Map<Player, Track> TRACKS = new WeakHashMap<>();
  private static final GripHints HINTS =
      new GripHints(
          net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("endurance/ledge-hints"));
  private static Vec3 previousLean = Vec3.ZERO;
  private static Vec3 lean = Vec3.ZERO;
  private static final GripControls.Reach REACH = new GripControls.Reach();
  private static LedgeNetwork.Input last = LedgeNetwork.Input.IDLE;
  private static boolean held, blockUse, showRepress, jumping, ropeJump;
  private static int target, accepted, sequence;

  private LedgeClient() {}

  public record Pose(
      int owner,
      int helper,
      Vec3 feet,
      Vec3 hand,
      Vec3 out,
      double travel,
      LedgeNetwork.Motion motion,
      float progress,
      boolean slipping,
      int duration,
      float animationTick,
      float stride,
      float transfer,
      float bend) {}

  private static final class Track {
    private LedgeNetwork.State latest, previous, current;
    private float stride;
    private int reaching;
    private int hangingTicks;
    private float lastBend, bend;
    private boolean hintConsidered;
    private int sky, block;
    private float turn;
    private double lastTurn = -1;

    Track(LedgeNetwork.State first) {
      latest = previous = current = first;
    }

    void tick() {
      hangingTicks = Math.min(8, hangingTicks + 1);
      sky = Math.max(0, sky - 2);
      block = Math.max(0, block - 2);
      stride = previous.travel() == current.travel() ? Math.max(0, stride - .5f) : 1;
      previous = current;
      current = latest;
      if (current.helper() != 0 && current.helper() != reaching) {
        reaching = current.helper();
        bend = 0;
      }
      lastBend = bend;
      bend = Mth.approach(bend, current.helper() == 0 ? 0 : 1, .25F);
      if (lastBend == 0 && bend == 0) reaching = 0;
    }

    @Nullable
    Pose sample(Player player, float fraction) {
      var frame = frame(player, current);
      if (frame == null) return null;
      Vec3 feet = position(previous).lerp(position(current), fraction);
      Vec3 hand = previous.hand().lerp(current.hand(), fraction);
      Vec3 out = previous.out().lerp(current.out(), fraction).normalize();
      Vec3 anchor = frame.render(hand, fraction);
      return new Pose(
          current.owner(),
          reaching,
          frame.render(feet, fraction),
          anchor,
          frame.render(hand.add(out), fraction).subtract(anchor).normalize(),
          Mth.lerp(fraction, previous.travel(), current.travel()),
          current.motion(),
          current.duration() == 0 ? 0 : Mth.lerp(fraction, previous.progress(), current.progress()),
          current.slipping(),
          current.duration(),
          Mth.lerp(fraction, previous.animationTick(), current.animationTick()),
          previous.travel() != current.travel() ? 1 : Math.max(0, stride - .5f * fraction),
          Mth.lerp(
              fraction,
              stride,
              previous.travel() != current.travel() ? 1 : Math.max(0, stride - .5f)),
          Mth.lerp(fraction, lastBend, bend));
    }
  }

  private static Vec3 position(LedgeNetwork.State state) {
    return state.deck() == null ? state.feet() : state.deck().local();
  }

  private static @Nullable LedgeFrame frame(Player player, LedgeNetwork.State state) {
    return state.deck() == null
        ? LedgeFrame.TERRAIN
        : Hooks.geometry().deck(player.level(), state.deck().ship());
  }

  public static @Nullable LedgeNetwork.State state(Player player) {
    var track = TRACKS.get(player);
    return track == null ? null : track.latest;
  }

  public record Indicator(float fill, boolean preparing, boolean blocked) {}

  public static @Nullable Indicator indicator(Player player, float partial) {
    var track = TRACKS.get(player);
    if (track == null) {
      for (var candidate : TRACKS.values()) {
        if (candidate.current.assisted() && candidate.current.helper() == player.getId()) {
          track = candidate;
          break;
        }
      }
    }
    if (track == null) return null;
    var current = track.current;
    if (current.owner() != player.getId()
        && (!current.assisted() || current.helper() != player.getId())) return null;
    if (current.blocked()) return new Indicator(1, false, true);
    if (current.readiness() > 0) return new Indicator(current.readiness(), true, false);
    if (current.duration() == 0) return null;
    float fill = Mth.lerp(partial, track.previous.progress(), current.progress());
    return new Indicator(fill, false, false);
  }

  public static @Nullable Pose pose(Player player, float partialTick) {
    var track = TRACKS.get(player);
    return track == null ? null : track.sample(player, partialTick);
  }

  static @Nullable RailGrip rail(Player player, float fraction) {
    var track = TRACKS.get(player);
    if (track == null) return null;
    var frame = frame(player, track.current);
    if (frame == null) return null;
    var hand = track.previous.hand().lerp(track.current.hand(), fraction);
    var out = track.previous.out().lerp(track.current.out(), fraction).normalize();
    return RailGrip.at(player, frame, hand, out);
  }

  public static int gripLight(Player player, int light, Vec3 eye) {
    var track = TRACKS.get(player);
    if (track == null || track.current.deck() == null) return light;
    // The logical eye can briefly sample the dark interior of a moving hull.
    // Use the rendered eye as well and let real shadows settle over several ticks.
    int rendered = LevelRenderer.getLightColor(player.level(), BlockPos.containing(eye));
    track.sky = Math.max(track.sky, Math.max(LightTexture.sky(light), LightTexture.sky(rendered)));
    track.block =
        Math.max(track.block, Math.max(LightTexture.block(light), LightTexture.block(rendered)));
    return LightTexture.pack(track.block, track.sky);
  }

  static float catchAge(Player player, float partial) {
    var track = TRACKS.get(player);
    return track == null ? 8 : track.hangingTicks + partial;
  }

  static float turn(Player player, float degrees, float partialTick) {
    var track = TRACKS.get(player);
    float desired = Mth.wrapDegrees(degrees);
    if (track == null) return desired;
    // Keep the planted hand on the same side while looking just past the rear seam.
    double now = player.tickCount + (double) partialTick;
    if (track.lastTurn < 0) track.turn = desired;
    if (Math.abs(desired) > 158 && Math.abs(track.turn) > 125 && desired * track.turn < 0)
      desired = Math.copySign(180, track.turn);
    float elapsed = (float) Math.max(0, now - track.lastTurn);
    track.turn = Mth.approach(track.turn, desired, 54 * elapsed);
    track.lastTurn = now;
    return track.turn;
  }

  public static @Nullable Pose helping(Player helper, float partialTick) {
    Pose withdrawing = null;
    for (var entry : TRACKS.entrySet()) {
      var track = entry.getValue();
      if (track.reaching != helper.getId()) continue;
      if (track.current.helper() != 0) return track.sample(entry.getKey(), partialTick);
      if (helper.getMainHandItem().isEmpty() && helper.getOffhandItem().isEmpty())
        withdrawing = track.sample(entry.getKey(), partialTick);
    }
    return withdrawing;
  }

  public static @Nullable Vec3 reach(Player player) {
    var state = state(player);
    return state == null ? null : state.reach();
  }

  public static Vec3 helperEye(float partialTick) {
    return previousLean.lerp(lean, partialTick);
  }

  // Lean within the supported player's footprint. Never move the feet or change the server aim.
  private static void updateLean(Player player) {
    var help = helping(player, 1);
    Vec3 desired = Vec3.ZERO;
    if (help != null) {
      Vec3 toward = help.feet().subtract(player.position()).multiply(1, 0, 1);
      double amount = help.bend() * (1 - Mth.clamp(help.animationTick() / 6, 0, 1));
      desired =
          toward
              .scale(Math.min(.4, player.getBbWidth() * .38 / Math.max(.01, toward.length())))
              .add(0, -player.getEyeHeight() * .19, 0)
              .scale(amount);
    }
    previousLean = lean;
    lean = lean.lerp(desired, .42);
    if (lean.lengthSqr() < 1.e-6) lean = Vec3.ZERO;
  }

  // Physics uses the logical pose. Only the renderer interpolates the local endpoints.
  private static void align(Player player, LedgeNetwork.State state) {
    var frame = frame(player, state);
    player.setPos(
        frame == null
            ? state.feet()
            : Hooks.geometry().toPlayerCoordinates(player, frame.world(position(state))));
  }

  @SubscribeEvent
  public static void tick(ClientTickEvent.Post event) {
    var game = Minecraft.getInstance();
    if (game.player == null || game.isPaused()) return;
    if (TRACKS.isEmpty() && previousLean == Vec3.ZERO && lean == Vec3.ZERO) return;
    for (var entry : TRACKS.entrySet()) {
      var track = entry.getValue();
      track.tick();
      if (track.current.deck() != null) align(entry.getKey(), track.current);
    }
    updateLean(game.player);
  }

  static void accept(LedgeNetwork.State state) {
    var mc = Minecraft.getInstance();
    if (mc.level == null
        || !mc.level.dimension().location().equals(state.dimension())
        || !(mc.level.getEntity(state.owner()) instanceof Player player)) return;
    boolean released = state.reach().lengthSqr() == 0;
    var old = state(player);
    if (released) TRACKS.remove(player);
    else TRACKS.computeIfAbsent(player, key -> new Track(state)).latest = state;
    if (player != mc.player) {
      helperPrompt(mc, old, state);
      return;
    }
    if (released) {
      if (old != null) {
        blockUse = LedgeBindings.assist(mc.options).isDown();
        player.displayClientMessage(Component.empty(), true);
        align(player, state);
      }
      return;
    }
    align(player, state);
    player.setDeltaMovement(Vec3.ZERO);
    player.resetFallDistance();
    if (old == null || old.offer() != state.offer()) {
      held = LedgeBindings.assist(mc.options).isDown();
      accepted = 0;
    }
    if (state.motion() != LedgeNetwork.Motion.HANG && !state.assisted()) {
      if (old != null && old.motion() == LedgeNetwork.Motion.HANG)
        player.displayClientMessage(Component.empty(), true);
      return;
    }
    boolean preheld = state.offer() != 0 && !state.assisted() && held && accepted == 0;
    if (old != null
        && old.motion() == state.motion()
        && showRepress == preheld
        && old.offer() == state.offer()
        && old.assisted() == state.assisted()
        && old.slipping() == state.slipping()
        && (state.offer() == 0 || player.tickCount % 25 != 0)) return;
    showRepress = preheld;
    var assist = LedgeBindings.assist(mc.options).getTranslatedKeyMessage();
    var grip = LedgeBindings.grip(mc.options);
    var climb = grip.getTranslatedKeyMessage();
    var drop = mc.options.keyShift.getTranslatedKeyMessage();
    Component message;
    if (state.assisted()) message = Component.translatable("endurance.ledge.lifting", assist);
    else if (state.offer() != 0)
      message =
          Component.translatable(
              preheld ? "endurance.ledge.repress" : "endurance.ledge.offer", assist);
    else if (state.slipping()) message = Component.translatable("endurance.ledge.slip");
    else {
      var track = TRACKS.get(player);
      if (track.hintConsidered || !HINTS.show(player.getUUID())) {
        if (old != null) player.displayClientMessage(Component.empty(), true);
        return;
      }
      track.hintConsidered = true;
      message =
          grip.getKey().equals(mc.options.keyJump.getKey())
              ? Component.translatable("endurance.ledge.grip", climb, drop)
              : Component.translatable(
                  "endurance.ledge.grip_split",
                  climb,
                  mc.options.keyJump.getTranslatedKeyMessage(),
                  drop);
    }
    if ((state.offer() != 0 || !state.slipping())
        && mc.font.width(message) > mc.getWindow().getGuiScaledWidth() - 12) {
      message =
          state.offer() != 0
              ? Component.translatable(
                  preheld ? "endurance.ledge.repress_short" : "endurance.ledge.help_short", assist)
              : Component.translatable("endurance.ledge.grip_short", climb, drop);
    }
    player.displayClientMessage(message, true);
  }

  private static void helperPrompt(
      Minecraft mc, @Nullable LedgeNetwork.State old, LedgeNetwork.State state) {
    var helper = mc.player;
    if (helper == null) return;
    boolean selected = old != null && old.helper() == helper.getId();
    if (state.helper() != helper.getId()) {
      if (selected) helper.displayClientMessage(Component.empty(), true);
      return;
    }
    if (selected && old.assisted() == state.assisted() && helper.tickCount % 25 != 0) return;
    var key = LedgeBindings.assist(mc.options).getTranslatedKeyMessage();
    var message =
        Component.translatable(
            state.assisted() ? "endurance.ledge.pull" : "endurance.ledge.offering", key);
    if (mc.font.width(message) > mc.getWindow().getGuiScaledWidth() - 12)
      message =
          Component.translatable(
              state.assisted() ? "endurance.ledge.pull_short" : "endurance.ledge.offering_short",
              key);
    helper.displayClientMessage(message, true);
  }

  @SubscribeEvent
  public static void leave(EntityLeaveLevelEvent event) {
    if (!event.getLevel().isClientSide() || !(event.getEntity() instanceof Player player)) return;
    var state = state(player);
    TRACKS.remove(player);
    var local = Minecraft.getInstance().player;
    if (player == local) {
      previousLean = lean = Vec3.ZERO;
      REACH.sample(GripControls.Mode.BOTH, false, false, false);
      last = LedgeNetwork.Input.IDLE;
      target = accepted = 0;
      held = blockUse = jumping = ropeJump = false;
    }
    if (state != null && local != null && (player == local || state.helper() == local.getId()))
      local.displayClientMessage(Component.empty(), true);
  }

  private static int aimed() {
    var mc = Minecraft.getInstance();
    if (mc.player != null
        && mc.hitResult instanceof EntityHitResult hit
        && hit.getEntity() instanceof Player other
        && Ledges.hanging(other)
        && Ledges.freeHands(mc.player)) return other.getId();
    return 0;
  }

  @SubscribeEvent(priority = EventPriority.HIGHEST)
  public static void interact(InputEvent.InteractionKeyMappingTriggered event) {
    var mc = Minecraft.getInstance();
    var player = mc.player;
    if (player != null
        && (Ledges.hanging(player)
            || event.isUseItem()
                && LedgeBindings.assist(mc.options).getKey().equals(mc.options.keyUse.getKey())
                && (blockUse || target != 0 || aimed() != 0))) {
      event.setCanceled(true);
      event.setSwingHand(false);
    }
  }

  @SubscribeEvent
  public static void input(MovementInputUpdateEvent event) {
    var mc = Minecraft.getInstance();
    var player = mc.player;
    if (player == null || player != event.getEntity()) return;
    var options = mc.options;
    boolean active = mc.screen == null;
    var assist = LedgeBindings.assist(options);
    var grip = LedgeBindings.grip(options);
    if (!assist.isDown()) blockUse = false;
    else if (!active && target != 0) blockUse = true;
    boolean use = active && assist.isDown() && !blockUse;
    boolean sneak = active && options.keyShift.isDown();
    var state = state(player);
    boolean separate = !grip.getKey().equals(options.keyJump.getKey());
    // A shared key must not catch the wall on the same press that left the rope.
    ropeJump = !separate && grip.isDown() && (ropeJump || Ropes.suspended(player));
    boolean jump =
        REACH.sample(
            LedgeBindings.mode(),
            active && grip.isDown() && !ropeJump,
            player.onGround(),
            state != null);
    boolean leap = separate && active && state != null && options.keyJump.isDown() && !jumping;
    jumping = options.keyJump.isDown();
    int side = 0;
    if (!use || state != null) target = 0;
    else if (target == 0) target = aimed();
    if (!use || state == null) accepted = 0;
    else if (!held) accepted = state.offer();
    held = assist.isDown();
    if (state != null) {
      side = active ? Boolean.compare(options.keyLeft.isDown(), options.keyRight.isDown()) : 0;
      var input = event.getInput();
      input.leftImpulse = input.forwardImpulse = 0;
      input.jumping = input.shiftKeyDown = false;
      player.setSprinting(false);
    }
    var next = new LedgeNetwork.Input(jump, sneak, side, use, target, accepted, separate, leap, 0);
    if (!next.equals(last)
        || player.tickCount % 3 == 0 && (state != null || target != 0 || jump || sneak)) {
      PacketDistributor.sendToServer(next.stamped(++sequence));
      last = next;
    }
  }
}
