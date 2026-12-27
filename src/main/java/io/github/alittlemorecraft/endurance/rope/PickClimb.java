package io.github.alittlemorecraft.endurance.rope;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class PickClimb {
  private static final TagKey<Block> SURFACES =
      TagKey.create(
          Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("endurance", "pick_surfaces"));
  private static final TagKey<Block> REINFORCED_SURFACES =
      TagKey.create(
          Registries.BLOCK,
          ResourceLocation.fromNamespaceAndPath("endurance", "reinforced_pick_surfaces"));
  private final Direction face;
  private final Vec3 inward;
  private final Vec3 plane;
  private final ItemStack offhand;
  private PickStroke stroke;
  private boolean mounting;
  private boolean placed;
  private boolean moving;

  private PickClimb(ServerPlayer p, BlockHitResult hit) {
    face = hit.getDirection();
    inward = Vec3.atLowerCornerOf(face.getOpposite().getNormal());
    plane = hit.getLocation();
    offhand = p.getOffhandItem();
    stroke = PickStroke.mount(face, center(p, p.position()), p.getBbWidth());
    mounting = true;
  }

  PickStroke stroke() {
    return stroke;
  }

  private Vec3 center(ServerPlayer p, Vec3 feet) {
    double gap = plane.subtract(feet).dot(inward);
    return feet.add(inward.scale(gap - .21)).add(0, p.getBbHeight() * .74, 0);
  }

  static boolean eligible(Player player, HitResult hit) {
    return hit instanceof BlockHitResult target
        && hit.getType() == HitResult.Type.BLOCK
        && !target.getDirection().getAxis().isVertical()
        && !target.isInside()
        && hit.getLocation().distanceToSqr(player.getEyePosition()) <= 2.25
        && RopeItems.pick(player.getMainHandItem())
        && RopeItems.pick(player.getOffhandItem())
        && supportsPick(player, target.getBlockPos(), target.getDirection());
  }

  private static boolean supportsPick(Player player, BlockPos pos, Direction face) {
    var level = player.level();
    var state = level.getBlockState(pos);
    if (state.is(REINFORCED_SURFACES)) {
      // Deepslate is also base stone. Keep the loaded pick planted during a piton swap.
      var main = player.getMainHandItem();
      if (!player.getOffhandItem().is(RopeItems.REINFORCED_PICK.get())
          || main.is(RopeItems.PICK.get())) return false;
    } else if (!state.is(SURFACES)) return false;
    return state.isFaceSturdy(level, pos, face) && state.getDestroySpeed(level, pos) >= 0;
  }

  static PickClimb begin(ServerPlayer p, BlockHitResult hit) {
    if (!eligible(p, hit)) return null;
    var climb = new PickClimb(p, hit);
    return climb.stroke.facesWall(p.getYRot()) && climb.supports(p, p.position()) ? climb : null;
  }

  private boolean supports(ServerPlayer p, Vec3 feet) {
    Vec3 across = inward.cross(new Vec3(0, 1, 0)).scale(.32 * p.getBbWidth());
    Vec3 center = feet.add(0, p.getBbHeight() * .88, 0);
    double gap = plane.subtract(center).dot(inward);
    if (gap < 0 || gap > 1.5) return false;
    Vec3 contact = center.add(inward.scale(gap + .01));
    for (int sign : new int[] {-1, 1}) {
      var block = BlockPos.containing(contact.add(across.scale(sign)));
      if (!supportsPick(p, block, face)) return false;
    }
    return true;
  }

  Vec3 ledge(ServerPlayer p) {
    return p.getEyePosition().add(inward.scale(p.getBbWidth() * .82));
  }

  boolean intact(ServerPlayer p) {
    var main = p.getMainHandItem();
    return offhand == p.getOffhandItem()
        && RopeItems.pick(offhand)
        && (RopeItems.pick(main) || main.is(RopeItems.ANCHOR.get()) || placed && main.isEmpty())
        && supports(p, p.position());
  }

  void pitonPlaced() {
    placed = true;
  }

  double cost(ServerPlayer player) {
    double rate = ClimbingGearEvent.rate(player, ClimbingGearEvent.Action.PICK_CLIMB, offhand);
    ItemStack main = player.getMainHandItem();
    if (!RopeItems.pick(main)) return 4.5 * rate;
    rate += ClimbingGearEvent.rate(player, ClimbingGearEvent.Action.PICK_CLIMB, main);
    return (moving ? 3 : 1.5) * rate / 2;
  }

  Vec3 move(ServerPlayer p, int keys, Vec3 pin, boolean canClimb) {
    moving = false;
    ItemStack main = p.getMainHandItem();
    if (!canClimb) {
      stroke = stroke.advance(center(p, p.position()), p.getBbWidth(), Vec3.ZERO);
      return Vec3.ZERO;
    }
    placed = false;
    int vertical = RiderState.axis(keys, RopeNetwork.FORWARD, RopeNetwork.BACK);
    if (vertical == 0) vertical = RiderState.axis(keys, RopeNetwork.IN, RopeNetwork.OUT);
    int lateral = RiderState.axis(keys, RopeNetwork.RIGHT, RopeNetwork.LEFT);
    Vec3 side = inward.cross(new Vec3(0, 1, 0));
    Vec3 along = side.scale(lateral).add(0, vertical, 0).normalize().scale(stroke.pace());
    double gap = plane.subtract(p.position()).dot(inward);
    Vec3 step =
        Ropes.collide(
            p, along.add(inward.scale(Math.clamp(gap - p.getBbWidth() * .82, -.15, .15))));
    Vec3 target = p.position().add(step);
    if (!supports(p, target)
        || pin != null && Ropes.waist(p, target).distanceTo(pin) > Ropes.TETHER_LENGTH) {
      stroke = stroke.advance(center(p, p.position()), p.getBbWidth(), Vec3.ZERO);
      return Vec3.ZERO;
    }
    double distance = Math.hypot(step.dot(side), step.y);
    moving = distance > .001;
    stroke = stroke.advance(center(p, target), p.getBbWidth(), step);
    if (mounting || moving && stroke.strike()) {
      var tip = inward.scale(.22).add(0, .28, 0);
      var hand = stroke.beat() == 0 ? stroke.left() : stroke.right();
      var pos = BlockPos.containing(hand.add(tip));
      if (!supportsPick(p, pos, face)) {
        // At the lip, bring the leading tip back to the support verified above.
        Vec3 safe =
            center(p, target)
                .add(0, p.getBbHeight() * .14 - .28, 0)
                .add(side.scale((stroke.beat() == 0 ? -.32 : .32) * p.getBbWidth()));
        stroke = stroke.land(safe);
        pos = BlockPos.containing(safe.add(tip));
      }
      var sound = p.level().getBlockState(pos).getSoundType(p.level(), pos, p);
      p.level()
          .playSound(
              null,
              pos,
              sound.getHitSound(),
              net.minecraft.sounds.SoundSource.PLAYERS,
              .48f,
              stroke.beat() == 0 ? 1.04f : .93f);
    }
    if (moving || mounting) {
      double wear = (mounting ? 1 : 0) + distance * .5;
      mounting = false;
      ClimbingGear.wear(p, main, wear);
      ClimbingGear.wear(p, offhand, wear);
    }
    return step;
  }
}
