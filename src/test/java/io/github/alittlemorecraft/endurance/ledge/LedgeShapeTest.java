package io.github.alittlemorecraft.endurance.ledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.LoadingModList;

/** Compare the selected foothold to a straight body sweep at the lip of every static shape. */
public final class LedgeShapeTest {
  private static final double[][] SIZES = {{.6, 1.8}, {.648, 1.494}, {.498, 1.17}, {.564, 1.908}};
  private static final double GAP = .025;
  private int clear, blocked, missed, unsafe;
  private int stairs, inset;

  private LedgeShapeTest() {}

  public static void main(String[] args) {
    LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
    SharedConstants.tryDetectVersion();
    Bootstrap.bootStrap();
    new LedgeShapeTest().catalogue();
  }

  private void catalogue() {
    var seen = new HashSet<List<AABB>>();
    var dynamic = new TreeSet<String>();
    int states = 0;
    for (var block : BuiltInRegistries.BLOCK) {
      if (block.hasDynamicShape()) {
        dynamic.add(BuiltInRegistries.BLOCK.getKey(block).toString());
        continue;
      }
      for (var state : block.getStateDefinition().getPossibleStates()) {
        states++;
        var boxes = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs();
        if (boxes.isEmpty() || !seen.add(boxes)) continue;
        for (var lip : boxes) {
          for (var out : Direction.Plane.HORIZONTAL) {
            double depth = out.getAxis() == Direction.Axis.X ? lip.getXsize() : lip.getZsize();
            // Thin rails require a landing on the far side. The vault suite covers those.
            if (depth < .5 || lip.getYsize() > 1) continue;
            approaches(boxes, lip, out, "single", state.toString());
            var roof = new ArrayList<>(boxes);
            for (var shape : boxes) {
              roof.add(shape.move(-out.getStepX(), 1, -out.getStepZ()));
            }
            approaches(roof, lip, out, "roof", state.toString());
          }
        }
      }
    }
    var base = new AABB(0, 0, 0, 1, 1, 1);
    var ridge = new AABB(.125, 1, .125, .875, 1 + 1.0 / 64, .875);
    approaches(List.of(base, ridge), base, Direction.NORTH, "thin ridge", "inset");
    var cake = Blocks.CAKE.defaultBlockState().setValue(CakeBlock.BITES, 4);
    var obstacle = cake.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).bounds();
    approaches(List.of(base, obstacle.move(0, 1, 0)), base, Direction.WEST, "cake", "inset");
    approaches(List.of(base, base.move(0, 2, 0)), base, Direction.NORTH, "ceiling", "blocked");
    System.out.printf(
        "Ledge shapes: %d static states, %d distinct collisions, %d clear, %d blocked, %d missed (%d stairs, %d inset), %d unsafe. Dynamic blocks outside static sweep: %s%n",
        states, seen.size(), clear, blocked, missed, stairs, inset, unsafe, dynamic);
    if (clear == 0 || blocked == 0 || missed != 0 || unsafe != 0) {
      throw new AssertionError("Incorrect foothold selection");
    }
  }

  private void approaches(List<AABB> boxes, AABB lip, Direction out, String setting, String state) {
    boolean eastWest = out.getAxis() == Direction.Axis.X;
    double halfDepth = (eastWest ? lip.getXsize() : lip.getZsize()) * .5;
    var outward = Vec3.atLowerCornerOf(out.getNormal());
    var center = lip.getCenter().add(0, lip.getYsize() / 2, 0).add(outward.scale(halfDepth));
    var side = Vec3.atLowerCornerOf(out.getClockWise().getNormal());
    double span = eastWest ? lip.getZsize() : lip.getXsize();
    for (double[] size : SIZES) {
      double half = size[0] / 2, height = size[1];
      for (double offset : new double[] {-.25, 0, .25}) {
        var hand = center.add(side.scale(offset * span));
        var feet = hand.add(outward.scale(half + GAP)).add(0, -height * .96, 0);
        var high = new Vec3(feet.x, lip.maxY + GAP, feet.z);
        if (!clear(boxes, feet, high, half, height)) continue;
        // The last descent can hit a ridge lower than the clearance above the lip.
        var first = hand.subtract(outward.scale(.00001));
        boolean possible = landingClear(boxes, high, first, half, height);
        if (possible) clear++;
        else blocked++;
        var edge = new LedgePath(lip, out, feet);
        var target = edge.foothold(boxes, half, height, GAP);
        boolean supported =
            target != null
                && Math.abs(target.y - lip.maxY) < 1.e-6
                && target.x >= lip.minX
                && target.x <= lip.maxX
                && target.z >= lip.minZ
                && target.z <= lip.maxZ;
        boolean safe = supported && landingClear(boxes, high, target, half, height);
        if (possible && !safe) {
          missed++;
          if (state.contains("_stairs")) stairs++;
          if (setting.equals("cake")) inset++;
        } else if (!possible && target != null) {
          unsafe++;
        } else continue;
        if (missed + unsafe <= 5) {
          System.out.println(
              setting
                  + " "
                  + state
                  + " "
                  + out
                  + " "
                  + hand
                  + " "
                  + size[0]
                  + " possible="
                  + possible
                  + " selected="
                  + target);
        }
      }
    }
  }

  private static boolean landingClear(
      List<AABB> boxes, Vec3 high, Vec3 feet, double half, double height) {
    Vec3 above = feet.add(0, GAP, 0);
    return clear(boxes, high, above, half, height) && clear(boxes, above, feet, half, height);
  }

  private static boolean clear(List<AABB> boxes, Vec3 from, Vec3 to, double half, double height) {
    var path = new AABB(from, to).inflate(half, 0, half).expandTowards(0, height, 0).deflate(1.e-7);
    for (var box : boxes) if (path.intersects(box)) return false;
    return true;
  }
}
