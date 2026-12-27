package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

final class TetherResume {
  private static final String KEY = "endurance:loaded_tether";

  private TetherResume() {}

  static void clear(ServerPlayer player) {
    player.getPersistentData().remove(KEY);
  }

  static void remember(
      ServerPlayer p, RopeLine line, double index, boolean fixed, RiderState state) {
    ItemStack item = ClimbingGear.worn(p);
    if (item.isEmpty() || !p.isAlive()) {
      clear(p);
      return;
    }
    CompoundTag tag = new CompoundTag();
    tag.putString("dimension", p.level().dimension().location().toString());
    tag.putUUID("line", line.id);
    tag.putInt("revision", line.revision);
    tag.putDouble("index", index);
    tag.putBoolean("fixed", fixed);
    tag.putBoolean("under_load", state.exhaustionHang);
    tag.putDouble("lowering", state.lowering);
    tag.putString("item", BuiltInRegistries.ITEM.getKey(item.getItem()).toString());
    tag.putInt("damage", item.getDamageValue());
    p.getPersistentData().put(KEY, tag);
  }

  static CompoundTag take(ServerPlayer player) {
    var tag = player.getPersistentData().getCompound(KEY);
    clear(player);
    if (!tag.hasUUID("line")
        || !player.isAlive()
        || player.isSpectator()
        || !tag.getString("dimension").equals(player.level().dimension().location().toString()))
      return null;
    var item = ClimbingGear.worn(player);
    if (item.isEmpty()
        || !tag.getString("item").equals(BuiltInRegistries.ITEM.getKey(item.getItem()).toString())
        || tag.getInt("damage") != item.getDamageValue()) return null;
    return tag;
  }

  static boolean matches(RopeLine line, CompoundTag tag) {
    double at = tag.getDouble("index");
    if (line == null
        || line.supports.isEmpty()
        || !Double.isFinite(at)
        || at < 0
        || at > line.end()
        || line.revision != tag.getInt("revision")
        || !line.id.equals(tag.getUUID("line"))) return false;
    if (!tag.getBoolean("fixed")) return line.units() > 0;
    var point = line.supports.get((int) at);
    return at == Math.rint(at) && point != null && point.kind() == RopeLine.Kind.ANCHOR;
  }
}
