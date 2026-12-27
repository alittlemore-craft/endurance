package io.github.alittlemorecraft.endurance.rope;

import static io.github.alittlemorecraft.endurance.rope.LessonClimber.ease;

import io.github.alittlemorecraft.endurance.rope.LessonClimber.Body;
import java.util.ArrayList;
import java.util.List;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.element.PonderSceneElement;
import net.createmod.ponder.api.level.PonderLevel;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.foundation.PonderScene;
import net.createmod.ponder.foundation.element.PonderElementBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredItem;
import org.joml.Quaternionf;

final class ClimbingLessons extends PonderElementBase implements PonderSceneElement {
  private enum Lesson {
    TENSION,
    PICKS,
    TETHER,
    TROLLEY,
    STOPPER
  }

  private static final int STEP = 90;
  private static final Vec3 OUT = new Vec3(0, 0, -1);
  private static final Vec3 HIGH = new Vec3(5.5, 4.1, 4 - PitonBlock.DEPTH);
  private static final Vec3 LOW = new Vec3(1.5, 2.8, HIGH.z);
  private static final Vec3 FIRST_KNOT = HIGH.add(0, -.64, 0);
  private static final Vec3 LAST_KNOT = LOW.add(0, -.42, 0);
  private static final Vec3 END = FIRST_KNOT.add(0, -.89, 0);
  private static final Vec3 MID = HIGH.lerp(LOW, .5);
  private static final Vec3 RIDE = HIGH.lerp(LOW, .17);
  private static final Vec3 PITON = HIGH.add(-1.28, 0, 0);
  private static final Vec3 ARRIVAL = HIGH.lerp(LOW, .81);

  static void register(PonderSceneRegistrationHelper<ResourceLocation> helper) {
    for (var item : List.of(RopeItems.ROPE, RopeItems.ANCHOR, RopeItems.RING)) {
      add(helper, item, Lesson.TENSION);
    }
    for (var item : List.of(RopeItems.PICK, RopeItems.REINFORCED_PICK))
      add(helper, item, Lesson.PICKS);
    for (var item : List.of(RopeItems.TETHER, RopeItems.REINFORCED_TETHER))
      add(helper, item, Lesson.TETHER);
    for (var item : List.of(RopeItems.TROLLEY, RopeItems.REINFORCED_TROLLEY)) {
      add(helper, item, Lesson.TROLLEY);
      add(helper, item, Lesson.TENSION);
    }
    for (var item : List.of(RopeItems.STOPPER, RopeItems.COPPER_STOPPER))
      add(helper, item, Lesson.STOPPER);
  }

  private static void add(
      PonderSceneRegistrationHelper<ResourceLocation> helper,
      DeferredItem<Item> item,
      Lesson lesson) {
    helper.addStoryBoard(
        item.getId(),
        "rope_crossing",
        (scene, util) -> {
          scene.configureBasePlate(0, 0, 7);
          scene.scaleSceneView(lesson == Lesson.PICKS ? 1.02f : .94f);
          if (lesson == Lesson.PICKS) scene.rotateCameraY(-22);
          scene.world().showSection(util.select().everywhere(), Direction.DOWN);
          scene.idle(12);
          scene.addInstruction(s -> s.addElement(new ClimbingLessons(s, lesson, item)));
          switch (lesson) {
            case TENSION -> tension(scene);
            case PICKS -> picks(scene, item);
            case TETHER -> tether(scene, item);
            case TROLLEY -> trolley(scene, item);
            case STOPPER -> stopper(scene, item);
          }
          scene.markAsFinished();
        });
  }

  private static void explain(SceneBuilder scene, Vec3 at, String text) {
    scene.overlay().showText(STEP - 14).text(text).pointAt(at.add(0, .23, 0)).attachKeyFrame();
    scene.idle(STEP);
  }

  private static void use(SceneBuilder scene, Vec3 at, DeferredItem<Item> item) {
    scene
        .overlay()
        .showControls(at.add(0, .52, 0), Pointing.DOWN, 43)
        .rightClick()
        .withItem(item.toStack());
  }

  private static void tension(SceneBuilder scene) {
    scene.title("rope_tension", "Rigging a taut crossing");
    use(scene, FIRST_KNOT, RopeItems.ROPE);
    explain(
        scene, FIRST_KNOT, "Hold Use with rope on the first piton. A trunk or post also works.");
    scene.overlay().showControls(END.add(0, .6, 0), Pointing.DOWN, 40).rightClick();
    explain(
        scene,
        END,
        "Put away spare rope. Press Use on the loose end and walk away to pull it taut.");
    use(scene, FIRST_KNOT.lerp(LAST_KNOT, .5), RopeItems.ROPE);
    explain(
        scene,
        FIRST_KNOT.lerp(LAST_KNOT, .5),
        "Need more length? Select spare rope and hold Use as you walk. Release to stop feeding.");
    scene.overlay().showControls(LAST_KNOT, Pointing.DOWN, 36).rightClick();
    explain(
        scene,
        LAST_KNOT,
        "Tap Use on the second support to tie. A tap away from supports drops the end.");
    explain(
        scene,
        FIRST_KNOT.lerp(LAST_KNOT, .5),
        "Leave a full block of slack for a sagging line. Pull it taut for a zipline.");
    use(scene, LAST_KNOT, RopeItems.ROPE);
    explain(
        scene,
        LAST_KNOT,
        "On an empty crossing, stand on the ground and hold Use with spare rope at either knot to"
            + " add slack.");
    scene
        .overlay()
        .showControls(FIRST_KNOT, Pointing.DOWN, 45)
        .leftClick()
        .withItem(RopeItems.ROPE.toStack());
    explain(
        scene,
        FIRST_KNOT,
        "With spare rope selected, hold Attack at either knot to tighten and recover whole units.");
  }

  private static void picks(SceneBuilder scene, DeferredItem<Item> item) {
    scene.title("climbing_picks", "Climbing with two picks");
    Vec3 foot = HIGH.add(0, -.85, 0);
    use(scene, foot.add(-1.6, 0, 1), item);
    explain(
        scene,
        foot,
        "Face the wall. Hold a pick in each hand and press Use on rock or ice. You can mix both kinds.");
    scene.overlay().showBigLine(PonderPalette.GREEN, foot, HIGH, 65);
    explain(
        scene,
        HIGH,
        "Move forward to climb or back to descend. Looking away stops movement. Watch stamina and wear.");
    scene.overlay().showBigLine(PonderPalette.GREEN, HIGH, HIGH.add(-1, 0, 0), 60);
    explain(
        scene,
        HIGH.add(-1, 0, 0),
        "Move sideways across a continuous face. Keep solid blocks under both picks.");
    use(scene, PITON.add(-1.2, 0, .8), RopeItems.ANCHOR);
    explain(
        scene,
        PITON,
        "Select an iron piton and press Use to place it. Hanging on one pick costs more stamina.");
    scene
        .overlay()
        .showControls(HIGH.add(-2.2, .52, .8), Pointing.DOWN, 43)
        .withItem(item.toStack());
    explain(
        scene,
        HIGH.add(-1, 0, 0),
        "Select the pick again. Reinforced picks last twice as long. Use two for deepslate, obsidian or metal blocks.");
  }

  private static void tether(SceneBuilder scene, DeferredItem<Item> item) {
    scene.title("safety_tether", "Catching a fall");
    scene.overlay().showControls(MID.add(0, .6, 0), Pointing.DOWN, 45).withItem(item.toStack());
    explain(
        scene,
        MID,
        "Equip the tether in the Curios Safety Tether slot or the chest slot without Curios.");
    scene.overlay().showControls(HIGH, Pointing.DOWN, 40).rightClick();
    explain(
        scene,
        HIGH,
        "Press Use on a piton to clip in. On an Endurance rope the tether clips in automatically.");
    explain(
        scene, MID, "When stamina runs out, the tether catches you. You recover while hanging.");
    explain(
        scene,
        MID.add(0, -1.55, 0),
        "The tether keeps wearing under load after exhaustion. Hold Descend to lower yourself a"
            + " little.");
    scene.overlay().showControls(MID.add(0, .6, 0), Pointing.DOWN, 45).rightClick();
    explain(
        scene,
        MID,
        "Once you have stamina, tap Use on the rope to grip it again. Holding Use releases you.");
  }

  private static void trolley(SceneBuilder scene, DeferredItem<Item> item) {
    scene.title("zipline_trolley", "Riding a zipline");
    use(scene, RIDE, item);
    explain(
        scene,
        RIDE,
        "Hold the trolley in your main hand and tap Use on the rope. You can switch slots during"
            + " the ride.");
    scene.overlay().showBigLine(PonderPalette.GREEN, RIDE.add(0, .5, 0), MID.add(0, .5, 0), 66);
    explain(
        scene, MID, "Move downhill to gain speed. On a vertical rope, look down and move forward.");
    scene.overlay().showBigLine(PonderPalette.RED, ARRIVAL.add(0, .5, 0), MID.add(0, .5, 0), 66);
    explain(
        scene,
        ARRIVAL,
        "Move against your travel to brake. Braking spends stamina and distance wears the"
            + " trolley.");
    explain(
        scene,
        ARRIVAL,
        "At a loose end, on breakage or at exhaustion you fall unless a tether catches you.");
    explain(
        scene,
        ARRIVAL,
        "While riding, hold Use to let go or hold Jump to push off. Watch the progress ring.");
    scene.overlay().showControls(ARRIVAL.add(0, .6, 0), Pointing.DOWN, 45).rightClick();
    explain(
        scene,
        ARRIVAL,
        "Tap Use on the same rope to take it by hand. Shears in your main hand cut it instead.");
  }

  private static void stopper(SceneBuilder scene, DeferredItem<Item> item) {
    scene.title("stopper_ring", "Resting on a stopper ring");
    use(scene, MID, item);
    explain(scene, MID, "Use an iron or copper stopper on the rope to mark a resting point.");
    use(scene, RIDE, RopeItems.TROLLEY);
    explain(scene, MID, "The trolley stops here. Rest on the ring to recover stamina.");
    explain(
        scene, MID, "Hold Climb or Descend to pass the ring. Wait for the progress ring to fill.");
    scene.overlay().showControls(MID.lerp(LOW, .5), Pointing.DOWN, 40).rightClick();
    explain(
        scene,
        MID.lerp(LOW, .5),
        "You can also tap Use on the rope just beyond the stopper. Crossing costs stamina.");
    scene.overlay().showControls(MID.add(0, .6, 0), Pointing.DOWN, 45).leftClick();
    explain(
        scene,
        MID,
        "Press Attack on an unloaded stopper to recover it. Removing it under load breaks it.");
  }

  private final LessonClimber climber = new LessonClimber();
  private final PonderScene scene;
  private final Lesson lesson;
  private final DeferredItem<Item> item;
  private final int start;

  private ClimbingLessons(PonderScene scene, Lesson lesson, DeferredItem<Item> item) {
    this.scene = scene;
    this.lesson = lesson;
    this.item = item;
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
    double step = (scene.getCurrentTime() - start + partial) / STEP;
    var mesh = RopeRenderer.lesson(buffers, gui.pose());
    if (lesson == Lesson.PICKS) {
      if (step > 3.32) mesh.fitting(PITON, OUT, false);
      climb(buffers, gui, step);
      return;
    }

    if (lesson == Lesson.TENSION) {
      rig(mesh, buffers, gui, step);
      return;
    }
    mesh.fitting(HIGH, OUT, false);
    mesh.fitting(LOW, OUT, false);
    line(mesh, HIGH, LOW, 0, true);
    if (lesson == Lesson.TETHER) {
      catchFall(mesh, buffers, gui, step);
      return;
    }
    boolean stop = lesson == Lesson.STOPPER;
    if (stop && step > .2 && step < 4.25) mounted(buffers, gui, item, MID, false);
    double mount = stop ? ease(step, 1.03, .17) : ease(step, .05, .2);
    double transfer = stop ? ease(step, 3.14, .29) : ease(step, 5.05, .39);
    double brake = stop ? ease(step, 1.48, .22) : ease(step, 2.25, .36);
    double position =
        stop
            ? .5
                - .33 * ramp(step, .38)
                + .28 * ramp(step, 1.14)
                + .36 * ramp(step, 2.23)
                - .31 * ramp(step, 3.45)
            : .17 + .64 * ease(step, 1.1, 1.37) - .13 * ease(step, 5.47, .48);
    Vec3 pin = HIGH.lerp(LOW, position);
    var trolley = stop ? RopeItems.TROLLEY : item;
    Vec3 tangent = HIGH.subtract(LOW).normalize();
    var device = TrolleyPose.at(pin, tangent, trolley == RopeItems.REINFORCED_TROLLEY);
    if (mount > .45 && transfer < .6) mounted(buffers, gui, trolley, pin, true);
    var grips = device.grips(0);
    double weight = mount - transfer;
    double climb =
        stop
            ? Math.sin(Math.PI * ramp(step, .38)) + Math.sin(Math.PI * ramp(step, 3.45))
            : Math.sin(Math.PI * ease(step, 5.47, .48));
    double speed =
        (stop
            ? Math.sin(Math.PI * ramp(step, 1.14)) + Math.sin(Math.PI * ramp(step, 2.23))
            : Math.sin(Math.PI * ease(step, 1.1, 1.37)));
    double anticipate =
        (stop
            ? Math.sin(Math.PI * ease(step, 1.43, .55))
            : Math.sin(Math.PI * ease(step, 2.18, .56)));
    double sweep =
        .06 * Math.sin(step * 4) + climb * Math.sin(position * 16 * Math.PI) + .34 * speed;
    double regrip = Math.sin(Math.PI * transfer);
    double atRing = stop ? 1 - ease(step, .4, .3) + ease(step, 3.68, .32) : 0;
    Vec3 waist =
        pin.lerp(device.handle(), weight)
            .add(
                .09 * speed - .20 * anticipate + .24 * atRing + .13 * regrip,
                -.79 + .05 * brake + .025 * sweep - .04 * regrip,
                -.344 - .065 * regrip);
    var body =
        new Body(
            waist,
            false,
            .05 + .09 * speed - .21 * anticipate,
            -.11 * speed + .08 * sweep + .31 * regrip,
            -.37 + .44 * speed);
    var bare = RopeGrips.traverse(a -> HIGH.lerp(LOW, a / 16), position * 16, 16, 0, .48, climb);
    Vec3 left = bare.left().lerp(grips.left(), ease(weight, 0, .52));
    Vec3 right = bare.right().lerp(grips.right(), ease(weight, .48, .52));
    if (stop) {
      double work =
          Math.sin(Math.PI * ease(step, .02, .38)) + Math.sin(Math.PI * ease(step, 4.06, .38));
      right = right.lerp(MID, work);
    }
    climber.draw(
        gui.pose(),
        buffers,
        body,
        left,
        right,
        body.hangingFoot(1, sweep, .32 + speed).add(.23 * anticipate, .11 * anticipate, 0),
        body.hangingFoot(-1, sweep, .32 + speed).add(.18 * anticipate, .08 * anticipate, 0));
  }

  private void climb(MultiBufferSource buffers, GuiGraphics gui, double step) {
    double rise = ease(step, 1.02, .85);
    double across = ease(step, 2.02, .85);
    double resume = ease(step, 4.12, .61);
    double travel = rise + across + resume;
    double twist = Math.sin(travel * 4 * Math.PI);
    double plant = ease(step, .05, .22);
    double placing = ease(step, 3, .15) - ease(step, 3.86, .2);
    double drive = ease(step, 3.17, .15) - ease(step, 3.4, .24);
    Vec3 waist =
        HIGH.add(
            -across + .055 * twist,
            -1.47 + .85 * rise + .26 * resume + .025 * Math.sin(step * 6),
            -.31);
    var body =
        new Body(waist, false, .055 + .08 * drive, .19 * twist + .14 * placing, -.23 - .12 * twist);
    double liftLeft = windup(travel, false) + (1 - plant);
    double liftRight = windup(travel, true) + (1 - plant);
    Vec3 left = stroke(rise, across, resume, false, liftLeft);
    Vec3 right = stroke(rise, across, resume, true, liftRight);
    right = right.lerp(body.point(-.31, .17, .22).lerp(PITON, drive), placing);
    climber.draw(
        gui.pose(),
        buffers,
        body,
        left,
        right,
        foothold(rise, across, resume, false),
        foothold(rise, across, resume, true));
    LessonClimber.pick(gui.pose(), buffers, left, item, false, liftLeft);
    if (placing < .55)
      LessonClimber.pick(gui.pose(), buffers, right, item, true, liftRight + placing);
  }

  private static double windup(double travel, boolean right) {
    double phase = travel * 4;
    return (((int) phase & 1) == 0) == right ? Math.sin(Math.PI * (phase - Math.floor(phase))) : 0;
  }

  private static Vec3 stroke(
      double rise, double across, double resume, boolean right, double pull) {
    return HIGH.add(
        (right ? -.28 : .28) - advance(across, right),
        -.85 + .85 * advance(rise, right) + .26 * advance(resume, right) + .13 * pull,
        .028 - .18 * pull);
  }

  private static Vec3 foothold(double rise, double across, double resume, boolean right) {
    double lift = windup(rise + across + resume, !right);
    // Each foot steps before the opposite hip rises, then pushes against the wall.
    return HIGH.add(
        (right ? -.18 : .18) - advance(across, !right),
        -2.1 + 1.03 * advance(rise, !right) + .26 * advance(resume, !right) + .10 * lift,
        -.31 + .414 * ease(rise, 0, .25) - .13 * lift);
  }

  private static double advance(double progress, boolean right) {
    double phase = progress * 4 - (right ? 0 : 1);
    return .5 * (ease(phase, 0, 1) + ease(phase, 2, 1));
  }

  private static double ramp(double step, double begin) {
    double t = Math.clamp((step - begin) * 1.5, 0, 1);
    return t * t * (3 - 2 * t);
  }

  private void rig(RopeMesh mesh, MultiBufferSource buffers, GuiGraphics gui, double step) {
    mesh.fitting(FIRST_KNOT, OUT, false);
    mesh.fitting(LAST_KNOT, OUT, false);
    double feed = ease(step, .16, .63);
    double pickup = ease(step, 1, .18);
    double carry = ramp(step, 1.16) + ramp(step, 2.1);
    double tie = ease(step, 2.86, .29);
    double back = ease(step, 5.7, .58);
    double x = 5.5 - 2 * carry + 4 * back;
    double progress = carry + 2 * back;
    double gait = Math.sin(progress * Math.PI * 5);
    double move = Math.abs(gait);

    // The step starts at x=5. Both boots must clear its lip in either direction.
    double center = x + .32;
    double jump = Math.clamp((5.35 - center) / 1.3, 0, 1);
    double ground = 2 + jump * (1.6 - 2.6 * jump);
    double tuck = .44 * jump * (1 - jump);
    double crouch = pickup * (1 - ease(carry, 0, .52));
    Vec3 waist = new Vec3(center, ground + .63 - .18 * crouch - .04 * move, 3.4);
    var body =
        new Body(
            waist, false, .06 + .41 * crouch, -.24 + .18 * gait, .2 + .53 * crouch - .55 * tie);
    Vec3 carryGrip = body.point(-.36, .48, .36);
    Vec3 tip = FIRST_KNOT.lerp(END, feed).lerp(carryGrip, pickup).lerp(LAST_KNOT, tie);
    double slack =
        .39 * pickup * (1 - ease(carry, .44, 1.26)) + 1.12 * (ramp(step, 5.1) - ramp(step, 6.1));
    if (step > .16) line(mesh, FIRST_KNOT, tip, slack, step > 3.15);
    double work = Math.sin(step * 22);
    Vec3 pull = LAST_KNOT.lerp(FIRST_KNOT, back);
    Vec3 reach = step < 1 ? FIRST_KNOT.lerp(END, ease(step, .85, .15)) : tip;
    if (step > 3.15) reach = pull.lerp(carryGrip, .47 + .45 * work);
    Vec3 spare = body.point(.27, .24 + .11 * work, .22 - .12 * work);
    climber.draw(
        gui.pose(),
        buffers,
        body,
        spare,
        reach,
        new Vec3(center + .115 - .145 * gait, ground + tuck + .14 * Math.max(0, gait), waist.z),
        new Vec3(center - .115 + .145 * gait, ground + tuck + .14 * Math.max(0, -gait), waist.z));
  }

  private static void line(RopeMesh mesh, Vec3 origin, Vec3 tip, double slack, boolean tied) {
    var points = new ArrayList<Vec3>();
    for (int i = 0; i <= 12; i++) {
      double t = i / 12.;
      points.add(origin.lerp(tip, t).add(0, -slack * Math.sin(Math.PI * t), 0));
    }
    var start =
        new RopeMesh.Eye(0, OUT, false, tip.subtract(origin).dot(RopeMesh.thread(OUT, false)) < 0);
    mesh.route(
        points,
        tied ? List.of(start, new RopeMesh.Eye(12, OUT, false, start.reverse())) : List.of(start));
  }

  private void catchFall(RopeMesh mesh, MultiBufferSource buffers, GuiGraphics gui, double step) {
    double release = ease(step, 2.02, .16);
    double regrip = ease(step, 4.08, .52);
    double load = ease(step, 2.11, .21) - regrip;
    double lower = ramp(step, 3.1) - regrip;
    double swing = Math.sin(8 * step);
    Vec3 belt =
        MID.add(
            .12 * swing * load,
            -.82 - .54 * load - .31 * lower + .08 * Math.sin(Math.PI * ease(step, 2.32, .27)),
            .37);
    Vec3 end = belt.add(0, 0, -.24);
    if (step >= 1.4)
      mesh.strand(List.of(MID, MID.lerp(end, .6).add(.18 * (1 - load), -.13 * (1 - load), 0), end));
    boolean reinforced = item == RopeItems.REINFORCED_TETHER;
    int strap = reinforced ? 0xff394351 : 0xff9e532f;
    int trim = reinforced ? 0xff2d9595 : 0xffdce2df;
    Vec3 up = new Vec3(0, 1, 0);
    Vec3 side = new Vec3(1, 0, 0);
    for (int sign : new int[] {-1, 1}) {
      Vec3 edge = belt.add(0, 0, sign * .17);
      mesh.beam(edge.add(-.28, 0, 0), edge.add(.28, 0, 0), OUT, up, .045, strap);
      Vec3 seam = belt.add(sign * .235, 0, 0);
      mesh.beam(seam.add(0, 0, -.125), seam.add(0, 0, .125), side, up, .045, strap);
      Vec3 loop = seam.add(0, -.16, -.17);
      mesh.beam(loop, seam.add(-sign * .13, 0, -.17), OUT, side, .03, trim);
      mesh.beam(loop, loop.add(-sign * .19, 0, 0), OUT, up, .03, strap);
    }
    mesh.eye(belt.add(0, 0, -.24), side, up, .075, 0xffdce2df);
    var body = new Body(belt, true, -.11 * load, .06 * swing, -.32 + .76 * load);
    Vec3 left = MID.lerp(LOW, .069), right = MID.lerp(HIGH, .069);
    double reach = ease(step, 4.03, .18);
    Vec3 l =
        left.lerp(body.point(.39, .12, .14), release)
            .lerp(body.point(.17, .83, .32), reach)
            .lerp(left, regrip);
    Vec3 r =
        right
            .lerp(body.point(-.39, .14, .13), release)
            .lerp(body.point(-.14, .77, .30), reach)
            .lerp(right, regrip);
    climber.draw(
        gui.pose(),
        buffers,
        body,
        l,
        r,
        body.hangingFoot(1, swing, load),
        body.hangingFoot(-1, swing, load));
  }

  private static void mounted(
      MultiBufferSource buffers,
      GuiGraphics gui,
      DeferredItem<Item> gear,
      Vec3 at,
      boolean trolley) {
    var game = Minecraft.getInstance();
    var pose = gui.pose();
    var along = HIGH.subtract(LOW).normalize().toVector3f();
    var id = ModelResourceLocation.standalone(gear.getId().withPrefix("rope/"));
    pose.pushPose();
    try {
      pose.translate(at.x, at.y, at.z);
      pose.mulPose(
          new Quaternionf()
              .rotationTo(trolley ? 1 : 0, 0, trolley ? 0 : 1, along.x, along.y, along.z));
      pose.translate(0, trolley ? -.108 : -.09, 0);
      game.getItemRenderer()
          .render(
              gear.toStack(),
              ItemDisplayContext.NONE,
              false,
              pose,
              buffers,
              LightTexture.FULL_BRIGHT,
              OverlayTexture.NO_OVERLAY,
              game.getModelManager().getModel(id));
    } finally {
      pose.popPose();
    }
  }
}
