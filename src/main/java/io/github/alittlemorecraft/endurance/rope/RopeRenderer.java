package io.github.alittlemorecraft.endurance.rope;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = "endurance", value = Dist.CLIENT)
final class RopeRenderer implements RopeMesh.Quad {
  private static final ResourceLocation WHITE =
      ResourceLocation.withDefaultNamespace("textures/misc/white.png");
  private static final RenderType MATERIAL = RenderType.entityCutoutNoCull(WHITE);
  private static final RenderType NEAR_CAMERA = RenderType.entityTranslucent(WHITE);
  private VertexConsumer vertices;
  private final List<NearFace> near = new ArrayList<>();
  private final PoseStack.Pose pose;
  private final Vec3 origin;
  private final ClientLevel level;
  private final RopeMesh mesh;

  private record NearFace(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color, int light) {}

  RopeMesh mesh() {
    return mesh;
  }

  private BlockPos at;
  private int light;
  private boolean drawingLine;
  private RopeSelection selection;
  private RopeNetwork.View strand;
  private int opacity = 255;

  private RopeRenderer(
      VertexConsumer vertices, PoseStack.Pose pose, Vec3 origin, ClientLevel level, int light) {
    this.vertices = vertices;
    this.pose = pose;
    this.origin = origin;
    this.level = level;
    this.light = light;
    this.mesh = new RopeMesh(this);
  }

  @SubscribeEvent
  public static void registerModels(ModelEvent.RegisterAdditional event) {
    RopeGearRenderer.register(event);
  }

  @SubscribeEvent
  public static void register(EntityRenderersEvent.RegisterRenderers event) {
    event.registerBlockEntityRenderer(
        RopeItems.EYE.get(),
        context ->
            (eye, partial, stack, buffers, light, overlay) -> {
              var normal =
                  Vec3.atLowerCornerOf(eye.getBlockState().getValue(PitonBlock.FACE).getNormal());
              // A climber can place the eye a few centimetres from the camera.
              var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
              var center = Vec3.atLowerCornerOf(eye.getBlockPos()).add(eye.offset());
              double distance = camera.getPosition().distanceTo(center);
              int alpha = (int) Math.clamp(40 + (distance - .24) * 1000, 40, 255);
              var renderer =
                  new RopeRenderer(
                      buffers.getBuffer(alpha < 255 ? NEAR_CAMERA : MATERIAL),
                      stack.last(),
                      Vec3.ZERO,
                      null,
                      light);
              renderer.opacity = alpha;
              renderer.mesh.fitting(eye.offset(), normal, false);
            });
  }

  @SubscribeEvent
  public static void setup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
    event.enqueueWork(RopeLessons::register);
  }

  static RopeMesh lesson(net.minecraft.client.renderer.MultiBufferSource buffers, PoseStack stack) {
    return new RopeRenderer(
            buffers.getBuffer(MATERIAL),
            stack.last(),
            Vec3.ZERO,
            null,
            net.minecraft.client.renderer.LightTexture.FULL_BRIGHT)
        .mesh;
  }

  static RopeRenderer world(RenderLevelStageEvent event, ClientLevel level) {
    var vertices = Minecraft.getInstance().renderBuffers().bufferSource().getBuffer(MATERIAL);
    return new RopeRenderer(
        vertices, event.getPoseStack().last(), event.getCamera().getPosition(), level, 0);
  }

  void finish() {
    var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
    buffers.endBatch(MATERIAL);
    if (near.isEmpty()) return;
    vertices = buffers.getBuffer(NEAR_CAMERA);
    for (var face : near) {
      light = face.light();
      emit(face.a(), face.b(), face.c(), face.d(), face.color(), true);
    }
    buffers.endBatch(NEAR_CAMERA);
  }

  RopeMesh.Strand line(
      List<Vec3> points,
      RopeNetwork.View line,
      RopeTerrain terrain,
      double grip,
      RopeSelection selection) {
    this.selection = selection;
    if (selection != null)
      line.stoppers().forEach((index, kind) -> selection.stopper(line, kind, points.get(index)));
    var eyes = new ArrayList<RopeMesh.Eye>();
    Vec3 lastPin = null;
    for (var fitting : line.fittings()) {
      var pin = points.get(fitting.index());
      Vec3 normal = Vec3.atLowerCornerOf(fitting.face().getNormal());
      if (fitting.kind() == RopeLine.Kind.KNOT) {
        var pos = fitting.block();
        var shape = level.getBlockState(pos).getShape(level, pos);
        strand = line;
        if (!shape.isEmpty()) mesh.wrap(shape.bounds().move(pos), pin, normal);
        strand = null;
      } else {
        boolean ring = fitting.kind() == RopeLine.Kind.RING;
        boolean old = fitting.kind() == RopeLine.Kind.LEGACY_ANCHOR;
        if (old) {
          pin = pin.add(normal.scale(PitonBlock.DEPTH - .075));
          points.set(fitting.index(), pin);
        }
        if (ring || old) {
          if (selection != null) selection.fitting(line, fitting, pin);
          mesh.fitting(pin, normal, ring);
        }
        boolean reverse =
            lastPin != null && pin.subtract(lastPin).dot(RopeMesh.thread(normal, ring)) < 0;
        eyes.add(new RopeMesh.Eye(fitting.index(), normal, ring, reverse));
      }
      lastPin = pin;
    }
    drawingLine = true;
    strand = line;
    var route = mesh.route(points, eyes, terrain, grip);
    strand = null;
    // Fade the personal clasp with the braid, but never select it as a placed rope.
    mesh.drawTethers(route);
    drawingLine = false;
    return grip < 0 ? null : route;
  }

  @Override
  public void draw(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color) {
    if (level != null
        && (at == null
            || a.x < at.getX()
            || a.x >= at.getX() + 1
            || a.y < at.getY()
            || a.y >= at.getY() + 1
            || a.z < at.getZ()
            || a.z >= at.getZ() + 1)) {
      at = BlockPos.containing(a);
      light = LevelRenderer.getLightColor(level, at);
    }
    // The strand can pass through the eye on a vertical descent. Defer just the
    // nearby faces so switching buffers cannot flush the opaque strand mid-draw.
    boolean fade =
        drawingLine
            && (a.distanceToSqr(origin) < .25
                || b.distanceToSqr(origin) < .25
                || c.distanceToSqr(origin) < .25
                || d.distanceToSqr(origin) < .25);
    if (strand != null && selection != null) selection.strand(strand, a, b, c, d, fade);
    if (fade) {
      near.add(new NearFace(a, b, c, d, color, light));
      return;
    }
    emit(a, b, c, d, color, false);
  }

  private void emit(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color, boolean fade) {
    Vec3 normal = b.subtract(a).cross(d.subtract(a)).normalize();
    vertex(a, normal, color, fade);
    vertex(b, normal, color, fade);
    vertex(c, normal, color, fade);
    vertex(d, normal, color, fade);
  }

  private void vertex(Vec3 point, Vec3 normal, int color, boolean fade) {
    int alpha = opacity;
    if (fade) {
      double t = Math.clamp((point.distanceTo(origin) - .22) / .28, 0, 1);
      alpha = (int) (255 * t * t * (3 - 2 * t));
    }
    vertices
        .addVertex(
            pose,
            (float) (point.x - origin.x),
            (float) (point.y - origin.y),
            (float) (point.z - origin.z))
        .setColor(alpha == 255 ? color : (color & 0xffffff) | (alpha << 24))
        .setUv(.5f, .5f)
        .setOverlay(OverlayTexture.NO_OVERLAY)
        .setLight(light)
        .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
  }
}
