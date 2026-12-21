package io.github.alittlemorecraft.endurance.rope;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Keep adjacent full blocks separate so overlapping collision margins at their seams are tested.
 */
final class RopeVoxelTest implements RopeLine.Terrain {
  private final HashMap<BlockPos, VoxelShape> shapes = new HashMap<>();
  private final HashMap<BlockPos, AABB> boxes = new HashMap<>();

  private static Iterable<BlockPos> cells(AABB b) {
    return BlockPos.betweenClosed(
        BlockPos.containing(b.minX, b.minY, b.minZ), BlockPos.containing(b.maxX, b.maxY, b.maxZ));
  }

  private RopeVoxelTest() {
    for (int z = -9; z <= 9; z++) {
      for (int y = 188; y <= 194; y++) {
        for (int x = -6; x <= 3; x++) {
          if (y > 191 - Math.max(0, x - 1) && !(x == -1 && z == 0 && y >= 192)) continue;
          var pos = new BlockPos(x, y, z);
          shapes.put(pos, Shapes.block().move(x, y, z));
          boxes.put(pos, new AABB(pos).inflate(.055));
        }
      }
    }
  }

  @Override
  public Vec3 correction(Vec3 a, Vec3 b) {
    for (var pos : cells(new AABB(a, b).inflate(.055))) {
      var box = boxes.get(pos);
      if (box == null) continue;
      var delta = RopeTerrain.separate(a, b, box);
      if (delta != null) return delta;
    }
    return null;
  }

  @Override
  public Vec3 sweep(Vec3 a, Vec3 b) {
    Vec3 d = b.subtract(a);
    var volume = new AABB(a, a).inflate(.055);
    var nearby = new ArrayList<VoxelShape>();
    for (var pos : cells(volume.expandTowards(d))) {
      var shape = shapes.get(pos);
      if (shape != null) nearby.add(shape);
    }
    double y = Shapes.collide(Direction.Axis.Y, volume, nearby, d.y);
    volume = volume.move(0, y, 0);
    boolean zFirst = Math.abs(d.x) < Math.abs(d.z);
    double z = zFirst ? Shapes.collide(Direction.Axis.Z, volume, nearby, d.z) : 0;
    double x = Shapes.collide(Direction.Axis.X, volume.move(0, 0, z), nearby, d.x);
    if (!zFirst) z = Shapes.collide(Direction.Axis.Z, volume.move(x, 0, 0), nearby, d.z);
    return a.add(x, y, z);
  }

  private static void steppedBight(boolean reverse, boolean helper) {
    var ground = new RopeVoxelTest();
    for (int z = 0; z < 12; z++)
      for (int x = -2; x <= 2; x++)
        for (int y = -6; y < (z < 3 ? 0 : z < 8 ? -1 : -2); y++) {
          var pos = new BlockPos(x, y, z);
          ground.shapes.put(pos, Shapes.block().move(x, y, z));
          ground.boxes.put(pos, new AABB(pos).inflate(.055));
        }
    var line = new RopeLine(new UUID(0, 35));
    for (int i = 0; i <= 44; i++) {
      Vec3 p;
      if (i <= 2) p = new Vec3(-1 + .54 * i, .20 - .05 * i, 0);
      else if (i <= 9) p = new Vec3(.16, .10 - (i - 2) * .45, 0);
      else if (i <= 16) p = new Vec3(.08, -3.05 + (i - 9) * .45, .15);
      else if (i <= 22) p = new Vec3(.08 - (i - 16) * .5, .10, .15);
      else if (i <= 24) p = new Vec3(-2.92 - (i - 22) * .25, .10 - (i - 22) * .5, .15);
      else if (i <= 33) p = new Vec3(-3.42 - (i - 24) * .5, -.90, .15);
      else if (i <= 36)
        p = new Vec3(-7.92 - (i - 33) * .28, Math.max(-1.9, -.90 - (i - 33) * .45), .15);
      else p = new Vec3(-8.5 - .35 * Math.cos(i), -1.94, .35 * Math.sin(i));
      p = new Vec3(p.z + .5, p.y, -p.x);
      line.add(p, p);
    }
    if (reverse) {
      Collections.reverse(line.points);
      Collections.reverse(line.previous);
    }
    int tip = reverse ? 0 : line.end();
    var anchor = line.at(line.end() - tip);
    line.pin(
        line.end() - tip,
        new RopeLine.Support(
            BlockPos.containing(anchor), Direction.UP, RopeLine.Kind.ANCHOR, anchor));
    var rider = new RopeLine.Load(reverse ? line.end() - 9 : 9, new Vec3(0, -.06, 0));
    if (helper) {
      int held = reverse ? line.end() - 29 : 29;
      var hand = line.at(held).add(0, 1.52, 0);
      var loads = List.of(rider, new RopeLine.Load(held, Vec3.ZERO, hand));
      for (int t = 0; t < 160; t++) {
        line.step(t, ground, loads);
        for (int i = 0; i < line.end(); i++) {
          var correction = ground.correction(line.at(i), line.at(i + 1));
          if (correction != null && correction.length() > 1e-5)
            throw new AssertionError("Held span entered step at " + i + " by " + correction);
        }
      }
      return;
    }
    for (int tick = 0; tick < 400; tick++) line.step(tick, ground, List.of(rider));
    if (line.at(tip).z >= 0 || line.at(tip).y >= 0)
      throw new AssertionError("Unsecured tail stayed on lower step " + line.at(tip));
  }

  static void verify() {
    for (boolean reverse : new boolean[] {false, true}) {
      steppedBight(reverse, true);
      steppedBight(reverse, false);
    }
    var terrain = new RopeVoxelTest();
    var line = new RopeLine(new UUID(0, 79));
    var knot = new Vec3(.12, 193.1, .25);
    line.add(knot, knot);
    line.pin(
        0,
        new RopeLine.Support(new BlockPos(-1, 193, 0), Direction.EAST, RopeLine.Kind.KNOT, knot));
    double lowest = 192, maxRise = 0, maxMotion = 0;
    for (int t = 0; t < 535; t++) {
      if (t < 96 && t % 3 == 0) line.feed(new Vec3(1, 0, 0));
      if (t == 136) line.throwEnd(64, new Vec3(.92, .24, 0));
      Vec3 tip = line.points.getLast();
      line.step(610 + t, terrain, List.of());
      Vec3 next = line.points.getLast();
      if (t > 136) {
        lowest = Math.min(lowest, next.y);
        maxRise = Math.max(maxRise, next.y - lowest);
      }
      for (int j = 0; j < line.end(); j++) {
        if (terrain.correction(line.at(j), line.at(j + 1)) != null)
          throw new AssertionError("Voxel penetration at link " + j + " tick " + t);
      }
      maxMotion = Math.max(maxMotion, next.distanceTo(tip));
      if (next.distanceTo(tip) > 1.1) {
        throw new AssertionError("Jump at " + t + " from " + tip + " to " + line.points.getLast());
      }
    }
    System.out.println("Voxel drop to " + lowest + " max motion=" + maxMotion + " rise=" + maxRise);
    if (lowest > 165 || maxRise > 1)
      throw new AssertionError("Strand stalled or rebounded on adjacent blocks");
  }
}
