package io.github.alittlemorecraft.endurance.hook;

import java.util.ArrayDeque;
import java.util.Deque;
import org.jetbrains.annotations.Nullable;

/** Pair each predicted travel step with one server reel step, even across packet batches. */
final class HookReel {
  static final int WINDOW = 12;
  private static final int MAX_CATCH_UP = 3;
  private final Deque<HookNetwork.Controls> pending = new ArrayDeque<>();
  private int acknowledged;
  private int credit = MAX_CATCH_UP - 1;

  int acknowledged() {
    return acknowledged;
  }

  boolean offer(HookNetwork.Controls input) {
    int previous = pending.isEmpty() ? acknowledged : pending.getLast().sequence();
    if (input.sequence() - previous <= 0 || pending.size() >= WINDOW) return false;
    pending.addLast(input);
    return true;
  }

  void expire() {
    if (!pending.isEmpty()) acknowledged = pending.getLast().sequence();
    pending.clear();
  }

  void beginTick() {
    // Credit is earned by server ticks. Sending more commands never increases sustained speed.
    credit = Math.min(MAX_CATCH_UP, credit + 1);
  }

  @Nullable
  HookNetwork.Controls poll() {
    if (credit == 0 || pending.isEmpty()) return null;
    var input = pending.removeFirst();
    acknowledged = input.sequence();
    credit--;
    return input;
  }
}
