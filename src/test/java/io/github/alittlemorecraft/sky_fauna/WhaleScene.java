package io.github.alittlemorecraft.sky_fauna;

import net.minecraft.world.phys.Vec3;

/** Test fixture using the packaged models and swim clips without a client or a level. */
public final class WhaleScene {
  private final WhaleBack back;
  private WhaleBack.Frame frame;

  public WhaleScene(WhaleVariant form) {
    back = WhaleBack.of(form);
    move(0);
  }

  public void move(int tick) {
    var velocity = new Vec3(.18, .07, 0);
    frame = back.frame(velocity.scale(tick), 180 + tick * 4, 1, tick * .05, velocity, 4);
  }

  public WhaleSurfaces.Pose pose() {
    return new WhaleSurfaces.Pose(frame);
  }

  public Vec3 local(int part, Vec3 point) {
    return frame.local(part, point);
  }

  public Vec3 world(int part, Vec3 point) {
    return frame.world(part, point);
  }
}
