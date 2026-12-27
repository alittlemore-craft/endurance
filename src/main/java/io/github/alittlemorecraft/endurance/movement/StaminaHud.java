package io.github.alittlemorecraft.endurance.movement;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import io.github.alittlemorecraft.endurance.EnduranceMod;
import io.github.alittlemorecraft.endurance.ledge.LedgeClient;
import java.io.DataInputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.joml.Matrix4f;

@EventBusSubscriber(modid = EnduranceMod.MOD_ID, value = Dist.CLIENT)
public final class StaminaHud {
  private static final ResourceLocation ID = StaminaReserve.id("stamina");
  private static final RingColors STAMINA = new RingColors(0xff80d444, 0xffc5ed75, 0xff517542);
  private static final RingColors EXHAUSTED = new RingColors(0xffd85f46, 0xfff89868, 0xff98533c);
  private static final RingColors EXTRA = new RingColors(0xffefbc40, 0xffffe58b, 0xff997437);
  private static final RingColors CLIMB = new RingColors(0xff40dff5, 0xff96f7ff, 0xff32737c);
  private static final int[] HOURGLASS = {255, 66, 36, 24, 24, 36, 66, 255};
  private static final int[] ARROW = {24, 60, 126, 255, 24, 24, 24, 24};
  private static final int[] DOWN = {24, 24, 24, 24, 255, 126, 60, 24};
  private static final int[] UNLOCK = {28, 34, 2, 2, 126, 102, 102, 126};
  private static final RingColors RELEASE = new RingColors(0xffff8c30, 0xffffc370, 0xffa44b26);
  private static final int[] THROW = {0, 252, 192, 160, 144, 136, 4, 2};
  private static final int[] CROSS = {0, 66, 36, 24, 24, 36, 66, 0};
  private static final int OUTLINE = 0xe6192621;
  private static final int EMPTY = 0xde444a3b;
  private static final double TURN = 2 * Math.PI;
  private static final int STEPS = 96;
  private static final Position DEFAULT_POSITION =
      new Position(0.382903981264637, 0.46875, "", "left");
  private static Position position = DEFAULT_POSITION;
  private static WeakReference<LocalPlayer> shownPlayer = new WeakReference<>(null);
  private static final Animation REGULAR = new Animation();
  private static final Animation TEMPORARY = new Animation();

  private StaminaHud() {}

  @SubscribeEvent
  public static void register(RegisterGuiLayersEvent event) {
    position = readPosition();
    event.registerAbove(VanillaGuiLayers.CROSSHAIR, ID, StaminaHud::render);
  }

  private static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
    var minecraft = Minecraft.getInstance();
    var player = minecraft.player;
    if (player == null) {
      shownPlayer.clear();
      return;
    }
    if (minecraft.options.hideGui || player.isSpectator()) return;
    int x = position.center(graphics.guiWidth(), true);
    int y = position.center(graphics.guiHeight(), false);
    var climb = LedgeClient.indicator(player, deltaTracker.getGameTimeDeltaPartialTick(false));
    var rope = io.github.alittlemorecraft.endurance.rope.RopeClient.indicator(player);
    if (rope != null)
      drawIndicator(
          graphics,
          graphics.guiWidth() - x,
          y,
          rope.fill(),
          rope.release() ? RELEASE : CLIMB,
          rope.release() ? UNLOCK : rope.up() ? ARROW : DOWN);
    else if (climb != null) {
      drawIndicator(
          graphics,
          graphics.guiWidth() - x,
          y,
          climb.fill(),
          climb.blocked() ? EXHAUSTED : climb.preparing() ? EXTRA : CLIMB,
          climb.blocked() ? CROSS : climb.preparing() ? HOURGLASS : ARROW);
    } else {
      double charge =
          io.github.alittlemorecraft.endurance.rope.RopeClient.charge(
              player, deltaTracker.getGameTimeDeltaPartialTick(false));
      if (charge >= 0) drawIndicator(graphics, graphics.guiWidth() - x, y, charge, EXTRA, THROW);
    }
    var reserve = StaminaReserve.get(player);
    if (!reserve.isEnabled()) {
      shownPlayer.clear();
      return;
    }
    double capacity = reserve.maxStamina();
    if (capacity <= 0) return;
    if (player != shownPlayer.get()) {
      shownPlayer = new WeakReference<>(player);
      REGULAR.reset(reserve.stamina());
      TEMPORARY.reset(reserve.extraStamina());
    }
    double ticks = deltaTracker.getRealtimeDeltaTicks();
    REGULAR.update(Math.min(reserve.stamina(), capacity), ticks);
    TEMPORARY.update(reserve.extraStamina(), ticks);
    if (REGULAR.value >= capacity && TEMPORARY.trail <= 0 && !reserve.isDepleted()) return;

    int rings = Math.clamp((int) Math.ceil(capacity / 1000), 1, 3);
    double ringCapacity = Math.max(1000, capacity / rings);
    var vertices = graphics.bufferSource().getBuffer(RenderType.gui());
    var transform = graphics.pose().last().pose();
    for (int ring = 0; ring < rings; ring++) {
      double offset = ring * ringCapacity;
      drawRing(
          vertices,
          transform,
          x,
          y,
          9 + 4.2 * ring,
          (REGULAR.value - offset) / ringCapacity,
          (REGULAR.trail - offset) / ringCapacity,
          (capacity - offset) / ringCapacity,
          reserve.isDepleted() ? EXHAUSTED : STAMINA);
    }
    if (TEMPORARY.trail > 0) {
      int spacing = 26 + 4 * (rings - 1);
      switch (position.extraSide()) {
        case "right" -> x += spacing;
        case "top" -> y -= spacing;
        case "bottom" -> y += spacing;
        default -> x -= spacing;
      }
      drawRing(
          vertices, transform, x, y, 6.4, TEMPORARY.value / 1000, TEMPORARY.trail / 1000, 1, EXTRA);
      if (TEMPORARY.trail > 1000) {
        drawRing(
            vertices,
            transform,
            x,
            y,
            10.6,
            (TEMPORARY.value - 1000) / 1000,
            (TEMPORARY.trail - 1000) / 1000,
            1,
            EXTRA);
      }
    }
    graphics.flush();
  }

  private static void drawIndicator(
      GuiGraphics graphics, int x, int y, double fill, RingColors colors, int[] glyph) {
    var vertices = graphics.bufferSource().getBuffer(RenderType.gui());
    var transform = graphics.pose().last().pose();
    drawRing(vertices, transform, x, y, 9, fill, fill, 1, colors);
    for (int border = 1; border >= 0; border--) {
      int color = border == 1 ? 0xff192621 : 0xffffffff;
      for (int row = 0; row < glyph.length; row++) {
        for (int col = 0; col < 8; col++) {
          if ((glyph[row] & 1 << col) == 0) continue;
          int left = x + col - 4 - border;
          int top = y + row - 4 - border;
          int size = 1 + border * 2;
          vertices.addVertex(transform, left, top, 0).setColor(color);
          vertices.addVertex(transform, left, top + size, 0).setColor(color);
          vertices.addVertex(transform, left + size, top + size, 0).setColor(color);
          vertices.addVertex(transform, left + size, top, 0).setColor(color);
        }
      }
    }
    graphics.flush();
  }

  private static Position readPosition() {
    var legacyFile = FMLPaths.GAMEDIR.get().resolve("paragliderSettings.nbt");
    if (!Files.isRegularFile(legacyFile)) return DEFAULT_POSITION;
    try (var input = new DataInputStream(Files.newInputStream(legacyFile))) {
      var saved = NbtIo.read(input, NbtAccounter.create(16 * 1024));
      var placement = saved.getCompound("");
      var proportions = placement.getCompound("screen_proportion");
      var anchored = placement.getCompound("anchored");
      var coordinates = anchored.isEmpty() ? proportions : anchored;
      String extraSide = saved.getString("extra_wheel_attachment");
      if (!coordinates.contains("x", Tag.TAG_ANY_NUMERIC)
          || !coordinates.contains("y", Tag.TAG_ANY_NUMERIC)) {
        return new Position(DEFAULT_POSITION.x(), DEFAULT_POSITION.y(), "", extraSide);
      }
      double x = coordinates.getDouble("x");
      double y = coordinates.getDouble("y");
      if (Double.isFinite(x) && Double.isFinite(y)) {
        return new Position(x, y, anchored.getString("anchor"), extraSide);
      }
    } catch (IOException | RuntimeException failure) {
      LogUtils.getLogger().warn("Could not read the previous stamina display position", failure);
    }
    return DEFAULT_POSITION;
  }

  private record Position(double x, double y, String anchor, String extraSide) {
    private int center(int size, boolean horizontal) {
      double offset = horizontal ? x : y;
      if (anchor.isEmpty()) return (int) Math.round(size * Math.clamp(offset, 0, 1));
      char low = horizontal ? 'l' : 'u';
      char high = horizontal ? 'r' : 'd';
      double origin = anchor.indexOf(low) >= 0 ? 0 : anchor.indexOf(high) >= 0 ? size : size / 2.0;
      return (int) Math.round(Math.clamp(origin + offset, 0, size));
    }
  }

  private static void drawRing(
      VertexConsumer vertices,
      Matrix4f transform,
      int x,
      int y,
      double radius,
      double value,
      double trail,
      double capacity,
      RingColors colors) {
    double inner = radius - 1.45;
    double outer = radius + 1.45;
    double end = Math.clamp(capacity, 0, 1);
    double filled = Math.clamp(value, 0, end);
    double trailing = Math.clamp(trail, filled, end);
    arc(vertices, transform, x, y, inner - 0.65, outer + 0.65, 0, end, OUTLINE, OUTLINE);
    arc(vertices, transform, x, y, inner, outer, trailing, end, EMPTY, EMPTY);
    arc(vertices, transform, x, y, inner, outer, filled, trailing, colors.trail(), colors.trail());
    arc(vertices, transform, x, y, inner, outer, 0, filled, colors.fill(), colors.edge());
  }

  private static void arc(
      VertexConsumer vertices,
      Matrix4f transform,
      int x,
      int y,
      double inner,
      double outer,
      double start,
      double end,
      int color,
      int edge) {
    if (end <= start) return;
    int slices = (int) Math.ceil((end - start) * STEPS);
    double step = (end - start) * TURN / slices;
    double angle = start * TURN;
    double sin = Math.sin(angle);
    double cos = Math.cos(angle);
    for (int i = 0; i < slices; i++) {
      double next = angle + step;
      double nextSin = Math.sin(next);
      double nextCos = Math.cos(next);
      vertices
          .addVertex(transform, (float) (x + outer * sin), (float) (y - outer * cos), 0)
          .setColor(edge);
      vertices
          .addVertex(transform, (float) (x + inner * sin), (float) (y - inner * cos), 0)
          .setColor(color);
      vertices
          .addVertex(transform, (float) (x + inner * nextSin), (float) (y - inner * nextCos), 0)
          .setColor(color);
      vertices
          .addVertex(transform, (float) (x + outer * nextSin), (float) (y - outer * nextCos), 0)
          .setColor(edge);
      angle = next;
      sin = nextSin;
      cos = nextCos;
    }
  }

  private record RingColors(int fill, int edge, int trail) {}

  private static final class Animation {
    private double value;
    private double trail;

    private void reset(double target) {
      value = target;
      trail = target;
    }

    private void update(double target, double elapsed) {
      value = approach(value, target, elapsed, 1.8);
      trail = Math.max(value, approach(trail, target, elapsed, 5));
    }

    private static double approach(double value, double target, double elapsed, double duration) {
      double difference = value - target;
      if (Math.abs(difference) < 0.5) return target;
      return target + difference * Math.exp(-elapsed / duration);
    }
  }
}
