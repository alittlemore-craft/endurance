package io.github.alittlemorecraft.endurance.hook;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.alittlemorecraft.endurance.compat.EmfHookPose;
import io.github.alittlemorecraft.endurance.compat.EmfHookSupport;
import io.github.alittlemorecraft.endurance.movement.glider.GliderFlight;
import io.github.alittlemorecraft.endurance.rope.RopeClient;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "endurance", value = Dist.CLIENT)
public final class HookClient {
  private static final String CATEGORY = "key.categories.endurance";
  private static final KeyMapping REEL_IN =
      new KeyMapping("key.endurance.reel_in", GLFW.GLFW_KEY_LEFT_SHIFT, CATEGORY);
  private static final KeyMapping GLIDER_DESCENT =
      new KeyMapping("key.endurance.glider_descent", GLFW.GLFW_KEY_LEFT_SHIFT, CATEGORY);
  private static final KeyMapping REEL_OUT =
      new KeyMapping("key.endurance.reel_out", GLFW.GLFW_KEY_LEFT_CONTROL, CATEGORY);
  private static final KeyMapping JUMP =
      new KeyMapping("key.endurance.hook_jump", GLFW.GLFW_KEY_SPACE, CATEGORY);
  private static final KeyMapping PREVENT_ITEM_USE =
      new KeyMapping("key.endurance.prevent_item_use", InputConstants.UNKNOWN.getValue(), CATEGORY);
  private static final Map<Integer, Frame> FRAMES = new HashMap<>();
  private static final Map<Integer, Vec3> PLAYER_SOCKETS = new HashMap<>();
  private static final Map<Integer, Vec3> ROPE_HANDS = new HashMap<>();
  private static final Map<Integer, BodyPose> TORSOS = new HashMap<>();
  private static final Matrix4f WORLD_VIEW = new Matrix4f();
  private static final Matrix4f WORLD_PROJECTION = new Matrix4f();
  // Start inside the top plate so the chain meets the mesh at grazing view angles.
  private static final Vector4f HANDLE_SOCKET = new Vector4f(0.5F, 9.2F / 16, 0.5F, 1);
  private static final float NECK_LENGTH = 0.28125F;
  private static final RenderType CHAIN =
      RenderType.entityCutoutNoCull(Hooks.id("textures/item/hook_chain.png"));
  private static final int HAND_SWAP_VISUAL_TICKS = 4;
  private static ClientLevel level;
  private static long tick;
  private static boolean jumpHeld;
  private static boolean useHeld;
  private static boolean captureWorld;
  private static Player renderingOwner;
  private static HandSocket handSocket;

  private HookClient() {}

  public static boolean reelIn() {
    return REEL_IN.isDown();
  }

  public static boolean reelOut() {
    return REEL_OUT.isDown();
  }

  @SubscribeEvent
  public static void keys(RegisterKeyMappingsEvent event) {
    event.register(REEL_IN);
    event.register(REEL_OUT);
    event.register(GLIDER_DESCENT);
    event.register(JUMP);
    event.register(PREVENT_ITEM_USE);
  }

  @SubscribeEvent
  public static void properties(FMLClientSetupEvent event) {
    event.enqueueWork(
        () -> {
          if (EmfHookSupport.isSupported()) {
            EmfHookPose.install();
          }
          for (HookItem hook : HookItems.hooks()) {
            ItemProperties.register(
                hook,
                Hooks.id("deployed"),
                (stack, world, entity, seed) -> entity != null && deployed(entity, stack) ? 1 : 0);
            ItemProperties.register(
                hook,
                Hooks.id("grip"),
                (stack, world, entity, seed) ->
                    switch (Grip.of(stack)) {
                      case STANDARD -> 0F;
                      case SOFT -> 0.5F;
                      case STABILIZING -> 1F;
                    });
          }
        });
  }

  static void accept(HookNetwork.Snapshot snapshot) {
    updateLevel(Minecraft.getInstance().level);
    if (level == null || !level.dimension().location().equals(snapshot.dimension())) return;
    HookLocalTravel.accept(snapshot);
    if (snapshot.points().isEmpty()) {
      FRAMES.remove(snapshot.owner());
      if (handSocket != null && handSocket.owner() == snapshot.owner()) {
        handSocket = null;
      }
      return;
    }
    Frame previous = FRAMES.get(snapshot.owner());
    long now = System.nanoTime();
    var motion =
        previous == null
            ? HookVisualTrack.start(snapshot.points(), snapshot.velocity(), now)
            : previous.motion.receive(snapshot.points(), snapshot.velocity(), now);
    long handSwapTick = -1;
    if (previous != null) {
      handSwapTick = previous.snapshot.hand() == snapshot.hand() ? previous.handSwapTick : tick;
    }
    FRAMES.put(snapshot.owner(), new Frame(snapshot, motion, tick, handSwapTick));
  }

  public static boolean deployed(LivingEntity entity) {
    return entity.level() == level && FRAMES.containsKey(entity.getId());
  }

  public static boolean deployed(LivingEntity entity, ItemStack stack) {
    Frame frame = entity.level() == level ? FRAMES.get(entity.getId()) : null;
    return frame != null
        && matchesHead(frame.snapshot, stack)
        && entity.getItemInHand(visualHand(entity, frame)) == stack;
  }

  static InteractionHand visualHand(LivingEntity entity, Frame frame) {
    InteractionHand hand = frame.snapshot.hand();
    if (!recentSwap(frame) || matchesHead(frame.snapshot, entity.getItemInHand(hand))) return hand;
    // A swap snapshot can arrive before the inventory update.
    InteractionHand other =
        hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    return matchesHead(frame.snapshot, entity.getItemInHand(other)) ? other : hand;
  }

  public static ItemStack firstPersonStack(Player player, InteractionHand hand, ItemStack shown) {
    Frame frame = player.level() == level ? FRAMES.get(player.getId()) : null;
    if (frame == null) return shown;
    ItemStack held = player.getItemInHand(hand);
    if (hand == visualHand(player, frame) && matchesHead(frame.snapshot, held)) return held;
    // A departing grip must not turn back into an assembled hook in the equip animation.
    return recentSwap(frame) && hand != frame.snapshot.hand() && matchesHead(frame.snapshot, shown)
        ? held
        : shown;
  }

  private static boolean recentSwap(Frame frame) {
    return frame.handSwapTick >= 0 && tick - frame.handSwapTick <= HAND_SWAP_VISUAL_TICKS;
  }

  private static boolean matchesHead(HookNetwork.Snapshot snapshot, ItemStack stack) {
    return !stack.isEmpty()
        && stack.getItem() instanceof HookItem hook
        && snapshot.head().equals(BuiltInRegistries.ITEM.getKey(hook.head()));
  }

  public static boolean anchored(Player player) {
    return anchoredFrame(player) != null;
  }

  static @Nullable Frame anchoredFrame(Player player) {
    Frame frame = player.level() == level ? FRAMES.get(player.getId()) : null;
    return frame != null && frame.snapshot.anchored() ? frame : null;
  }

  @SubscribeEvent
  public static void tick(ClientTickEvent.Post event) {
    Minecraft minecraft = Minecraft.getInstance();
    updateLevel(minecraft.level);
    tick++;
    FRAMES.values().removeIf(frame -> tick - frame.tick > 20);
    var player = minecraft.player;
    if (player == null) return;
    if (!minecraft.options.keyUse.isDown()) useHeld = false;
  }

  @SubscribeEvent
  public static void motionInput(MovementInputUpdateEvent event) {
    Minecraft minecraft = Minecraft.getInstance();
    if (event.getEntity() != minecraft.player) return;
    var player = minecraft.player;
    Frame frame = FRAMES.get(player.getId());
    boolean jump = JUMP.isDown();
    boolean edge = jump && !jumpHeld;
    jumpHeld = jump;
    boolean out = minecraft.screen == null && REEL_OUT.isDown();
    if (GliderFlight.isOpen(player)) {
      boolean descend = minecraft.screen == null && GLIDER_DESCENT.isDown();
      GliderFlight.sendDescent(player, descend);
      if (descend && GLIDER_DESCENT.same(minecraft.options.keySprint)) player.setSprinting(false);
      if (descend && GLIDER_DESCENT.same(minecraft.options.keyShift))
        event.getInput().shiftKeyDown = false;
    }
    if (frame == null || !frame.snapshot.anchored()) return;
    if (consumes(minecraft.options.keyShift)) event.getInput().shiftKeyDown = false;
    if (consumes(minecraft.options.keySprint)) event.getEntity().setSprinting(false);
    if (JUMP.isDown()
        && JUMP.same(minecraft.options.keyJump)
        && HookLocalTravel.canJump(minecraft.player)) {
      event.getInput().jumping = false;
    }
    // Pair the reel command with the position predicted by this same travel step.
    HookLocalTravel.send(
        player,
        minecraft.screen == null && REEL_IN.isDown(),
        out,
        minecraft.screen == null && edge,
        minecraft.screen == null
            && (minecraft.options.keyLeft.isDown()
                || minecraft.options.keyRight.isDown()
                || minecraft.options.keyUp.isDown()
                || minecraft.options.keyDown.isDown()));
  }

  private static boolean consumes(KeyMapping vanillaKey) {
    return REEL_IN.isDown() && REEL_IN.same(vanillaKey)
        || REEL_OUT.isDown() && REEL_OUT.same(vanillaKey);
  }

  @SubscribeEvent
  public static void preventUse(InputEvent.InteractionKeyMappingTriggered event) {
    var player = Minecraft.getInstance().player;
    if (player == null || !event.isUseItem()) return;
    boolean hook = player.getItemInHand(event.getHand()).getItem() instanceof HookItem;
    boolean repeated = hook && useHeld;
    if (hook) useHeld = true;
    if (repeated || !hook && PREVENT_ITEM_USE.isDown()) {
      event.setCanceled(true);
      event.setSwingHand(false);
    }
  }

  private static void updateLevel(ClientLevel current) {
    if (current == level) return;
    FRAMES.clear();
    PLAYER_SOCKETS.clear();
    HookLocalTravel.reset();
    HookFirstPersonPose.reset();
    level = current;
    jumpHeld = false;
    useHeld = false;
    handSocket = null;
  }

  @SubscribeEvent
  public static void playerBefore(RenderPlayerEvent.Pre event) {
    if (!captureWorld) return;
    // A wall can push the detached camera inside the climber's head.
    if (RopeClient.insideRider(event.getEntity(), event.getPartialTick())) {
      event.setCanceled(true);
      return;
    }
    renderingOwner = event.getEntity();
  }

  @SubscribeEvent
  public static void playerAfter(RenderPlayerEvent.Post event) {
    if (renderingOwner == event.getEntity()) renderingOwner = null;
  }

  public record BodyPose(
      org.joml.Matrix4fc torso, org.joml.Matrix4fc leftLeg, org.joml.Matrix4fc rightLeg) {}

  public static void captureTorso(
      int player, net.minecraft.client.model.PlayerModel<?> model, PoseStack pose) {
    if (!captureWorld) return;
    var world = new Matrix4f(WORLD_VIEW).invert().mul(RenderSystem.getModelViewMatrix());
    var torso = part(world, model.body, pose);
    var left = part(world, model.leftLeg, pose);
    var right = part(world, model.rightLeg, pose);
    if (torso.isFinite() && left.isFinite() && right.isFinite())
      TORSOS.put(player, new BodyPose(torso, left, right));
  }

  private static Matrix4f part(
      Matrix4f world, net.minecraft.client.model.geom.ModelPart part, PoseStack pose) {
    pose.pushPose();
    try {
      part.translateAndRotate(pose);
      return new Matrix4f(world).mul(pose.last().pose());
    } finally {
      pose.popPose();
    }
  }

  public static BodyPose torso(int player) {
    return TORSOS.get(player);
  }

  public static void capturePalm(
      int player, net.minecraft.client.model.geom.ModelPart arm, PoseStack pose) {
    if (!captureWorld) return;
    var world = new Matrix4f(WORLD_VIEW).invert().mul(RenderSystem.getModelViewMatrix());
    Vector4f offset;
    pose.pushPose();
    try {
      arm.translateAndRotate(pose);
      offset =
          new Matrix4f(world).mul(pose.last().pose()).transform(new Vector4f(0, 8.5F / 16, 0, 1));
    } finally {
      pose.popPose();
    }
    if (!offset.isFinite()) return;
    Vec3 palm = new Vec3(offset.x, offset.y, offset.z);
    Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
    Vec3 shift = RopeClient.supportOffset(player, eye.add(palm));
    if (shift.lengthSqr() > 1e-10) {
      // The entity renderer restores this pose after its equipment layers.
      var local = world.mul(pose.last().pose()).invert().transformDirection(shift.toVector3f());
      if (local.isFinite()) {
        pose.translate(local.x, local.y, local.z);
        palm = palm.add(shift);
      }
    }
    ROPE_HANDS.put(player, palm);
  }

  public static Vec3 ropePalm(int player) {
    return ROPE_HANDS.get(player);
  }

  public static void captureSocket(ItemStack stack, ItemDisplayContext context, PoseStack pose) {
    if (!(stack.getItem() instanceof HookItem)) return;
    if (context.firstPerson()) {
      var player = Minecraft.getInstance().player;
      if (player == null || !deployed(player, stack)) return;
      Vector4f socket =
          new Matrix4f(RenderSystem.getModelViewMatrix())
              .mul(pose.last().pose())
              .transform(new Vector4f(HANDLE_SOCKET));
      Vector4f clip = RenderSystem.getProjectionMatrix().transform(new Vector4f(socket));
      float depth = -socket.z / socket.w;
      if (clip.isFinite() && clip.w > 0 && Float.isFinite(depth) && depth > 0) {
        var frame = FRAMES.get(player.getId());
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        var hand = visualHand(player, frame);
        handSocket =
            new HandSocket(
                player.getId(),
                hand,
                clip,
                depth,
                tick,
                HookFirstPersonPose.motion(player, hand, partial));
      }
    } else if (renderingOwner != null
        && (context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
            || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)
        && deployed(renderingOwner, stack)) {
      Vector4f point =
          new Matrix4f(WORLD_VIEW)
              .invert()
              .mul(RenderSystem.getModelViewMatrix())
              .mul(pose.last().pose())
              .transform(new Vector4f(HANDLE_SOCKET));
      if (point.isFinite()) {
        PLAYER_SOCKETS.put(renderingOwner.getId(), new Vec3(point.x, point.y, point.z));
      }
    }
  }

  @SubscribeEvent
  public static void render(RenderLevelStageEvent event) {
    Minecraft minecraft = Minecraft.getInstance();
    if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
      WORLD_VIEW.set(event.getModelViewMatrix());
      WORLD_PROJECTION.set(event.getProjectionMatrix());
      PLAYER_SOCKETS.clear();
      ROPE_HANDS.clear();
      TORSOS.clear();
      renderingOwner = null;
      captureWorld = true;
    } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
      captureWorld = false;
      renderingOwner = null;
    }
    if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
        || FRAMES.isEmpty()
        || level == null
        || level != minecraft.level) return;
    PoseStack stack = event.getPoseStack();
    var camera = event.getCamera();
    Vec3 view = camera.getPosition();
    float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
    var buffers = minecraft.renderBuffers().bufferSource();
    long now = System.nanoTime();
    for (Frame frame : FRAMES.values()) {
      if (!(level.getEntity(frame.snapshot.owner()) instanceof Player player)) continue;
      Vec3 grip = grip(minecraft, camera, player, visualHand(player, frame), partial);
      var pose =
          frame.motion.sample(
              now,
              level,
              Hooks.geometry(),
              frame.snapshot.moving(),
              frame.snapshot.localRotation(),
              partial);
      Vec3 head = pose.path().getLast();
      Vec3 direction = pose.heading();
      Vec3 eye = Hooks.geometry().toRenderWorld(player, player.getEyePosition(partial));
      Vec3 neck = direction.scale(NECK_LENGTH);
      if (!frame.snapshot.anchored() && pose.path().size() == 1) {
        head = HookSocketProjection.launchHead(eye, grip, head, neck);
      }
      Vec3 socket = head.subtract(neck);
      var route =
          RopePath.visualRoute(
              WhaleHook.routing(Hooks.geometry(), level, partial),
              level,
              CollisionContext.of(player),
              eye,
              grip,
              pose.path(),
              socket,
              !frame.snapshot.moving().isEmpty());
      renderFlatHook(
          stack, frame.snapshot.head(), route, head, new Quaternionf(pose.rotation()), view);
    }
    buffers.endBatch();
  }

  private static Vec3 grip(
      Minecraft minecraft, Camera camera, Player player, InteractionHand hand, float partial) {
    HumanoidArm arm =
        hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
    int side = arm == HumanoidArm.RIGHT ? 1 : -1;
    if (player == minecraft.player && minecraft.options.getCameraType().isFirstPerson()) {
      var hanging = HookHangingPose.sample(minecraft.player, partial);
      var motion = HookFirstPersonPose.motion(minecraft.player, hand, partial);
      boolean captured =
          handSocket != null
              && handSocket.hand == hand
              && handSocket.owner() == player.getId()
              && tick - handSocket.tick <= 2;
      if ((!captured || !motion.equals(handSocket.motion))
          && player.getItemInHand(hand).getItem() instanceof HookItem
          && !player.isUsingItem()) {
        var socket =
            HookFirstPersonPose.socket(
                minecraft.player, hand, partial, hanging, motion, HANDLE_SOCKET);
        float depth = -socket.z;
        var clip = minecraft.gameRenderer.getProjectionMatrix(70).transform(socket);
        var offset = HookSocketProjection.worldOffset(WORLD_PROJECTION, WORLD_VIEW, clip, depth);
        if (offset != null) return camera.getPosition().add(offset.x, offset.y, offset.z);
      }
      if (captured) {
        var offset =
            HookSocketProjection.worldOffset(
                WORLD_PROJECTION, WORLD_VIEW, handSocket.clip, handSocket.depth);
        if (offset != null) return camera.getPosition().add(offset.x, offset.y, offset.z);
      }
      var offset = new Vector3f(side * 0.25F, -0.285F, -0.56F).rotate(camera.rotation());
      return camera.getPosition().add(offset.x, offset.y, offset.z);
    }
    Vec3 captured = PLAYER_SOCKETS.get(player.getId());
    if (captured != null) return camera.getPosition().add(captured);
    float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
    Vec3 offset = new Vec3(side * -0.34, -0.38, 0.24).yRot(-yaw);
    return Hooks.geometry().toRenderWorld(player, player.getEyePosition(partial).add(offset));
  }

  // Optional renderers can replace the whole tether without changing the simulated path.
  private static void renderFlatHook(
      PoseStack stack,
      ResourceLocation headId,
      List<Vec3> route,
      Vec3 head,
      Quaternionf rotation,
      Vec3 view) {
    var minecraft = Minecraft.getInstance();
    var buffers = minecraft.renderBuffers().bufferSource();
    var strip = buffers.getBuffer(CHAIN);
    var camera = minecraft.gameRenderer.getMainCamera();
    Vec3 previous = route.getFirst();
    for (int i = 1; i < route.size(); i++) {
      Vec3 end = route.get(i);
      drawStrip(strip, stack.last(), previous, end, view);
      previous = end;
    }
    buffers.endBatch(CHAIN);
    stack.pushPose();
    try {
      if (headId.getNamespace().equals("endurance")) {
        // A blocked visual route can stop at an earlier bend. Keep the head at the impact.
        Vec3 socket = route.getLast();
        if (route.size() < 2 || socket.distanceTo(head) > NECK_LENGTH + 1.0E-5) {
          var offset = rotation.transform(new Vector3f(0, -NECK_LENGTH, 0));
          socket = head.add(offset.x, offset.y, offset.z);
        }
        var lastLink = route.size() > 1 ? route.get(route.size() - 2) : route.getFirst();
        var previousLink = HookSocketProjection.previousPoint(socket, lastLink, head);
        HookSocketProjection.placeFlatHead(
            stack, camera.rotation(), socket.subtract(view), previousLink.subtract(view));
        var type =
            RenderType.entityCutoutNoCull(
                headId.withPath("textures/item/" + headId.getPath() + ".png"));
        var sprite = buffers.getBuffer(type);
        int light = light(head);
        var pose = stack.last();
        float half = HookSocketProjection.HEAD_SIZE / 2;
        vertex(sprite, pose, new Vec3(-half, -half, 0), 0, 1, light);
        vertex(sprite, pose, new Vec3(half, -half, 0), 1, 1, light);
        vertex(sprite, pose, new Vec3(half, half, 0), 1, 0, light);
        vertex(sprite, pose, new Vec3(-half, half, 0), 0, 0, light);
        buffers.endBatch(type);
      } else {
        // Add-ons own the NONE transform of their head item.
        stack.translate(head.x - view.x, head.y - view.y, head.z - view.z);
        stack.mulPose(rotation);
        stack.scale(0.6F, 0.6F, 0.6F);
        stack.translate(0, -0.375, 0);
        minecraft
            .getItemRenderer()
            .renderStatic(
                new ItemStack(BuiltInRegistries.ITEM.get(headId)),
                ItemDisplayContext.NONE,
                light(head),
                OverlayTexture.NO_OVERLAY,
                stack,
                buffers,
                level,
                0);
      }
    } finally {
      stack.popPose();
    }
  }

  private static void drawStrip(
      VertexConsumer vertices, PoseStack.Pose pose, Vec3 from, Vec3 to, Vec3 view) {
    var start = from.subtract(view);
    var end = to.subtract(view);
    var side = start.cross(end);
    if (side.lengthSqr() < 1.0E-12) return;
    var width = side.normalize().scale(0.026);
    float repeats = (float) from.distanceTo(to) / 0.16F;
    int a = light(from);
    int b = light(to);
    vertex(vertices, pose, start.subtract(width), 0, 0, a);
    vertex(vertices, pose, start.add(width), 0, 1, a);
    vertex(vertices, pose, end.add(width), repeats, 1, b);
    vertex(vertices, pose, end.subtract(width), repeats, 0, b);
  }

  private static int light(Vec3 point) {
    return LevelRenderer.getLightColor(level, BlockPos.containing(point));
  }

  private static void vertex(
      VertexConsumer output, PoseStack.Pose pose, Vec3 point, float u, float v, int light) {
    output
        .addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
        .setColor(0xffffffff)
        .setUv(u, v)
        .setOverlay(OverlayTexture.NO_OVERLAY)
        .setLight(light)
        .setNormal(pose, 0, 0, 1);
  }

  record Frame(
      HookNetwork.Snapshot snapshot, HookVisualTrack motion, long tick, long handSwapTick) {}

  private record HandSocket(
      int owner,
      InteractionHand hand,
      Vector4f clip,
      float depth,
      long tick,
      HookFirstPersonPose.Motion motion) {}
}
