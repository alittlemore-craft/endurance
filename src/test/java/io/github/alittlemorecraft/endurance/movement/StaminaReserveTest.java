package io.github.alittlemorecraft.endurance.movement;

public final class StaminaReserveTest {
  private StaminaReserveTest() {}

  public static void main(String[] args) {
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
