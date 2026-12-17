package io.github.alittlemorecraft.endurance.movement.glider;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Vector3f;

public final class GliderPatterns {
  static final int PRINTABLE_CANVAS = 2;

  private GliderPatterns() {}

  public static void render(
      ItemStack stack,
      BakedModel model,
      PoseStack.Pose pose,
      MultiBufferSource buffers,
      int light,
      int overlay) {
    if (!(stack.getItem() instanceof GliderItem) || !GliderTiers.builtIn(stack.getItem())) return;
    var patterns = stack.get(DataComponents.BANNER_PATTERNS);
    if (patterns == null || patterns.layers().isEmpty()) return;

    var target =
        new Print(
            patterns,
            pose,
            buffers.getBuffer(RenderType.entityCutout(Sheets.BANNER_SHEET)),
            light,
            overlay);
    for (var quad : model.getQuads(null, null, RandomSource.create(42L), ModelData.EMPTY, null)) {
      var face = quad.getDirection();
      if (quad.getTintIndex() == PRINTABLE_CANVAS) {
        var origin = vertex(quad, 0);
        var right = vertex(quad, 3).sub(origin);
        var down = vertex(quad, 1).sub(origin);
        boolean wing = face.getAxis() == Direction.Axis.Y;
        float height = wing ? .84F : .55F;
        float width = .5F * height * down.length() / right.length();
        target.draw(origin, right, down, (1 - width) / 2, wing ? .08F : .2F, width, height);
      } else if (quad.getTintIndex() == 0
          && face.getAxis() == Direction.Axis.Z
          && quad.getSprite().contents().name().getPath().endsWith("_cloth")) {
        // Both halves of the 16-pixel icon have a clear 3 by 4 panel at row four.
        var origin = vertex(quad, 0);
        var right = vertex(quad, 3).sub(origin);
        var down = vertex(quad, 1).sub(origin);
        target.draw(origin, right, down, 3F / 16, .25F, 3F / 16, .25F);
        target.draw(origin, right, down, 10F / 16, .25F, 3F / 16, .25F);
      }
    }
  }

  private static Vector3f vertex(BakedQuad quad, int index) {
    int[] data = quad.getVertices();
    int offset = index * (data.length / 4);
    return new Vector3f(
        Float.intBitsToFloat(data[offset]),
        Float.intBitsToFloat(data[offset + 1]),
        Float.intBitsToFloat(data[offset + 2]));
  }

  private record Print(
      BannerPatternLayers patterns,
      PoseStack.Pose pose,
      VertexConsumer output,
      int light,
      int overlay) {

    void draw(
        Vector3f origin,
        Vector3f right,
        Vector3f down,
        float x,
        float y,
        float width,
        float height) {
      var normal = new Vector3f(down).cross(right).normalize();
      var point = new Vector3f();
      for (int index = 0; index < Math.min(16, patterns.layers().size()); index++) {
        var layer = patterns.layers().get(index);
        var sprite = Sheets.getBannerMaterial(layer.pattern()).sprite();
        if (sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation())) continue;
        // The front of a vanilla banner occupies a 20 by 40 region in the 64 by 64 sprite.
        for (int corner = 0; corner < 4; corner++) {
          boolean left = corner < 2;
          boolean top = corner == 0 || corner == 3;
          point
              .set(origin)
              .fma(x + (left ? 0 : width), right)
              .fma(y + (top ? 0 : height), down)
              .fma(.0005F + index * .0001F, normal);
          output
              .addVertex(pose, point)
              .setColor(layer.color().getTextureDiffuseColor())
              .setUv(sprite.getU((left ? 1F : 21F) / 64), sprite.getV((top ? 1F : 41F) / 64))
              .setOverlay(overlay)
              .setLight(light)
              .setNormal(pose, normal.x, normal.y, normal.z);
        }
      }
    }
  }
}
