package io.github.alittlemorecraft.endurance.hook;

import io.github.alittlemorecraft.endurance.ledge.HookClimb;
import io.github.alittlemorecraft.sky_fauna.SkyWhale;
import io.github.alittlemorecraft.sky_fauna.WhaleSurfaces;
import io.github.alittlemorecraft.sky_fauna.WhaleVariant;
import java.util.IdentityHashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

final class WhaleHook {
  private static final boolean AVAILABLE = available();

  private WhaleHook() {}

  private static boolean available() {
    var mods = ModList.get();
    if (mods == null || !mods.isLoaded("sky_fauna")) return false;
    // Earlier builds of Sky Fauna did not expose the moving surface API.
    try {
      Class.forName(
          "io.github.alittlemorecraft.sky_fauna.WhaleSurfaces$Pose",
          false,
          WhaleHook.class.getClassLoader());
      return true;
    } catch (ClassNotFoundException missing) {
      return false;
    }
  }

  static @Nullable HookGeometry.Hit clip(Level level, Vec3 start, Vec3 end) {
    return AVAILABLE ? Part.clip(level, start, end) : null;
  }

  static HookGeometry routing(HookGeometry geometry, Level level, float partialTick) {
    return AVAILABLE ? Part.routing(geometry, level, partialTick) : geometry;
  }

  static @Nullable HookGeometry.RenderPoint render(
      Level level, HookGeometry.MovingPoint point, float partialTick) {
    return AVAILABLE ? Part.render(level, point, partialTick) : null;
  }

  static Vec3 restrict(Player player, Vec3 local) {
    if (!AVAILABLE || local.lengthSqr() < 1e-10) return local;
    var geometry = Hooks.geometry();
    Vec3 world = geometry.toWorldMotion(player, local);
    Vec3 allowed = Part.restrict(player, world);
    return allowed == world ? local : geometry.toPlayerMotion(player, allowed);
  }

  // Keep references to provider types out of classes loaded by standalone Endurance.
  private static final class Part implements HookClimb.Surface {
    private final SkyWhale whale;
    private final WhaleVariant variant;
    private final int part;
    private final Vec3 local;
    private Vec3 previous;

    private Part(SkyWhale whale, int part, Vec3 local, Vec3 world) {
      this.whale = whale;
      variant = whale.getVariant();
      this.part = part;
      this.local = local;
      previous = world;
    }

    static HookGeometry routing(HookGeometry geometry, Level level, float partialTick) {
      var poses = new IdentityHashMap<SkyWhale, WhaleRoute.Body>();
      return new WhaleRoute(
          geometry,
          bounds ->
              WhaleSurfaces.nearby(level, bounds).stream()
                  .map(
                      whale ->
                          poses.computeIfAbsent(
                              whale,
                              body ->
                                  new WhaleRoute.Body(
                                      WhaleSurfaces.pose(body, partialTick),
                                      (part, world) ->
                                          level.isClientSide
                                              ? new RopePath.VisualBend(world)
                                              : new Part(
                                                  body,
                                                  part,
                                                  WhaleSurfaces.local(body, part, world),
                                                  world))))
                  .toList());
    }

    static @Nullable HookGeometry.Hit clip(Level level, Vec3 start, Vec3 end) {
      var hit = WhaleSurfaces.clip(level, start, end);
      if (hit == null) return null;
      var position = hit.position().add(hit.normal().scale(HookGeometry.SURFACE_CLEARANCE));
      var part = new Part(hit.whale(), hit.part(), hit.local(), position);
      return new HookGeometry.Hit(
          BlockPos.containing(hit.position()), part, hit.normal(), List.of());
    }

    static Vec3 restrict(Player player, Vec3 world) {
      return WhaleSurfaces.restrict(player, world);
    }

    static @Nullable HookGeometry.RenderPoint render(
        Level level, HookGeometry.MovingPoint point, float partialTick) {
      if (!(level.getEntity(point.entity()) instanceof SkyWhale whale)
          || !point.ship().equals(whale.getUUID())) return null;
      Vec3 position = WhaleSurfaces.resolve(whale, point.part(), point.local(), partialTick);
      if (position == null) return null;
      var orientation = WhaleSurfaces.orientation(whale, point.part(), partialTick);
      return orientation == null ? null : new HookGeometry.RenderPoint(position, orientation);
    }

    @Override
    public boolean valid(Level level) {
      return whale.level() == level
          && whale.isAlive()
          && level.getEntity(whale.getId()) == whale
          && variant == whale.getVariant()
          && world() != null;
    }

    @Override
    public @Nullable Vec3 world() {
      return resolve(local);
    }

    @Override
    public @Nullable Vec3 resolve(Vec3 point) {
      return WhaleSurfaces.resolve(whale, part, point);
    }

    @Override
    public @Nullable Vec3 local(Vec3 point) {
      return WhaleSurfaces.local(whale, part, point);
    }

    @Override
    public @Nullable Vec3 landing(Player player, Vec3 anchor, Vec3 start) {
      return WhaleSurfaces.landing(whale, anchor, start, player);
    }

    @Override
    public Vec3 brace(Player player, Vec3 anchor, Vec3 start) {
      Vec3 outward = start.subtract(anchor).multiply(1, 0, 1);
      double width = player.getBbWidth();
      if (outward.length() >= width * .5 + .25) return start;
      // Leave room for the corners of the upright player box when the flank turns.
      Vec3 away = outward.normalize();
      Vec3 braced = start.add(away.scale(.12));
      if (transfer(player, start, braced)) return braced;
      if (transfer(player, start, start)) return start;

      // The latest pose can already overlap the client-reported feet. Only withdraw
      // outward by less than half a body width. Sweep for new contacts and check the
      // entire world step plus the recovered pose against the carrier.
      Vec3 step = away.scale(Math.min(.22, width * .4));
      if (WhaleSurfaces.restrict(player, step).distanceToSqr(step) > 1e-10) return start;
      Vec3 recovered = start.add(step);
      return transfer(player, recovered, recovered) ? recovered : start;
    }

    @Override
    public boolean transfer(Player player, Vec3 from, Vec3 to) {
      return WhaleSurfaces.transfer(whale, player, from, to);
    }

    @Override
    public @Nullable HookGeometry.MovingPoint movingPoint(int index) {
      Vec3 current = world();
      if (current == null) return null;
      Vec3 motion = current.subtract(previous);
      previous = current;
      return new HookGeometry.MovingPoint(
          index, whale.getUUID(), local, motion, whale.getId(), part);
    }

    @Override
    public @Nullable Quaternionf localRotation(Vec3 velocity) {
      var orientation = WhaleSurfaces.orientation(whale, part, 1);
      if (orientation == null) return null;
      var inverse = new Quaternionf(orientation).conjugate();
      if (velocity.lengthSqr() < 1.0E-10) return inverse;
      return inverse.mul(
          new Quaternionf()
              .rotationTo(0, 1, 0, (float) velocity.x, (float) velocity.y, (float) velocity.z));
    }
  }
}
