package io.github.alittlemorecraft.endurance.movement;

public final class StaminaReserveTest {
  private StaminaReserveTest() {}

  public static void main(String[] args) {
    warningFollowsNetDrain();
    var pool = new StaminaReserve.Pool(10, 20, false);
    pool.tick(-5, 10, 1000);
    require(pool.regular == 5 && pool.extra == 20, "sprint spends regular reserve first");
    pool.tick(-6, 10, 1000);
    require(pool.regular == 0 && pool.extra == 19, "regular and bonus reserve stay separate");
    pool.tick(-20, 10, 1000);
    require(pool.depleted && pool.extra == 0, "empty pool latches exhaustion");
    for (int tick = 0; tick < 20; tick++) pool.tick(0, 0, 1000);
    require(pool.regular == 0 && pool.depleted, "freefall cannot recover stamina");
    for (int tick = 0; tick < 49; tick++) pool.tick(20, 0, 1000);
    require(pool.regular == 980 && pool.depleted, "partial recovery does not clear exhaustion");
    pool.tick(20, 0, 1000);
    require(pool.regular == 1000 && !pool.depleted, "full recovery clears exhaustion");

    pool.tick(-5, 10, 1000);
    for (int tick = 0; tick < 10; tick++) pool.tick(20, 0, 1000);
    require(pool.regular == 995, "supported recovery waits for the existing movement delay");
    pool.tick(20, 0, 1000);
    require(pool.regular == 1000, "the next supported tick restores regular reserve");
    pool.extra = 40;
    pool.tick(0, 0, 850);
    require(pool.regular == 850 && pool.extra == 40, "capacity changes never eat elixir reserve");

    discretePaymentUsesTheSharedPool();
    grantsRespectCapacityAndExhaustion();
    zeroCapacityCannotClearExhaustion();
  }

  private static void zeroCapacityCannotClearExhaustion() {
    var pool = new StaminaReserve.Pool(30, 10, false);
    pool.tick(0, 0, 0);
    require(pool.regular == 0 && !pool.depleted, "Existing extra remains usable");
    require(pool.trySpend(10, 0, 0) && pool.depleted, "Last extra triggers exhaustion");
    for (int tick = 0; tick < 4; tick++) {
      pool.tick(20, 0, 0);
      require(pool.depleted, "Zero capacity must not alternate exhaustion each tick");
    }
    require(pool.restore(100, 0) == 0 && pool.depleted, "A zero grant cannot clear exhaustion");
    pool.grantTemporary(40);
    pool.tick(20, 0, 0);
    require(pool.depleted && pool.extra == 40, "Extra does not bypass exhaustion");
    pool.tick(20, 0, 40);
    require(pool.depleted && pool.regular == 20, "Partial recovery after capacity returns");
    pool.tick(20, 0, 40);
    require(!pool.depleted && pool.regular == 40, "Full recovery after capacity returns");
  }

  private static void grantsRespectCapacityAndExhaustion() {
    var pool = new StaminaReserve.Pool(0, 0, true);
    require(pool.restore(1000, 1250) == 1000 && pool.depleted, "Rank I needs full recovery");
    require(pool.grantTemporary(500) == 500 && pool.depleted, "Extra cannot cure exhaustion");
    require(pool.restore(1000, 1250) == 250 && !pool.depleted, "Report capped restoration");
    require(pool.restore(1000, 1250) == 0, "Full stamina cannot overflow");
    require(pool.restore(500, 1500) == 250, "A new rank opens more capacity");
    require(pool.trySpend(1700, 0, 1500) && pool.extra == 300, "Partly consume extra");
    require(pool.grantTemporary(200) == 0 && pool.extra == 300, "Weaker offer preserves extra");
    require(pool.grantTemporary(500) == 200 && pool.extra == 500, "Only replace missing extra");
    require(pool.grantTemporary(500) == 0 && pool.extra == 500, "Identical grants do not stack");
  }

  private static void warningFollowsNetDrain() {
    var warning = new StaminaWarning();
    require(!warning.due(183, 3) && warning.due(180, 3), "Three seconds left");
    require(!warning.due(190, 3) && !warning.due(180, 3), "No repeat on fluctuation");
    warning.pause();
    require(!warning.due(176, 3) && !warning.due(173, 3), "Changing gear does not rearm");
    warning.reset();
    require(!warning.due(146.4, 2.4) && warning.due(144, 2.4), "Soft grip");
    warning.reset();
    require(
        !warning.due(372, 3) && !warning.due(366, 3) && warning.due(360, 3),
        "Ongoing add-on charge");
    warning.reset();
    require(
        !warning.due(400, 3) && !warning.due(250, 3) && !warning.due(247, 3),
        "A single payment is not a recurring charge");
    warning.pause();
    require(
        !warning.due(130, 3) && !warning.due(130, 3) && !warning.due(135, 3),
        "Offsetting recovery and grants do not cause a cue");
    require(
        !warning.due(134, 3) && !warning.due(134, 0) && !warning.due(133, 3),
        "Net drain includes recovery");
    warning.pause();
    require(!warning.due(61, 3) && warning.due(60, 3), "Three seconds at one unit per tick");
  }

  private static void discretePaymentUsesTheSharedPool() {
    var pool = new StaminaReserve.Pool(5, 10, false);
    require(!pool.trySpend(16, 10, 100), "An unaffordable payment is rejected");
    require(pool.regular == 5 && pool.extra == 10, "A failed payment leaves both reserves intact");
    require(pool.trySpend(7, 10, 100), "A payment can span both reserves");
    require(pool.regular == 0 && pool.extra == 8, "A payment uses regular stamina first");
    pool.tick(20, 0, 100);
    require(pool.regular == 0, "A payment delays regular recovery");
    require(pool.trySpend(8, 10, 100), "The remaining temporary reserve can be spent");
    require(pool.depleted, "A payment of the last stamina triggers exhaustion");
    require(!pool.trySpend(1, 10, 100), "Exhaustion rejects further payments");
  }

  private static void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }
}
