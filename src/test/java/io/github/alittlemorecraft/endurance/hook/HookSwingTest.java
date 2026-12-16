package io.github.alittlemorecraft.endurance.hook;

import net.minecraft.world.phys.Vec3;

public final class HookSwingTest {
  private HookSwingTest() {}

  public static void main(String[] args) {
    tensionPreservesAndFeedsTheSwing();
    windingAndPayoutKeepTheirPace();
    windingAfterCorrectionTakesUpSlackBeforeLifting();
    jumpCarriesTheSwing();
    stabilizerOnlyDampsLoadedSwing();
    chainLengthRemainsBounded();
  }

  private static void tensionPreservesAndFeedsTheSwing() {
    Vec3 offset = new Vec3(0, -8, 0);
    Vec3 input = new Vec3(0.24, -0.08, 0.13);
    Vec3 taut = HookSwing.prepareTravel(input, offset, 8, 0, true, false);
    expect(taut, new Vec3(0.24 * 1.047, 0, 0.13 * 1.047));
    Vec3 slack = HookSwing.prepareTravel(input, offset, 9, 0, true, false);
    expect(slack, new Vec3(0.24 * 1.01, -0.08, 0.13 * 1.01));
    Vec3 constrained = HookSwing.keepTangent(input, offset, 8);
    expect(constrained, new Vec3(0.24, 0, 0.13));
    expect(HookSwing.keepTangent(input, offset, 9), input);
  }

  private static void windingAndPayoutKeepTheirPace() {
    double length = 6;
    double wind = HookSwing.reelStep(true, false, HookItem.REEL_IN);
    double payOut = HookSwing.reelStep(false, true, HookItem.REEL_IN);
    for (double step : new double[] {wind, payOut}) {
      for (int tick = 0; tick < 16; tick++) {
        double nextLength = HookSwing.lengthAfterReel(length, 12, step);
        Vec3 offset = new Vec3(0, -length, 0);
        Vec3 travel =
            HookSwing.prepareTravel(new Vec3(0, -0.0784, 0), offset, nextLength, step, true, false);
        expectNear(travel.y, -step);
        length = -offset.add(travel).y;
        expectNear(length, nextLength);
      }
    }
    Vec3 overhead =
        HookSwing.prepareTravel(Vec3.ZERO, new Vec3(0, 6, 0), 6 + payOut, payOut, true, false);
    expect(overhead, Vec3.ZERO);
  }

  private static void windingAfterCorrectionTakesUpSlackBeforeLifting() {
    double radius = 6 - HookItem.REEL_IN;
    Vec3 start = new Vec3(0, -5.965, 0);
    Vec3 travel =
        HookSwing.prepareTravel(
            new Vec3(0, -.0784, 0), start, radius, -HookItem.REEL_IN, true, false);
    Vec3 wound = start.add(travel);
    expectNear(wound.length(), radius);
    Vec3 payout =
        HookSwing.prepareTravel(
            Vec3.ZERO, wound, radius + HookItem.REEL_OUT, HookItem.REEL_OUT, true, false);
    expectNear(payout.y, -HookItem.REEL_OUT);
  }

  private static void stabilizerOnlyDampsLoadedSwing() {
    Vec3 offset = new Vec3(0, -6, 0);
    Vec3 motion = new Vec3(0.25, -0.08, 0);
    Vec3 steady = HookSwing.prepareTravel(motion, offset, 6, 0, true, true);
    if (!(steady.x > 0 && steady.x < motion.x)) throw new AssertionError("swing did not decay");
    expect(
        HookSwing.prepareTravel(motion, offset, 7, 0, true, true),
        HookSwing.prepareTravel(motion, offset, 7, 0, true, false));
    for (double step : new double[] {-HookItem.REEL_IN, HookItem.REEL_OUT}) {
      expectNear(HookSwing.prepareTravel(motion, offset, 6 + step, step, true, true).y, -step);
    }
  }

  private static void jumpCarriesTheSwing() {
    Vec3 carried = new Vec3(0.24, -0.09, 0.31);
    Vec3 result = HookSwing.jump(carried, new Vec3(0.5, -0.86, 0), 0);
    expect(result, new Vec3(0.42, 0.29, 0.31));
    expect(
        HookSwing.jump(new Vec3(0.24, 0.15, 0.31), new Vec3(0, 0, 1), 0),
        new Vec3(0.24, 0.44, 0.49));
  }

  private static void chainLengthRemainsBounded() {
    expectNear(HookSwing.lengthAfterReel(0.43, 8, -0.115), HookSwing.MIN_LENGTH);
    expectNear(HookSwing.lengthAfterReel(7.95, 8, HookItem.REEL_OUT), 8);
    expectNear(HookSwing.reelStep(true, true, HookItem.REEL_IN), -HookItem.REEL_IN);
  }

  private static void expect(Vec3 actual, Vec3 expected) {
    if (actual.distanceToSqr(expected) > 1.0E-12) {
      throw new AssertionError("Expected " + expected + ", got " + actual);
    }
  }

  private static void expectNear(double actual, double expected) {
    if (Math.abs(actual - expected) > 1.0E-6) {
      throw new AssertionError("Expected " + expected + ", got " + actual);
    }
  }
}
