package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.world.phys.Vec3;

record TetherEye(Vec3 center, Vec3 along) {
  private static final double SPACING = .044;

  static TetherEye on(RopeMesh.Strand strand, double index, Vec3 tangent, RiderState.Mode mode) {
    double length = strand.distance(strand.nodes().length - 1);
    // Keep the clasp below a climbing hand whichever end was tied first. Ease
    // across a change of slope rather than swapping sides on a level span.
    double offset =
        switch (mode) {
          case HAND -> .255 * Math.clamp(1 - 3 * tangent.y, -1, 1);
          case TROLLEY -> .21;
          case TETHER -> .08;
          default -> .255;
        };
    double margin = Math.min(length * .5, .065);
    double at = Math.clamp(strand.distance(index) + offset, margin, length - margin);
    double half = Math.min(margin, SPACING);
    Vec3 a = strand.guided(at - half);
    Vec3 b = strand.guided(at + half);
    Vec3 axis = b.subtract(a).normalize();
    return new TetherEye(a.lerp(b, .5), axis.lengthSqr() < .01 ? tangent : axis);
  }

  Vec3 draw(RopeMesh mesh, Vec3 waist, int metal) {
    Vec3 pull = waist.subtract(center);
    Vec3 outward = pull.subtract(along.scale(pull.dot(along))).normalize();
    if (outward.lengthSqr() < .01)
      outward =
          along.cross(Math.abs(along.y) > .9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
    Vec3 side = outward.cross(along);
    Vec3 lock = center.add(outward.scale(.093));
    mesh.eye(center.subtract(along.scale(SPACING)), outward, side, .074, metal);
    mesh.eye(center.add(along.scale(SPACING)), outward, side, .074, metal);
    mesh.beam(
        lock.subtract(along.scale(.055)),
        lock.add(along.scale(.055)),
        outward,
        side,
        .024,
        0xffdfa23d);
    return lock.add(outward.scale(.021));
  }
}
