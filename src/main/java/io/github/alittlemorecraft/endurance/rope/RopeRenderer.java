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
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = "endurance", value = Dist.CLIENT)
final class RopeRenderer implements RopeMesh.Quad {
  private static final RenderType MATERIAL =
      RenderType.entityCutoutNoCull(
          ResourceLocation.withDefaultNamespace("textures/misc/white.png"));
  private final VertexConsumer vertices;
  private final PoseStack.Pose pose;
  private final Vec3 origin;
  private final ClientLevel level;
  private final RopeMesh mesh;
  private BlockPos at;
  private int light;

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
  public static void register(EntityRenderersEvent.RegisterRenderers event) {
    event.registerBlockEntityRenderer(
        RopeItems.EYE.get(),
        context ->
            (eye, partial, stack, buffers, light, overlay) -> {
              var normal =
                  Vec3.atLowerCornerOf(eye.getBlockState().getValue(PitonBlock.FACE).getNormal());
              var renderer =
                  new RopeRenderer(
                      buffers.getBuffer(MATERIAL), stack.last(), Vec3.ZERO, null, light);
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
    Minecraft.getInstance().renderBuffers().bufferSource().endBatch(MATERIAL);
  }

  RopeMesh.Strand line(
      List<Vec3> points, List<RopeNetwork.Fitting> fittings, RopeTerrain terrain, double grip) {
    var eyes = new ArrayList<RopeMesh.Eye>();
    Vec3 lastPin = null;
    for (var fitting : fittings) {
      var pin = points.get(fitting.index());
      Vec3 normal = Vec3.atLowerCornerOf(fitting.face().getNormal());
      if (fitting.kind() == RopeLine.Kind.KNOT) {
        var pos = fitting.block();
        var shape = level.getBlockState(pos).getShape(level, pos);
        if (!shape.isEmpty()) mesh.wrap(shape.bounds().move(pos), pin, normal);
      } else {
        boolean ring = fitting.kind() == RopeLine.Kind.RING;
        boolean old = fitting.kind() == RopeLine.Kind.LEGACY_ANCHOR;
        if (old) {
          pin = pin.add(normal.scale(PitonBlock.DEPTH - .075));
          points.set(fitting.index(), pin);
        }
        if (ring || old) mesh.fitting(pin, normal, ring);
        boolean reverse =
            lastPin != null && pin.subtract(lastPin).dot(RopeMesh.thread(normal, ring)) < 0;
        eyes.add(new RopeMesh.Eye(fitting.index(), normal, ring, reverse));
      }
      lastPin = pin;
    }
    return mesh.route(points, eyes, terrain, grip);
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
    Vec3 normal = b.subtract(a).cross(d.subtract(a)).normalize();
    vertex(a, normal, color);
    vertex(b, normal, color);
    vertex(c, normal, color);
    vertex(d, normal, color);
  }

  private void vertex(Vec3 point, Vec3 normal, int color) {
    vertices
        .addVertex(
            pose,
            (float) (point.x - origin.x),
            (float) (point.y - origin.y),
            (float) (point.z - origin.z))
        .setColor(color)
        .setUv(.5f, .5f)
        .setOverlay(OverlayTexture.NO_OVERLAY)
        .setLight(light)
        .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
  }
}
