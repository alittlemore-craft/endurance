package io.github.alittlemorecraft.endurance.rope;

import static io.github.alittlemorecraft.endurance.rope.LessonClimber.ease;

import io.github.alittlemorecraft.endurance.rope.LessonClimber.Body;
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
import net.minecraft.util.Mth;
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
    ClimbingLessons.register(helper);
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
    scene.scaleSceneView(lesson == Lesson.ROPE ? .89f : .96f);
    scene.world().showSection(util.select().everywhere(), Direction.DOWN);
    scene.idle(12);
    scene.addInstruction(s -> s.addElement(new Strand(s, lesson)));
  }

  private static void cast(SceneBuilder scene, SceneBuildingUtil util) {
    scene.title("rope_cast", "Getting rope over a ledge");
    begin(scene, util, Lesson.ROPE);
    scene
        .overlay()
        .showControls(KNOT.add(0, 1.16, 0), Pointing.DOWN, 44)
        .rightClick()
        .withItem(new ItemStack(RopeItems.ROPE.get()));
    scene
        .overlay()
        .showText(63)
        .text("Hold Use on the trunk to pay out rope. Allow for the walk to the edge and the drop.")
        .pointAt(KNOT)
        .attachKeyFrame();
    scene.idle(78);
    var end = TIP.add(0, 0, .55);
    scene
        .overlay()
        .showControls(end.add(0, 1.76, 0), Pointing.DOWN, 45)
        .rightClick()
        .withItem(new ItemStack(RopeItems.ROPE.get()));
    scene
        .overlay()
        .showText(76)
        .text("On solid ground, use spare rope on the loose end to add length.")
        .pointAt(end)
        .attachKeyFrame();
    scene.idle(90);
    scene.overlay().showControls(TIP.add(0, 1.76, 0), Pointing.DOWN, 38).rightClick();
    scene
        .overlay()
        .showText(54)
        .text("Put away spare rope. Use grabs the end. The middle is harder to throw.")
        .pointAt(TIP.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(68);
    scene.overlay().showControls(TIP.add(0, 1.76, 0), Pointing.DOWN, 44).leftClick();
    scene
        .overlay()
        .showText(78)
        .text("On the ground, hold Attack and release to throw. More charge uses more stamina.")
        .pointAt(TIP.add(0, 1, 0))
        .attachKeyFrame();
    scene.idle(94);
    scene
        .overlay()
        .showControls(DROP.add(1.6, .68, 0), Pointing.DOWN, 45)
        .rightClick()
        .withItem(new ItemStack(RopeItems.ROPE.get()));
    scene
        .overlay()
        .showText(76)
        .text(
            "Use grabs the rope within 2 blocks, even with rope in hand. In fast free fall the first grab reaches 3 blocks.")
        .pointAt(DROP.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(90);
    scene
        .overlay()
        .showControls(DROP.add(1.6, .68, 0), Pointing.DOWN, 45)
        .leftClick()
        .withItem(new ItemStack(RopeItems.ROPE.get()));
    scene
        .overlay()
        .showText(76)
        .text("While hanging, press Attack with rope on the tip. A helper can feed either end.")
        .pointAt(DROP.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(180);
    scene.overlay().showControls(KNOT.add(0, 1.16, 0), Pointing.DOWN, 54).leftClick();
    scene
        .overlay()
        .showText(84)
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
        .showText(64)
        .text("Use a piton on solid rock. Leave a free block in front of it.")
        .pointAt(EYE.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(78);
    scene
        .overlay()
        .showControls(EYE, Pointing.DOWN, 44)
        .rightClick()
        .withItem(new ItemStack(RopeItems.ROPE.get()));
    scene
        .overlay()
        .showText(60)
        .text("Hold Use with rope on the eye. Pay out enough to reach the next piton.")
        .pointAt(EYE.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(74);
    scene.overlay().showControls(GRIP.add(0, .63, 0), Pointing.DOWN, 42).rightClick();
    scene
        .overlay()
        .showText(68)
        .text(
            "Use grabs the rope. Carry it within 1.5 blocks of the spot, even in Creative flight.")
        .pointAt(GRIP.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(82);
    scene
        .overlay()
        .showControls(SECOND.add(0, .5, 0), Pointing.DOWN, 50)
        .leftClick()
        .withItem(new ItemStack(RopeItems.ANCHOR.get()));
    scene
        .overlay()
        .showText(84)
        .text("Press Attack on rock with a second piton. Fixing the rope costs stamina.")
        .pointAt(SECOND.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(98);
    scene
        .overlay()
        .showText(76)
        .text("Move to swing. Hold Climb (Shift by default) and move along the rope to cross.")
        .pointAt(EYE.lerp(SECOND, .5).add(0, -.96, 0))
        .attachKeyFrame();
    scene.idle(90);
    scene
        .overlay()
        .showControls(SECOND.add(0, .5, 0), Pointing.DOWN, 60)
        .leftClick()
        .withItem(new ItemStack(Items.IRON_PICKAXE));
    scene
        .overlay()
        .showText(86)
        .text("Let go with Use. Mine the second piton from a foothold or in Creative flight.")
        .pointAt(SECOND.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(100);
    var belowEye = EYE.add(0, -.46, 0);
    scene.overlay().showControls(belowEye.add(0, .63, 0), Pointing.DOWN, 60).leftClick();
    scene
        .overlay()
        .showText(90)
        .text("Hold Attack below the first eye to reel in the rope. The piton stays in place.")
        .pointAt(belowEye)
        .attachKeyFrame();
    scene.idle(104);
    scene.markAsFinished();
  }

  private static void redirect(SceneBuilder scene, SceneBuildingUtil util) {
    scene.title("rope_redirect", "Threading a sliding ring");
    begin(scene, util, Lesson.RING);
    scene.overlay().showControls(GRIP.add(0, .63, 0), Pointing.DOWN, 42).rightClick();
    scene
        .overlay()
        .showText(68)
        .text("Grab the middle of the rope with Use. A ring cannot hold a loose end.")
        .pointAt(GRIP.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(82);
    scene
        .overlay()
        .showControls(SECOND.add(0, .5, 0), Pointing.DOWN, 50)
        .leftClick()
        .withItem(new ItemStack(RopeItems.RING.get()));
    scene
        .overlay()
        .showText(84)
        .text("Select a ring. Press Attack on rock within 1.5 blocks. You need slack and stamina.")
        .pointAt(SECOND.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(98);
    var tail = SECOND.add(0, -1, 0);
    scene.overlay().showControls(tail.add(0, 1.33, 0), Pointing.DOWN, 38).rightClick();
    scene
        .overlay()
        .showText(76)
        .text(
            "Press Use on your span to let go. A pull or a hanging weight draws rope through the"
                + " ring.")
        .pointAt(SECOND.add(0, -.45, 0))
        .colored(PonderPalette.GREEN)
        .attachKeyFrame();
    scene.idle(90);
    scene
        .overlay()
        .showText(76)
        .text("While hanging, press Use on another rope or a span beyond the ring to switch grips.")
        .pointAt(EYE.lerp(SECOND, .5).add(0, -.14, 0))
        .attachKeyFrame();
    scene.idle(90);
    scene.overlay().showControls(SECOND.add(0, .5, 0), Pointing.DOWN, 52).leftClick();
    scene
        .overlay()
        .showText(86)
        .text(
            "Once everyone lets go, attack the rope at the ring to recover it. Here the climber flies in Creative.")
        .pointAt(SECOND.add(0, .23, 0))
        .attachKeyFrame();
    scene.idle(100);
    scene.markAsFinished();
  }

  private static final class Strand extends PonderElementBase implements PonderSceneElement {
    private final LessonClimber climber = new LessonClimber();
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
        case ROPE -> cliff(mesh, time, gui, buffers);
        case PITON -> piton(mesh, time, gui, buffers);
        case RING -> fitting(mesh, time, true, gui, buffers);
      }
    }

    private static double progress(double time, double start, double duration) {
      return Math.clamp((time - start) / duration, 0, 1);
    }

    private void piton(RopeMesh mesh, double t, GuiGraphics gui, MultiBufferSource buffers) {
      if (t >= 152 && t < 522) {
        fitting(mesh, t - 152, false, gui, buffers);
        return;
      }
      if (t >= 18) mesh.fitting(EYE, OUT, false);
      double length = 3 * progress(t, 92, 40) * (1 - progress(t, 543, 62));
      if (length > 0)
        mesh.route(
            List.of(EYE, EYE.add(0, -length, 0)), List.of(new RopeMesh.Eye(0, OUT, false, false)));
      double feed = ease(t, 92, 60);
      double pull = ease(t, 522, 35);
      double drive = ease(t, 9, 9);
      double stroke = Math.sin(t * .29);
      double working =
          ease(t, 70, 10) * (1 - ease(t, 136, 16)) + ease(t, 522, 25) * (1 - ease(t, 590, 17));
      Vec3 grip = EYE.lerp(GRIP, feed * (1 - pull));
      Vec3 waist = grip.add(.254, -.65 + .046 * stroke * working, -.39);
      var body =
          new Body(waist, false, .07 + .09 * drive, .16 * working * stroke, -.32 + .74 * working);
      Vec3 right =
          body.point(-.34, .36, .20)
              .lerp(grip, drive)
              .add(0, -Math.min(length, working * (.18 + .16 * stroke)), 0);
      Vec3 left =
          body.point(.24, .19 + .14 * stroke, .21)
              .lerp(grip.add(.05, -.2, .02), ease(t, 75, 19) * (1 - ease(t, 93, 16)));
      climber.draw(
          gui.pose(),
          buffers,
          body,
          left,
          right,
          body.hangingFoot(1, stroke, .44),
          body.hangingFoot(-1, stroke, .44));
    }

    private void fitting(
        RopeMesh mesh, double t, boolean ring, GuiGraphics gui, MultiBufferSource buffers) {
      mesh.fitting(EYE, OUT, false);
      double release = ring ? 400 : 318;
      double shift = ease(t, 42, 44) * (1 - ease(t, release, 34));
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

      double crossing =
          ring ? ease(t, 274, 55) - ease(t, 344, 48) : ease(t, 180, 54) - ease(t, 246, 47);
      double index = 7 - 5.5 * crossing;
      double reach = ease(crossing, 0, .12);
      double swing = Math.sin(crossing * 7 * Math.PI);
      double insert = ease(t, 85, 18) - ease(t, 113, 18);
      double take = ease(t, release - 9, 9) - ease(t, release, 12);
      double work = insert + take;
      // Both the mesh and the palms sample this deformed span. Show the pull on
      // the free side of a ring before reaching back across it.
      Vec3 grip = sample(path, index);
      double transfer = ring ? ease(t, 192, 20) - ease(t, 247, 25) : 0;
      Vec3 tail = sample(path, 7.49);
      grip = grip.lerp(tail, transfer);
      Vec3 waist = grip.add(.255 * (1 - reach) + .047 * swing, -.65 - .08 * reach, -.37);
      // In creative flight the climber can remove the fitting after letting go.
      // Let the loose span fall away independently before returning to the first eye.
      double unload = ease(t, release - 21, 10);
      double fly = ease(t, release + 17, 35);
      double glide = Math.sin(Math.PI * fly);
      if (unload > 0) {
        Vec3 free = SECOND.lerp(GRIP, fly).add(.255, -.65 + .21 * glide, -.37 - .24 * glide);
        waist = waist.lerp(free, unload);
      }
      var body =
          new Body(
              waist,
              false,
              .075 + .08 * work + .28 * glide,
              -.16 + .24 * swing + .33 * work + 1.19 * glide,
              -.31 + .28 * transfer + .53 * glide);
      Vec3 rest = body.point(.28, .14, .15);
      Vec3 right = grip.add(0, .05 * work, -.19 * Math.sin(Math.PI * work));
      Vec3 left = rest.lerp(grip.add(.12, .09, 0), work).lerp(sample(path, 7.29), transfer);
      if (unload > 0) {
        left = left.lerp(rest.lerp(body.point(.39, .32, .08), glide), unload);
        Vec3 reachBack =
            body.point(-.3, .13, .15)
                .lerp(SECOND, take)
                .lerp(body.point(-.29, .46, .36), glide)
                .lerp(GRIP, ease(fly, .77, .23));
        right = right.lerp(reachBack, unload);
      }
      var holds = spanGrips(path, index);
      climber.draw(
          gui.pose(),
          buffers,
          body,
          left.lerp(holds.left(), reach),
          right.lerp(holds.right(), reach),
          body.hangingFoot(1, swing, .52 + transfer).add(-.25 * glide, .09 * glide, 0),
          body.hangingFoot(-1, swing, .52 + transfer).add(-.15 * glide, .04 * glide, 0));
    }

    private static RopeGrips spanGrips(List<Vec3> path, double index) {
      // Walk the palms one at a time. One hand stays on its material point
      // even when the climber reverses direction.
      double phase = (7 - index) / .55;
      double a = 7, b = 6.35;
      for (int i = 0; i < 10; i++) {
        double advance = ease(phase, i, 1);
        if ((i & 1) == 0) a -= 1.1 * advance;
        else b -= 1.1 * advance;
      }
      double stroke = Math.sin(Math.PI * phase);
      return new RopeGrips(
          sample(path, b).add(0, 0, .13 * Math.min(0, stroke)),
          sample(path, a).add(0, 0, -.13 * Math.max(0, stroke)));
    }

    private static Vec3 sample(List<Vec3> path, double index) {
      int i = (int) index;
      return path.get(i).lerp(path.get((int) Math.ceil(index)), index - i);
    }

    private void cliff(RopeMesh mesh, double t, GuiGraphics gui, MultiBufferSource buffers) {
      if (t >= 15 && t <= 682) castLine(mesh, t);
      if (t >= 310 && t < 600) {
        double leap = ease(t, 310, 20);
        double fall = progress(t, 320, 30);
        double drop = ease(t, 447, 32);
        double grasp = ease(t, 342, 8);
        double rise = ease(t, 492, 66);
        double mantle = ease(t, 553, 26);
        double step = ease(t, 574, 26);
        double stroke = rise * 8 * Math.PI;
        double swing = Mth.lerp(ease(t, 488, 10), Math.sin((t - 350) * .17), Math.sin(stroke));
        double plant = ease(t, 549, 13);
        double push = plant * (1 - step);
        Vec3 grip = DROP.add(0, -drop + 2.55 * rise, 0);
        Vec3 waist =
            new Vec3(
                3.18 + .32 * (leap - step),
                3.62
                    + .29 * Math.sin(Math.PI * leap)
                    - 3.02 * fall * fall
                    - drop
                    + 2.55 * rise
                    + 1.47 * mantle,
                2.74 - 1.22 * leap + 1.06 * ease(t, 564, 16) + .93 * step);
        var body =
            new Body(
                waist,
                false,
                .09 + .4 * push,
                .15 * swing * leap,
                .15 - .38 * grasp * (1 - plant) + .21 * push);
        double reach = ease(t, 310, 12);
        double lift = Math.sin(stroke) * .16;
        Vec3 left =
            body.point(.31, .13, .14)
                .lerp(body.point(.32, .58 + .21 * leap, .22), reach)
                .lerp(
                    grip.add(
                        .12 * Math.max(0, Math.cos(stroke)) * Math.sin(Math.PI * rise),
                        .17 + lift,
                        0),
                    grasp);
        Vec3 right =
            body.point(-.31, .15, .16)
                .lerp(body.point(-.35, .56 + .22 * leap, .21), reach)
                .lerp(
                    grip.add(
                        -.12 * Math.max(0, -Math.cos(stroke)) * Math.sin(Math.PI * rise), -lift, 0),
                    grasp);
        double feed = ease(t, 426, 16) - ease(t, 481, 12);
        right = right.lerp(body.point(-.23, .34 + .16 * swing, .28), feed * .83);
        left = left.lerp(new Vec3(3.78, 3.08, 2.18), plant);
        right = right.lerp(new Vec3(3.22, 3.08, 2.18), ease(t, 553, 11));
        double release = ease(t, 561, 14);
        double stride = Math.sin(2 * Math.PI * step);
        climber.draw(
            gui.pose(),
            buffers,
            body,
            left.lerp(body.point(.31, .13, .14 + .2 * stride), release),
            right.lerp(body.point(-.31, .15, .16 - .2 * stride), release),
            castFoot(body, 1, leap, swing, stride, t),
            castFoot(body, -1, leap, swing, stride, t));
        return;
      }
      double walk = t < 310 ? ease(t, 40, 54) : 0;
      double stride = Math.sin(walk * 4 * Math.PI);
      double extend = ease(t, 99, 34);
      double lift = ease(t, 195, 25);
      double crouch = ease(t, 155, 31) - lift;
      double charge = ease(t, 239, 33);
      double throwEnd = ease(t, 272, 11);
      double settle = ease(t, 283, 23);
      double reel = ease(t, 607, 12) * (1 - ease(t, 670, 14));
      double stroke = Math.sin(t * .37);
      Vec3 waist =
          new Vec3(
              3.18 - .15 * crouch + .04 * stride,
              3.62 - .18 * crouch - .035 * Math.abs(stride),
              3.51 - .62 * walk - .15 * settle);
      boolean outward = t >= 79 && t < 310;
      double turn = Math.PI * (ease(t, 53, 34) - ease(t, 295, 15));
      double lean =
          .09 + .48 * crouch + .1 * extend * walk - .24 * charge + .47 * throwEnd - .28 * settle;
      var body =
          new Body(
              waist,
              false,
              lean,
              turn
                  + .15 * stride
                  - .23 * (charge - throwEnd)
                  + .22 * (throwEnd - settle)
                  + .13 * reel * stroke,
              outward
                  ? .43 + .53 * crouch - .66 * charge + .47 * throwEnd
                  : .15 + .18 * reel * stroke);
      Vec3 left = body.point(.31, .13, .14);
      Vec3 right = body.point(-.31, .15, .16);
      if (outward) {
        double grab = ease(t, 168, 25);
        Vec3 throwGrip = t < 283 ? castTip(t) : body.point(-.31, .5, .4);
        right = right.lerp(throwGrip, grab * (1 - settle));
        left = body.point(.31, .18 + .18 * charge, .26 - .38 * throwEnd + .21 * settle);
      } else {
        double tie = ease(t, 3, 12) * (1 - ease(t, 40, 20));
        left = left.lerp(KNOT.add(0, -.19 * (1 + stroke) * reel, 0), tie + reel);
        right = right.lerp(body.point(-.14, .26 + .17 * stroke, .26 + .13 * stroke), tie + reel);
      }
      climber.draw(
          gui.pose(),
          buffers,
          body,
          left,
          right,
          body.hip(1).add(0, 3 - waist.y + .13 * Math.max(0, stride), -.14 * stride),
          body.hip(-1).add(0, 3 - waist.y + .13 * Math.max(0, -stride), .14 * stride));
    }

    private static Vec3 castFoot(
        Body body, int side, double leap, double swing, double stride, double t) {
      double plant = ease(t, side > 0 ? 562 : 569, 12);
      Vec3 landing =
          body.hip(side)
              .add(0, 3 - body.waist().y + .14 * Math.max(0, side * stride), -.16 * side * stride);
      return body.hip(side)
          .add(0, -.62, 0)
          .lerp(body.hangingFoot(side, swing, .68), leap)
          .lerp(landing, plant)
          .add(0, .19 * Math.sin(plant * Math.PI), 0);
    }

    private static Vec3 castTip(double t) {
      double lift = ease(t, 195, 25);
      double windup = ease(t, 239, 33) - ease(t, 272, 11);
      double flight = progress(t, 283, 35);
      double lower = ease(t, 447, 32);
      double reach = 1.39 * Math.sin(flight * Math.PI) + .58 * flight;
      return TIP.add(
          0,
          lift * (1 + 1.8 * flight - 4.55 * flight * flight) + .24 * windup - lower,
          .55 * (1 - ease(t, 99, 34)) + .38 * windup - reach);
    }

    private static void castLine(RopeMesh mesh, double t) {
      mesh.wrap(new AABB(3, 3, 4, 4, 4, 5), KNOT, OUT);
      double feed = progress(t, 15, 46);
      double extend = ease(t, 99, 34);
      double lift = ease(t, 195, 25);
      double cast = progress(t, 283, 35);

      double reel = progress(t, 615, 62);
      var path = new ArrayList<Vec3>();
      path.add(KNOT);
      path.add(new Vec3(3.5, 3.08, 3.46));
      for (int i = 0; i <= 40; i++) {
        double a = i / 40.;
        double coil = Math.sin(Math.PI * a) * (1 - lift);
        path.add(
            new Vec3(
                3.5 + .27 * coil * (1 + Math.sin(5 * Math.PI * a)),
                3.08 + .045 * coil,
                3.42 - (.41 + .55 * extend) * a + .35 * coil * Math.cos(5 * Math.PI * a)));
      }
      if (lift > 0) {
        Vec3 tip = castTip(t);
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
