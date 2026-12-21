package io.github.alittlemorecraft.endurance.rope;

import java.util.ArrayList;
import java.util.List;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.element.PonderSceneElement;
import net.createmod.ponder.api.level.PonderLevel;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.PonderStoryBoard;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.foundation.PonderIndex;
import net.createmod.ponder.foundation.PonderScene;
import net.createmod.ponder.foundation.element.PonderElementBase;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class RopeLessons implements PonderPlugin {
  private static final Vec3 OUT = new Vec3(0, 0, -1);
  private static final Vec3 KNOT = new Vec3(3.5, 3.75, 3.925);
  private static final Vec3 EYE = new Vec3(4.5, 2.63, 2 - PitonBlock.DEPTH);
  private static final Vec3 GRIP = EYE.add(0, -2, 0);
  private static final Vec3 SECOND = EYE.add(-2.15, -.77, 0);
  private static final Vec3 DROP = new Vec3(3.5, 1.33, 1.88);
  private static final Vec3 TIP = new Vec3(3.5, 3.08, 2.46);

  static void register() {
    PonderIndex.addPlugin(new RopeLessons());
  }

  @Override
  public String getModId() {
    return "endurance";
  }

  @Override
  public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
    PonderStoryBoard rope = RopeLessons::cast;
    PonderStoryBoard piton = RopeLessons::piton;
    PonderStoryBoard ring = RopeLessons::redirect;
    lessons(helper, RopeItems.ROPE.getId(), rope, piton, ring);
    lessons(helper, RopeItems.ANCHOR.getId(), piton, ring, rope);
    lessons(helper, RopeItems.RING.getId(), ring, piton, rope);
  }

  private static void lessons(
      PonderSceneRegistrationHelper<ResourceLocation> helper,
      ResourceLocation item,
      PonderStoryBoard... lessons) {
    for (var lesson : lessons) helper.addStoryBoard(item, "rope_cliff", lesson);
  }

  private enum Lesson {
    ROPE,
    PITON,
    RING
  }

  private static void begin(SceneBuilder scene, SceneBuildingUtil util, Lesson lesson) {
    scene.configureBasePlate(0, 0, 7);
    scene.scaleSceneView(.84f);
    scene.world().showSection(util.select().everywhere(), Direction.DOWN);
    scene.idle(12);
    scene.addInstruction(s -> s.addElement(new Strand(s, lesson)));
  }

  private static void cast(SceneBuilder scene, SceneBuildingUtil util) {
    scene.title("rope_cast", "Getting rope over a ledge");
    begin(scene, util, Lesson.ROPE);
    scene
        .overlay()
        .showControls(KNOT, Pointing.RIGHT, 44)
        .rightClick()
        .withItem(new ItemStack(RopeItems.ROPE.get()));
    scene
        .overlay()
        .showText(71)
        .text("Hold Use on the trunk to pay out rope. Allow for the walk to the edge and the drop.")
        .pointAt(KNOT)
        .attachKeyFrame();
    scene.idle(78);
    var end = TIP.add(0, 0, .55);
    scene
        .overlay()
        .showControls(end, Pointing.RIGHT, 45)
        .rightClick()
        .withItem(new ItemStack(RopeItems.ROPE.get()));
    scene
        .overlay()
        .showText(84)
        .text("On solid ground, use spare rope on the loose end to add length.")
        .pointAt(end)
        .attachKeyFrame();
    scene.idle(90);
    scene.overlay().showControls(TIP, Pointing.DOWN, 38).rightClick();
    scene
        .overlay()
        .showText(62)
        .text("Put away spare rope. Use grabs the end. The middle is harder to throw.")
        .pointAt(TIP)
        .attachKeyFrame();
    scene.idle(68);
    scene.overlay().showControls(TIP.add(0, 1, 0), Pointing.RIGHT, 44).leftClick();
    scene
        .overlay()
        .showText(86)
        .text("On the ground, hold Attack and release to throw. More charge uses more stamina.")
        .pointAt(TIP.add(0, 1, 0))
        .attachKeyFrame();
    scene.idle(94);
    scene
        .overlay()
        .showControls(DROP, Pointing.RIGHT, 45)
        .rightClick()
        .withItem(new ItemStack(RopeItems.ROPE.get()));
    scene
        .overlay()
        .showText(84)
        .text("In midair, Use catches the line within two blocks, even with rope in hand.")
        .pointAt(DROP)
        .attachKeyFrame();
    scene.idle(90);
    scene
        .overlay()
        .showControls(DROP, Pointing.RIGHT, 45)
        .leftClick()
        .withItem(new ItemStack(RopeItems.ROPE.get()));
    scene
        .overlay()
        .showText(84)
        .text("While hanging, press Attack with rope on the tip. A helper can feed either end.")
        .pointAt(DROP)
        .attachKeyFrame();
    scene.idle(90);
    scene.overlay().showControls(KNOT, Pointing.DOWN, 54).leftClick();
    scene
        .overlay()
        .showText(92)
        .text("Once everyone lets go, hold Attack at the knot to reel in. Keep holding to untie.")
        .pointAt(KNOT)
        .attachKeyFrame();
    scene.idle(98);
    scene.markAsFinished();
  }

  private static void piton(SceneBuilder scene, SceneBuildingUtil util) {
    scene.title("rope_piton", "Securing rope with iron pitons");
    begin(scene, util, Lesson.PITON);
    scene
        .overlay()
        .showControls(EYE, Pointing.DOWN, 42)
        .rightClick()
        .withItem(new ItemStack(RopeItems.ANCHOR.get()));
    scene
        .overlay()
        .showText(72)
        .text("Use a piton on solid rock. Leave a free block in front of it.")
        .pointAt(EYE)
        .attachKeyFrame();
    scene.idle(78);
    scene
        .overlay()
        .showControls(EYE, Pointing.DOWN, 44)
        .rightClick()
        .withItem(new ItemStack(RopeItems.ROPE.get()));
    scene
        .overlay()
        .showText(68)
        .text("Hold Use with rope on the eye. Pay out enough to reach the next piton.")
        .pointAt(EYE)
        .attachKeyFrame();
    scene.idle(74);
    scene.overlay().showControls(GRIP, Pointing.RIGHT, 42).rightClick();
    scene
        .overlay()
        .showText(76)
        .text(
            "Use grabs the rope. Carry it within 1.5 blocks of the spot, even in Creative flight.")
        .pointAt(GRIP)
        .attachKeyFrame();
    scene.idle(82);
    scene
        .overlay()
        .showControls(SECOND, Pointing.DOWN, 50)
        .leftClick()
        .withItem(new ItemStack(RopeItems.ANCHOR.get()));
    scene
        .overlay()
        .showText(92)
        .text("Press Attack on rock with a second piton. Fixing the rope costs stamina.")
        .pointAt(SECOND)
        .attachKeyFrame();
    scene.idle(98);
    scene
        .overlay()
        .showText(84)
        .text("Move to swing. Hold Climb (Shift by default) and move along the rope to cross.")
        .pointAt(EYE.lerp(SECOND, .5).add(0, -.96, 0))
        .attachKeyFrame();
    scene.idle(90);
    scene
        .overlay()
        .showControls(SECOND, Pointing.DOWN, 60)
        .leftClick()
        .withItem(new ItemStack(Items.IRON_PICKAXE));
    scene
        .overlay()
        .showText(94)
        .text("Let go with Use. Mine the second piton to free the rope before reeling in.")
        .pointAt(SECOND)
        .attachKeyFrame();
    scene.idle(100);
    var belowEye = EYE.add(0, -.46, 0);
    scene.overlay().showControls(belowEye, Pointing.RIGHT, 60).leftClick();
    scene
        .overlay()
        .showText(98)
        .text("Hold Attack below the first eye to reel in the rope. The piton stays in place.")
        .pointAt(belowEye)
        .attachKeyFrame();
    scene.idle(104);
    scene.markAsFinished();
  }

  private static void redirect(SceneBuilder scene, SceneBuildingUtil util) {
    scene.title("rope_redirect", "Threading a sliding ring");
    begin(scene, util, Lesson.RING);
    scene.overlay().showControls(GRIP, Pointing.RIGHT, 42).rightClick();
    scene
        .overlay()
        .showText(76)
        .text("Grab the middle of the rope with Use. A ring cannot hold a loose end.")
        .pointAt(GRIP)
        .attachKeyFrame();
    scene.idle(82);
    scene
        .overlay()
        .showControls(SECOND, Pointing.DOWN, 50)
        .leftClick()
        .withItem(new ItemStack(RopeItems.RING.get()));
    scene
        .overlay()
        .showText(92)
        .text("Select a ring. Press Attack on rock within 1.5 blocks. You need slack and stamina.")
        .pointAt(SECOND)
        .attachKeyFrame();
    scene.idle(98);
    var tail = SECOND.add(0, -1, 0);
    scene.overlay().showControls(tail, Pointing.RIGHT, 38).rightClick();
    scene
        .overlay()
        .showText(84)
        .text(
            "Press Use on your span to let go. A pull or a hanging weight draws rope through the ring.")
        .pointAt(SECOND.add(0, -.45, 0))
        .colored(PonderPalette.GREEN)
        .attachKeyFrame();
    scene.idle(90);
    scene
        .overlay()
        .showText(84)
        .text("While hanging, press Use on another rope or a span beyond the ring to switch grips.")
        .pointAt(EYE.lerp(SECOND, .5).add(0, -.14, 0))
        .attachKeyFrame();
    scene.idle(90);
    scene.overlay().showControls(SECOND, Pointing.DOWN, 52).leftClick();
    scene
        .overlay()
        .showText(94)
        .text("Once everyone lets go, press Attack on the rope at the ring to take it back.")
        .pointAt(SECOND)
        .attachKeyFrame();
    scene.idle(100);
    scene.markAsFinished();
  }

  private static final class Strand extends PonderElementBase implements PonderSceneElement {
    private final PonderScene scene;
    private final Lesson lesson;
    private final int start;

    Strand(PonderScene scene, Lesson lesson) {
      this.scene = scene;
      this.lesson = lesson;
      start = scene.getCurrentTime();
      setVisible(true);
    }

    @Override
    public void renderFirst(
        PonderLevel level, MultiBufferSource buffers, GuiGraphics gui, float partial) {}

    @Override
    public void renderLayer(
        PonderLevel level,
        MultiBufferSource buffers,
        RenderType layer,
        GuiGraphics gui,
        float partial) {}

    @Override
    public void renderLast(
        PonderLevel level, MultiBufferSource buffers, GuiGraphics gui, float partial) {
      double time = scene.getCurrentTime() - start + partial;
      var mesh = RopeRenderer.lesson(buffers, gui.pose());
      switch (lesson) {
        case ROPE -> cliff(mesh, time);
        case PITON -> piton(mesh, time);
        case RING -> fitting(mesh, time, true);
      }
    }

    private static double progress(double time, double start, double duration) {
      return Math.clamp((time - start) / duration, 0, 1);
    }

    private static void piton(RopeMesh mesh, double t) {
      if (t < 18) return;
      if (t >= 152 && t < 522) {
        fitting(mesh, t - 152, false);
        return;
      }
      mesh.fitting(EYE, OUT, false);
      double length = 3 * progress(t, 92, 40) * (1 - progress(t, 543, 62));
      if (length > 0)
        mesh.route(
            List.of(EYE, EYE.add(0, -length, 0)), List.of(new RopeMesh.Eye(0, OUT, false, false)));
    }

    private static void fitting(RopeMesh mesh, double t, boolean ring) {
      mesh.fitting(EYE, OUT, false);
      double release = ring ? 400 : 318;
      double shift = progress(t, 44, 36) * (1 - progress(t, release, 34));
      double drop = ring ? progress(t, 187, 24) * shift : 0;
      double pull = ring ? progress(t, 216, 36) * shift : 0;
      Vec3 middle = GRIP.lerp(SECOND, shift);
      var path = new ArrayList<Vec3>();
      path.add(EYE);
      for (int i = 1; i <= 6; i++) {
        double a = i / 7.;
        double sag = Math.sin(a * Math.PI) * shift * (.96 - .48 * drop - .34 * pull);
        path.add(EYE.lerp(middle, a).add(0, -sag, 0));
      }
      path.add(middle);
      path.add(middle.add(-1.12 * pull, -1 - .39 * drop + .23 * pull, -.55 * pull));
      var anchor = new RopeMesh.Eye(0, OUT, false, false);
      if (t >= 108 && t < release) {
        mesh.fitting(SECOND, OUT, ring);
        boolean reverse = SECOND.subtract(EYE).dot(RopeMesh.thread(OUT, ring)) < 0;
        mesh.route(path, List.of(anchor, new RopeMesh.Eye(path.size() - 2, OUT, ring, reverse)));
      } else mesh.route(path, List.of(anchor));
    }

    private static void cliff(RopeMesh mesh, double t) {
      if (t < 15 || t > 592) return;
      mesh.wrap(new AABB(3, 3, 4, 4, 4, 5), KNOT, OUT);
      double feed = progress(t, 15, 46);
      double extend = progress(t, 99, 34);
      double lift = progress(t, 195, 25);
      double cast = progress(t, 283, 35);
      double lower = progress(t, 447, 32);
      double reel = progress(t, 525, 62);
      var path = new ArrayList<Vec3>();
      path.add(KNOT);
      path.add(new Vec3(3.5, 3.08, 3.46));
      for (int i = 0; i <= 40; i++) {
        double a = i / 40.;
        double coil = Math.sin(Math.PI * a) * (1 - lift);
        path.add(
            new Vec3(
                3.5 + .68 * coil * Math.sin(5 * Math.PI * a),
                3.08 + .045 * coil,
                3.42 - (.41 + .55 * extend) * a + .35 * coil * Math.cos(5 * Math.PI * a)));
      }
      if (lift > 0) {
        double flight = 1 + 1.8 * cast - 4.55 * cast * cast;
        double reach = 1.39 * Math.sin(cast * Math.PI) + .58 * cast;
        Vec3 tip = TIP.add(0, lift * flight - lower, -reach);
        if (cast > .5) {
          double fall = 2 * cast - 1;
          path.add(TIP.lerp(new Vec3(3.5, 3.08, 1.91), Math.min(1, fall * 3)));
          tip = new Vec3(tip.x, tip.y, Math.min(1.91, tip.z));
        }
        path.add(tip);
      }
      double length = 0;
      for (int i = 1; i < path.size(); i++) length += path.get(i - 1).distanceTo(path.get(i));
      double left = length * feed * (1 - reel);
      for (int i = 1; i < path.size(); i++) {
        Vec3 from = path.get(i - 1), to = path.get(i);
        double distance = to.distanceTo(from);
        if (distance > left) {
          path.set(i, from.lerp(to, left / distance));
          path.subList(i + 1, path.size()).clear();
          break;
        }
        left -= distance;
      }
      if (left > 0 || reel < 1) mesh.route(path, List.of());
    }
  }
}
