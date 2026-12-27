package io.github.alittlemorecraft.endurance.rope;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

final class RopeRoutes extends SavedData {
  private static final Factory<RopeRoutes> FACTORY =
      new Factory<>(RopeRoutes::new, RopeRoutes::load);
  final Map<UUID, RopeLine> lines = new LinkedHashMap<>();

  static RopeRoutes get(ServerLevel level) {
    return level.getDataStorage().computeIfAbsent(FACTORY, "endurance_ropes");
  }

  private static RopeRoutes load(CompoundTag root, HolderLookup.Provider lookup) {
    var routes = new RopeRoutes();
    for (var tag : root.getList("lines", Tag.TAG_COMPOUND)) {
      var line = read((CompoundTag) tag);
      routes.lines.put(line.id, line);
    }
    return routes;
  }

  @Override
  public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
    var tags = new ListTag();
    for (var line : lines.values()) tags.add(write(line));
    root.put("lines", tags);
    return root;
  }

  static CompoundTag write(RopeLine line) {
    var result = new CompoundTag();
    result.putUUID("id", line.id);
    result.putInt("revision", line.revision);
    var points = new ListTag();
    for (int i = 0; i <= line.end(); i++) {
      var tag = new CompoundTag();
      Vec3 p = line.points.get(i);
      tag.putDouble("x", p.x);
      tag.putDouble("y", p.y);
      tag.putDouble("z", p.z);
      if (line.stoppers.containsKey(i)) tag.putString("stopper", line.stoppers.get(i).name());
      var support = line.supports.get(i);
      if (support != null) {
        tag.putString("kind", support.kind().name());
        if (line.taut.contains(support)) tag.putBoolean("taut", true);
        if (support.kind() == RopeLine.Kind.ANCHOR) tag.putBoolean("piton", true);
        if (support.kind() == RopeLine.Kind.RING) {
          tag.putBoolean("raised", true);
          tag.putDouble("offset", support.offset());
        }
        tag.putLong("block", support.block().asLong());
        tag.putString("face", support.face().name());
      }
      points.add(tag);
    }
    result.put("points", points);
    return result;
  }

  static RopeLine read(CompoundTag tag) {
    var line = new RopeLine(tag.getUUID("id"));
    line.revision = tag.getInt("revision");
    for (var value : tag.getList("points", Tag.TAG_COMPOUND)) {
      var node = (CompoundTag) value;
      var p = new Vec3(node.getDouble("x"), node.getDouble("y"), node.getDouble("z"));
      if (node.contains("stopper"))
        line.stoppers.put(line.points.size(), RopeLine.Stopper.valueOf(node.getString("stopper")));
      if (node.contains("kind")) {
        var block = BlockPos.of(node.getLong("block"));
        var face = Direction.valueOf(node.getString("face"));
        var kind = RopeLine.Kind.valueOf(node.getString("kind"));
        if (kind == RopeLine.Kind.ANCHOR && !node.getBoolean("piton"))
          kind = RopeLine.Kind.LEGACY_ANCHOR;
        if (kind == RopeLine.Kind.RING && !node.getBoolean("raised"))
          p = p.add(Vec3.atLowerCornerOf(face.getNormal()).scale(PitonBlock.DEPTH - .075));
        line.supports.put(
            line.points.size(),
            new RopeLine.Support(
                block, face, kind, p, kind == RopeLine.Kind.RING ? node.getDouble("offset") : 0));
        if (node.getBoolean("taut") && line.supports.size() > 1)
          line.taut.add(line.supports.lastEntry().getValue());
      }
      line.add(p, p);
    }
    if (line.supports.isEmpty() || line.end() % 2 != 0 || line.units() > RopeLine.LIMIT)
      throw new IllegalArgumentException("Invalid saved Endurance rope " + line.id);
    return line;
  }
}
