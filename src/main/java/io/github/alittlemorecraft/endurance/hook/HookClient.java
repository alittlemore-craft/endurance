package io.github.alittlemorecraft.endurance.hook;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.alittlemorecraft.endurance.compat.EmfHookPose;
import io.github.alittlemorecraft.endurance.compat.EmfHookSupport;
import java.util.HashMap;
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
  private static final KeyMapping REEL_OUT =
      new KeyMapping("key.endurance.reel_out", GLFW.GLFW_KEY_LEFT_CONTROL, CATEGORY);
  private static final KeyMapping JUMP =
      new KeyMapping("key.endurance.hook_jump", GLFW.GLFW_KEY_SPACE, CATEGORY);
  private static final KeyMapping PREVENT_ITEM_USE =
      new KeyMapping("key.endurance.prevent_item_use", InputConstants.UNKNOWN.getValue(), CATEGORY);
  private static final Map<Integer, Frame> FRAMES = new HashMap<>();
  private static final Map<Integer, Vec3> PLAYER_SOCKETS = new HashMap<>();
  private static final Matrix4f WORLD_VIEW = new Matrix4f();
  private static final Matrix4f WORLD_PROJECTION = new Matrix4f();
  // Start inside the top plate so the chain meets the mesh at grazing view angles.
  private static final Vector4f HANDLE_SOCKET = new Vector4f(0.5F, 9.2F / 16, 0.5F, 1);
  private static final RenderType LINK_TYPE =
      RenderType.entityCutoutNoCull(
          ResourceLocation.withDefaultNamespace("textures/misc/white.png"));
  private static final int HAND_SWAP_VISUAL_TICKS = 4;
  private static final double LINK_SPACING = 0.14;
  private static final double[] AXIAL = {0.085, 0.055, -0.055, -0.085, -0.055, 0.055};
  private static final double[] SIDE = {0, 0.035, 0.035, 0, -0.035, -0.035};
  private static ClientLevel level;
  private static long tick;
  private static boolean jumpHeld;
  private static boolean useHeld;
  private static boolean captureWorld;
  private static Player renderingOwner;
  private static HandSocket handSocket;

  private HookClient() {}

  @SubscribeEvent
  public static void keys(RegisterKeyMappingsEvent event) {
    event.register(REEL_IN);
    event.register(REEL_OUT);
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
        && snapshot.head().equals(BuiltInRegistries.ITEM.getKey(HookItems.head(hook)));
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
        minecraft.screen == null && REEL_OUT.isDown(),
        minecraft.screen == null && edge);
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
    level = current;
    jumpHeld = false;
    useHeld = false;
    handSocket = null;
  }

  @SubscribeEvent
  public static void playerBefore(RenderPlayerEvent.Pre event) {
    if (captureWorld) renderingOwner = event.getEntity();
  }

  @SubscribeEvent
  public static void playerAfter(RenderPlayerEvent.Post event) {
    if (renderingOwner == event.getEntity()) renderingOwner = null;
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
        var poseNow =
            HookHangingPose.sample(
                player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        handSocket =
            new HandSocket(
                player.getId(),
                visualHand(player, frame),
                clip,
                depth,
                tick,
                poseNow == null ? 0 : poseNow.weight());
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
              frame.snapshot.localRotation());
      Vec3 head = pose.path().getLast();
      Vec3 direction = pose.heading();
      // All head meshes run along local +Y; the tip is 7.5 model units past the chain socket.
      Vec3 socket = head.subtract(direction.scale(0.28125));
      Vec3 eye = Hooks.geometry().toRenderWorld(player, player.getEyePosition(partial));
      var route =
          RopePath.visualRoute(
              Hooks.geometry(),
              level,
              CollisionContext.of(player),
              eye,
              grip,
              pose.path(),
              socket,
              !frame.snapshot.moving().isEmpty());
      var vertices = buffers.getBuffer(LINK_TYPE);
      Vec3 previous = route.getFirst();
      for (int index = 1; index < route.size(); index++) {
        Vec3 endpoint = route.get(index);
        drawLinks(vertices, stack.last(), previous, endpoint, view, index == 1);
        previous = endpoint;
      }
      buffers.endBatch(LINK_TYPE);
      var item = BuiltInRegistries.ITEM.get(frame.snapshot.head());
      stack.pushPose();
      stack.translate(head.x - view.x, head.y - view.y, head.z - view.z);
      stack.mulPose(new Quaternionf(pose.rotation()));
      stack.scale(0.6F, 0.6F, 0.6F);
      stack.translate(0, -0.375, 0);
      minecraft
          .getItemRenderer()
          .renderStatic(
              new ItemStack(item),
              ItemDisplayContext.NONE,
              light(head),
              OverlayTexture.NO_OVERLAY,
              stack,
              buffers,
              level,
              frame.snapshot.owner());
      stack.popPose();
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
      float weight = hanging == null ? 0 : hanging.weight();
      boolean captured =
          handSocket != null
              && handSocket.hand == hand
              && handSocket.owner() == player.getId()
              && tick - handSocket.tick <= 2;
      if ((captured ? handSocket.weight != weight : hanging != null)
          && player.getItemInHand(hand).getItem() instanceof HookItem
          && !player.swinging
          && !player.isUsingItem()) {
        var socket =
            HookFirstPersonPose.socket(minecraft.player, hand, partial, hanging, HANDLE_SOCKET);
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

  private static void drawLinks(
      VertexConsumer vertices,
      PoseStack.Pose pose,
      Vec3 from,
      Vec3 to,
      Vec3 view,
      boolean atHandle) {
    Vec3 segment = to.subtract(from);
    double length = segment.length();
    if (length < 0.003) return;
    Vec3 axis = segment.scale(1.0 / length);
    Vec3 first =
        axis.cross(Math.abs(axis.y) < 0.95 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize();
    Vec3 second = axis.cross(first);
    if (atHandle) {
      Vec3 base = from.subtract(view);
      Vec3 end = base.add(axis.scale(Math.min(LINK_SPACING, length)));
      int light = light(from);
      drawConnectorFace(vertices, pose, base, end, first, second, light);
      drawConnectorFace(vertices, pose, base, end, second, first, light);
    }
    int count = (int) Math.clamp(Math.ceil(length / LINK_SPACING), 1, 512);
    for (int index = 0; index < count; index++) {
      double startDistance = index * LINK_SPACING;
      double linkLength = Math.min(LINK_SPACING, length - startDistance);
      double stretch = linkLength / LINK_SPACING;
      double width = Math.min(1, stretch * 2);
      Vec3 center = from.add(axis.scale(startDistance + linkLength * 0.5));
      Vec3 across = index % 2 == 0 ? first : second;
      Vec3 normal = axis.cross(across);
      int light = light(center);
      center = center.subtract(view);
      for (int edge = 0; edge < AXIAL.length; edge++) {
        int next = (edge + 1) % AXIAL.length;
        Vec3 start = axis.scale(AXIAL[edge] * stretch).add(across.scale(SIDE[edge] * width));
        Vec3 end = axis.scale(AXIAL[next] * stretch).add(across.scale(SIDE[next] * width));
        int shade = edge < 3 ? 0xff8a929e : 0xff56616c;
        vertex(vertices, pose, center.add(start), normal, shade, light);
        vertex(vertices, pose, center.add(end), normal, shade, light);
        vertex(vertices, pose, center.add(end.scale(0.58)), normal, shade, light);
        vertex(vertices, pose, center.add(start.scale(0.58)), normal, shade, light);
      }
    }
  }

  private static void drawConnectorFace(
      VertexConsumer vertices,
      PoseStack.Pose pose,
      Vec3 base,
      Vec3 end,
      Vec3 across,
      Vec3 normal,
      int light) {
    // The pin stays visible when the end link is edge-on.
    Vec3 halfWidth = across.scale(0.012);
    int steel = 0xff56616c;
    vertex(vertices, pose, base.add(halfWidth), normal, steel, light);
    vertex(vertices, pose, end.add(halfWidth), normal, steel, light);
    vertex(vertices, pose, end.subtract(halfWidth), normal, steel, light);
    vertex(vertices, pose, base.subtract(halfWidth), normal, steel, light);
  }

  private static int light(Vec3 point) {
    return LevelRenderer.getLightColor(level, BlockPos.containing(point));
  }

  private static void vertex(
      VertexConsumer output, PoseStack.Pose pose, Vec3 point, Vec3 normal, int shade, int light) {
    output
        .addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
        .setColor(shade)
        .setUv(0.5F, 0.5F)
        .setOverlay(OverlayTexture.NO_OVERLAY)
        .setLight(light)
        .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
  }

  record Frame(
      HookNetwork.Snapshot snapshot, HookVisualTrack motion, long tick, long handSwapTick) {}

  private record HandSocket(
      int owner, InteractionHand hand, Vector4f clip, float depth, long tick, float weight) {}
}
