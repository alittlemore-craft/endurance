package io.github.alittlemorecraft.endurance.rope;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Two links per block. Only even vertices can be divided into inventory units. */
final class RopeLine {
  static final int LIMIT = 512;
  final UUID id;
  final ArrayList<Vec3> points = new ArrayList<>();
  final ArrayList<Vec3> previous = new ArrayList<>();
  final NavigableMap<Integer, Support> supports = new TreeMap<>();
  // A fixed fitting retains the fractional spare length of the span preceding it.
  final HashSet<Support> taut = new HashSet<>();

  enum Stopper {
    IRON,
    COPPER
  }

  final NavigableMap<Integer, Stopper> stoppers = new TreeMap<>();
  int revision;
  int slideDelay;
  private boolean gathering;
  private int throwTicks;
  private int idleTicks;
  private int idleRevision;
  private RopeSpan span;
  private final RopeLinks links = new RopeLinks();
  private final BitSet contactZone = new BitSet();

  enum Kind {
    KNOT,
    ANCHOR,
    RING,
    LEGACY_ANCHOR
  }

  record Support(BlockPos block, Direction face, Kind kind, Vec3 pin, double offset) {
    Support(BlockPos block, Direction face, Kind kind, Vec3 pin) {
      this(block, face, kind, pin, 0);
    }

    BlockPos cell() {
      return block.relative(face);
    }
  }

  interface Terrain {
    Vec3 sweep(Vec3 from, Vec3 to);

    default Vec3 correction(Vec3 a, Vec3 b) {
      return null;
    }
  }

  RopeLine(UUID id) {
    this.id = id;
  }

  RopeLine(Support start) {
    this(UUID.randomUUID());
    supports.put(0, start);
    add(start.pin, start.pin);
  }

  void add(Vec3 position, Vec3 last) {
    points.add(position);
    previous.add(last);
  }

  int end() {
    return points.size() - 1;
  }

  int units() {
    return end() / 2;
  }

  boolean loose(int i) {
    return (i == end() || i == 0) && !supports.containsKey(i);
  }

  Vec3 at(double index) {
    int i = (int) index;
    return i >= end() ? points.getLast() : points.get(i).lerp(points.get(i + 1), index - i);
  }

  void pin(int index, Support support) {
    loosen(index);
    supports.put(index, support);
    points.set(index, support.pin);
    previous.set(index, support.pin);
    revision++;
  }

  void loosen(int index) {
    taut.remove(supports.get(index));
    var next = supports.higherEntry(index);
    if (next != null) taut.remove(next.getValue());
  }

  void install(int index, Support support, Terrain terrain) {
    if (support.kind() == Kind.RING) {
      // Take up available slack before projecting the new spans. Otherwise
      // projection erases the tension that would pull rope through the eye.
      Integer left = supports.lowerKey(index), right = supports.higherKey(index);
      if ((left == null) != (right == null) && index > 0 && index < end()) {
        int fixed = left == null ? right : left;
        int sign = Integer.signum(fixed - index);
        Vec3 pin = support.pin();
        double stock = stock(fixed, index) - .5;
        if (stock > 0
            && pin.distanceTo(points.get(index - sign)) > .5
            && pin.distanceTo(points.get(fixed)) <= stock
            && terrain.correction(pin, points.get(fixed)) == null) index += sign;
      }
    }
    pin(index, support);
    // Moving a grip to the wall takes up slack on both sides. This correction
    // belongs to the new geometry, not to the next tick's velocity.
    for (int sign : new int[] {-1, 1}) {
      Vec3 from = support.pin();
      for (int i = index + sign; i >= 0 && i <= end() && !supports.containsKey(i); i += sign) {
        Vec3 old = points.get(i);
        Vec3 next = within(old, from, .5);
        if (next == old) break;
        from = terrain.sweep(old, next);
        points.set(i, from);
        previous.set(i, from);
      }
    }
    RopeTerrain.resolve(points, supports::containsKey, terrain, previous);
  }

  void feed(Vec3 direction) {
    Vec3 start = points.getFirst();
    Vec3 offset = direction.scale(.115);
    for (int i = 1; i <= 2; i++) {
      Vec3 point = start.add(offset.scale(i));
      points.add(i, point);
      previous.add(i, point.subtract(offset));
    }
    shiftSupports(0, 2);
  }

  boolean canReel() {
    return slackStart() >= 0;
  }

  private int slackStart() {
    if (end() == 0 || !supports.containsKey(0) || !stoppers.isEmpty()) return -1;
    int previous = 0, available = -1;
    for (var entry : supports.tailMap(0, false).entrySet()) {
      int index = entry.getKey();
      if (entry.getValue().kind != Kind.RING) return -1;
      if (index - previous > 2 && spare(previous, index) >= 1) available = previous;
      previous = index;
    }
    return end() - previous >= 2 ? previous : available;
  }

  void reel() {
    int after = slackStart();
    if (after < 0) throw new IllegalStateException("No slack to retrieve");
    points.subList(after + 1, after + 3).clear();
    previous.subList(after + 1, after + 3).clear();
    shiftSupports(after, -2);
    gathering = true;
  }

  void shiftSupports(int after, int offset) {
    var rings = new TreeMap<>(stoppers.tailMap(after, false));
    stoppers.tailMap(after, false).clear();
    rings.forEach((i, kind) -> stoppers.put(i + offset, kind));
    var moving = new TreeMap<>(supports.tailMap(after, false));
    supports.tailMap(after, false).clear();
    moving.forEach((i, s) -> supports.put(i + offset, s));
    revision++;
  }

  RopeLine split(int index) {
    var tail = new RopeLine(UUID.randomUUID());
    for (int i = index; i <= end(); i++) tail.add(points.get(i), previous.get(i));
    stoppers.tailMap(index, false).forEach((i, kind) -> tail.stoppers.put(i - index, kind));
    stoppers.tailMap(index, false).clear();
    supports.tailMap(index, false).forEach((i, s) -> tail.supports.put(i - index, s));
    supports.tailMap(index, false).clear();
    tail.taut.addAll(taut);
    tail.taut.retainAll(tail.supports.values());
    if (!tail.supports.isEmpty()) tail.taut.remove(tail.supports.firstEntry().getValue());
    taut.retainAll(supports.values());
    points.subList(index + 1, points.size()).clear();
    previous.subList(index + 1, previous.size()).clear();
    revision++;
    return tail;
  }

  void throwEnd(int index, Vec3 velocity) {
    if (supports.containsKey(index)) return;
    Integer left = supports.lowerKey(index), right = supports.higherKey(index);
    int nearest =
        Math.min(left == null ? end() : index - left, right == null ? end() : right - index);
    double leverage = Math.min(1, nearest / 6.0);
    if (!loose(index)) leverage *= .62;
    idleTicks = 0;
    Vec3 impulse = velocity.scale(leverage);
    // A stronger cast takes more of the free strand with it. Keep taps local.
    int spread = Math.clamp((int) Math.round(impulse.length() * 10), 8, 16);
    if (impulse.lengthSqr() > 1) throwTicks = 6;
    for (int j = Math.max(left == null ? 0 : left + 1, index - spread);
        j <= Math.min(right == null ? end() : right - 1, index + spread);
        j++) {
      previous.set(
          j, points.get(j).subtract(impulse.scale(1 - Math.abs(j - index) / (spread + 2.0))));
    }
  }

  // The eye stays at a vertex while the last fraction of a link runs
  // through it. Adjacent spans share the same material coordinate.
  private double material(int i) {
    var pin = supports.get(i);
    return i * .5 + (pin == null ? 0 : pin.offset);
  }

  double stock(int a, int b) {
    return Math.abs(material(b) - material(a));
  }

  private double spare(int start, int stop) {
    double span = 0;
    for (int i = start; i < stop; i++) span += points.get(i).distanceTo(points.get(i + 1));
    return stock(start, stop) - span;
  }

  // Count usable stock along the routed path. Compressing individual links
  // measures stretch, but misses slack in a long sag or a folded strand.
  double guideSlack(int hand, int ring, Terrain terrain, List<Integer> holders) {
    return transfer(ring, Integer.signum(ring - hand), terrain, holders, 0, List.of());
  }

  private double transfer(
      int ring,
      int direction,
      Terrain terrain,
      List<Integer> holders,
      double requested,
      List<Load> loads) {
    boolean move = requested > 0;
    double spare = 0;
    List<Integer> route = new ArrayList<>();
    for (int current = ring; direction != 0 && isRing(current); ) {
      if (holders.contains(current) || stoppers.containsKey(current + direction)) break;
      if (move) route.add(current);
      Integer next = direction > 0 ? supports.higherKey(current) : supports.lowerKey(current);
      int stop = next == null ? (direction > 0 ? end() : 0) : next;
      for (int index : holders) {
        if ((index - current) * direction > 0 && (stop - index) * direction > 0) stop = index;
      }
      boolean free = !holders.contains(stop) && loose(stop);
      double minimum = free ? .5 : pathLength(current, stop, terrain);
      // The predicted vertex can trail the hand, especially on a fast
      // ascent. Never take stock needed for the actual hand position.
      for (var load : loads)
        if (load.hand != null && Math.round(load.index) == stop)
          minimum = handReach(current, stop, load.hand, minimum);
      double available = stock(current, stop) - Math.max(.5, minimum);

      if (next != null && stop != next) {
        // The grip may have moved under gravity before length projection.
        // Never donate what is needed to reach the next fixed support.
        available = Math.min(available, stock(current, next) - pathLength(current, next, terrain));
      }
      spare += Math.max(0, available);
      if (move && spare > 1.e-6) {
        double amount = Math.min(requested, spare);
        for (int i = route.size() - 1; i >= 0; i--) {
          int index = route.get(i);
          Support eye = supports.remove(index);
          double offset = eye.offset + direction * amount;
          if (offset >= .25 || offset < -.25) {
            index += direction;
            offset -= direction * .5;
          }
          pin(index, new Support(eye.block, eye.face, eye.kind, eye.pin, offset));
        }
        settle(Math.min(current, stop), Math.max(current, stop) + 1);
        return amount;
      }
      if (holders.contains(stop) || current == stop) break;
      current = stop;
    }
    return spare;
  }

  private boolean isRing(int index) {
    var support = supports.get(index);
    return support != null && support.kind == Kind.RING;
  }

  private double pathLength(int from, int to, Terrain terrain) {
    Vec3 start = points.get(from), stop = points.get(to);
    double length = start.distanceTo(stop);
    if (Math.abs(from - to) <= 1) return length;
    // Keep collision queries local even on a long diagonal between eyes.
    int steps = (int) Math.ceil(length / 2);
    Vec3 a = start;
    for (int n = 1; n <= steps; n++) {
      Vec3 b = start.lerp(stop, n / (double) steps);
      if (terrain.correction(a, b) != null) {
        int mid = (from + to) / 2;
        return pathLength(from, mid, terrain) + pathLength(mid, to, terrain);
      }
      a = b;
    }
    return length;
  }

  private double handReach(int ring, int grip, Vec3 hand, double routed) {
    Vec3 eye = points.get(ring);
    return eye.distanceTo(hand) + Math.max(0, routed - eye.distanceTo(points.get(grip)));
  }

  private record Pull(double tension, double reach) {
    static final Pull NONE = new Pull(0, 0);
  }

  private Pull pull(int ring, int dir, List<Load> loads, Terrain terrain) {
    Integer fixed = dir < 0 ? supports.lowerKey(ring) : supports.higherKey(ring);
    int limit = fixed == null ? (dir < 0 ? 0 : end()) : fixed;
    Load grip = null;
    for (Load load : loads) {
      int index = (int) Math.round(load.index);
      if ((index - ring) * dir > 0 && (limit - index) * dir >= 0) {
        limit = index;
        grip = load;
      }
    }
    if (ring == limit || fixed != null && grip == null) return Pull.NONE;
    if (grip != null && grip.hand != null) {
      // A moving fold stretches transiently even with slack to spare. Only
      // the route to the hand can demand more material through the eye.
      double reach = handReach(ring, limit, grip.hand, pathLength(ring, limit, terrain));
      double deficit = reach - stock(limit, ring);
      // A prescribed grip cannot be counterbalanced by the weight of
      // the loose tail. Restore reach before passive sliding resumes.
      return deficit > 1.e-6 ? new Pull(0, deficit) : Pull.NONE;
    }
    if (grip != null) {
      // The rider divides the line. Stretch on the far side of the fist
      // cannot pull rope through this eye.
      double demand = pathLength(ring, limit, terrain) - stock(limit, ring);
      double swing = grip.force.horizontalDistance();
      return new Pull(Math.max(0, demand + .1 * swing), 0);
    }
    // Gravity has already predicted a position inside the floor. Start the
    // support probe at the last collision-resolved position.
    Vec3 tip = previous.get(limit);
    double drop = points.get(ring).y - tip.y;
    if (drop <= .2
        || spare(Math.min(ring, limit), Math.max(ring, limit)) >= -.00375
        || terrain.sweep(tip, tip.add(0, -.05, 0)).y > tip.y - .04) return Pull.NONE;
    return new Pull(drop * .01, 0);
  }

  private void slide(Terrain terrain, List<Load> loads) {
    if (slideDelay > 0) {
      slideDelay--;
      return;
    }
    for (var entry : supports.entrySet()) {
      if (entry.getValue().kind != Kind.RING) continue;
      int index = entry.getKey();
      Pull left = pull(index, -1, loads, terrain), right = pull(index, 1, loads, terrain);
      double demand = left.reach - right.reach;
      double force = demand != 0 ? demand : left.tension - right.tension;
      if (demand == 0 && Math.abs(force) <= .00375) continue;
      List<Integer> holders =
          loads.isEmpty() ? List.of() : loads.stream().map(l -> (int) Math.round(l.index)).toList();
      double amount = demand == 0 ? .5 : Math.min(.5, Math.abs(demand));
      if (transfer(index, force > 0 ? 1 : -1, terrain, holders, amount, loads) > 0) {
        slideDelay = loads.isEmpty() ? 2 : 0;
        return;
      }
    }
  }

  void step(long time, Terrain terrain, List<Load> loads) {
    if (end() == 0) return;
    if (loads.isEmpty() && restingPile(terrain)) return;
    if (!loads.isEmpty()) idleTicks = 0;
    boolean settleStart = false, settleEnd = gathering, carried = false;
    int first = supports.firstKey(), last = supports.lastKey();
    for (var load : loads) {
      int at = (int) Math.round(load.index);
      first = Math.min(first, at);
      last = Math.max(last, at);
    }
    // Only a free run can accelerate without loading a hand or a span.
    boolean falling = throwTicks == 0;
    double speedLimit = throwTicks > 0 ? .9 : .5;
    if (throwTicks > 0) throwTicks--;
    gathering = false;
    for (Load load : loads) {
      if (load.hand != null) carried = true;
      int tip = (int) load.index;
      if (load.hand == null
          || supports.containsKey(tip)
          || points.get(tip).distanceToSqr(load.hand) <= .25) continue;
      if (tip < supports.firstKey()) settleStart = true;
      else if (tip > supports.lastKey()) settleEnd = true;
    }
    double phase = time * .052 + (id.getLeastSignificantBits() & 127);
    var resting = new BitSet(points.size());
    var nearEye = new BitSet(points.size());
    supports.forEach(
        (i, s) -> {
          if (s.kind == Kind.RING) nearEye.set(Math.max(0, i - 2), i + 3);
        });
    // Saved, thrown and added points all store one tick of velocity.
    for (int i = 0; i <= end(); i++) previous.set(i, points.get(i).lerp(previous.get(i), .5));
    for (int half = 0; half < 2; half++) {
      for (int i = 0; i <= end(); i++) {
        if (supports.containsKey(i)) continue;
        Vec3 p = points.get(i);
        Vec3 old = previous.get(i);
        boolean freeFall =
            falling
                && (i < first || i > last)
                && !nearEye.get(i)
                && !contactZone.get(i)
                && old.y - p.y > .008;
        double damping = nearEye.get(i) ? .60 : .955;
        double x = (p.x - old.x) * damping, z = (p.z - old.z) * damping;
        double y = (p.y - old.y) * (freeFall ? .99 : damping);
        double limit = freeFall ? 1 : speedLimit;
        double speedSq = x * x + y * y + z * z;
        double scale = speedSq > limit * limit ? limit / Math.sqrt(speedSq) : 1;
        previous.set(i, p);
        // At two steps per tick gravity contributes a quarter of the
        // full-tick displacement. Air drag acts on velocity at each step.
        points.set(
            i,
            p.add(
                x * scale + .000325 * Math.cos(phase + i * .04),
                y * scale - (freeFall ? .0196 : .01075),
                z * scale + .00025 * Math.sin(phase * .8)));
      }
      for (Load load : loads) {
        int i = (int) Math.round(load.index);
        if (supports.containsKey(i)) continue;
        Vec3 p = points.get(i);
        points.set(i, load.hand == null ? p.add(load.force.scale(.35)) : p.lerp(load.hand, .9));
      }
      if (half == 0) slide(terrain, loads);
      // A little bending stiffness rounds a falling coil without straightening its folds.
      for (int i = 1; i < end(); i++) {
        if (!supports.containsKey(i)) {
          var midpoint = points.get(i - 1).lerp(points.get(i + 1), .5);
          points.set(i, points.get(i).lerp(midpoint, .017));
        }
      }
      boolean hanging = !loads.isEmpty() && !carried;
      int passes = hanging ? 8 : 4;
      links.relax(this, passes, hanging ? first : -1, hanging ? last : -1);
      constrainLoads(terrain, loads, false);
      resting.clear();
      contactZone.clear();
      for (int i = 0; i <= end(); i++) {
        if (supports.containsKey(i)) continue;
        Vec3 p = points.get(i);
        Vec3 hit = terrain.sweep(previous.get(i), p);
        if (hit.y > p.y + 1e-6) {
          resting.set(i);
          // Spread the impact over nearby links before the next half-step.
          contactZone.set(Math.max(0, i - 5), i + 6);
        }
        points.set(i, hit);
      }
      if (!resting.isEmpty()) {
        floorFriction(resting, loads);
        drawTail(terrain, resting, loads);
        new RopeFolds(this, terrain, loads).settle(resting);
        if (!loads.isEmpty()) constrainLoads(terrain, loads, true);
      }
      int contacts = hanging ? 12 : 4;
      for (int pass = 0; pass < contacts; pass++) {
        boolean moved = RopeTerrain.resolve(points, supports::containsKey, terrain, previous);
        if (!moved || pass == contacts - 1 || carried) break;
        for (int i = 1; i <= end(); i++) relaxContact(i - 1, i);
        for (int i = end(); i > 0; i--) relaxContact(i - 1, i);
      }
      // Picking up the end or taking in a full block moves several links at once.
      // Don't turn that one-off correction into a whip past the player's head.
      if (half == 0) {
        if (settleStart) settle(0, supports.firstKey());
        if (settleEnd) settle(supports.lastKey() + 1, points.size());
      }
    }
    for (int i = 0; i <= end(); i++) previous.set(i, points.get(i).lerp(previous.get(i), 2));
  }

  // Internal contact corrections can keep stirring an unloaded pile. Sleep
  // only on a continuous level floor, and recheck the footprint for removed blocks.
  private boolean restingPile(Terrain terrain) {
    if (idleRevision != revision) {
      idleRevision = revision;
      idleTicks = 0;
    }
    if (supports.size() != 1 || !supports.containsKey(0) && !supports.containsKey(end()))
      return false;
    if (idleTicks < 42) {
      idleTicks++;
      return false;
    }
    double floor = Double.POSITIVE_INFINITY;
    double motion = 0;
    for (int i = 0; i <= end(); i++) {
      Vec3 p = points.get(i);
      motion += p.distanceToSqr(previous.get(i));
      if (motion > .08 * .08 * end()) return false;
      floor = Math.min(floor, p.y);
    }
    int anchor = supports.firstKey();
    for (int i = 0; i <= end(); i++) {
      if (i == anchor) continue;
      Vec3 p = points.get(i);
      if (p.y > floor + .5 && Math.abs(i - anchor) > 4) return false;
      Vec3 below = new Vec3(p.x, floor - .05, p.z);
      if (Math.abs(terrain.sweep(p, below).y - floor) > .002) return false;
      if (terrain.correction(points.get(i + (anchor == 0 ? -1 : 1)), p) != null) return false;
    }
    settle(0, points.size());
    return true;
  }

  private void drawTail(Terrain terrain, BitSet resting, List<Load> loads) {
    for (var load : loads) {
      if (load.hand != null) continue;
      int grip = (int) Math.round(load.index);
      int dir = grip > supports.lastKey() ? 1 : grip < supports.firstKey() ? -1 : 0;
      if (dir == 0) continue;
      int tip = dir > 0 ? end() : 0;
      if (loads.stream().anyMatch(other -> other != load && (other.index - grip) * dir > 0))
        continue;
      int lip = dir > 0 ? resting.nextSetBit(grip + 1) : resting.previousSetBit(grip - 1);
      if (lip < 0) continue;
      double drop = points.get(lip).y - points.get(grip).y;
      if (drop <= .35) continue;
      // Transmit the pull over each step. A horizontal floor impulse alone
      // cannot lift a loose tail back up the riser behind the edge.
      double speed = .065 * Math.min(1, drop / 1.5);
      for (int i = tip; (i - grip) * dir > 1; i -= dir) {
        Vec3 p = points.get(i), next = points.get(i - dir);
        if (p.y < points.get(grip).y || next.distanceToSqr(p) < .12) continue;
        Vec3 toward = next.subtract(p).normalize();
        Vec3 shifted = terrain.sweep(p, p.add(toward.scale(speed)));
        points.set(i, shifted);
        previous.set(i, previous.get(i).add(shifted.subtract(p)));
      }
    }
  }

  private void floorFriction(BitSet resting, List<Load> loads) {
    boolean unloaded = loads.isEmpty();
    int first = supports.firstKey(), last = supports.lastKey();
    for (int i = resting.nextSetBit(0); i >= 0; i = resting.nextSetBit(i + 1)) {
      Vec3 p = points.get(i);
      Vec3 old = previous.get(i);
      // Gravity on the hanging links already pulls the strand. As the
      // overhang grows a smaller share of the moving mass rubs on the floor.
      double drop = i < first ? p.y - points.getFirst().y : i > last ? p.y - points.getLast().y : 0;
      // A hanging rider loads the bend between the grip and a loose tail.
      // A fixed strand or another support must not inherit that pull.
      int pull = 0;
      for (var load : loads) {
        if (load.hand != null || i >= first && i <= last) continue;
        int at = (int) Math.round(load.index);
        Integer barrier = supports.ceilingKey(Math.min(i, at));
        if (at == i || barrier != null && barrier <= Math.max(i, at)) continue;
        double weight = p.y - points.get(at).y;
        if (weight > 0 && (pull == 0 || weight > drop)) {
          pull = Integer.signum(at - i);
          drop = weight;
        }
      }
      double drag = .32 / (1 + Math.max(0, drop));
      double speed = p.subtract(old).horizontalDistance();
      if (unloaded && speed < .008 && drop <= 0 && Math.abs(old.y - p.y) < 1.e-6) {
        points.set(i, old);
      } else {
        Vec3 damped = old.lerp(p, drag);
        if (drop > 0 && i > 0 && i < end()) {
          int sign = pull != 0 ? pull : i < first ? -1 : 1;
          Vec3 ahead = points.get(i + sign);
          if (p.distanceToSqr(ahead) > .4 * .4) {
            // At a right-angle lip the next link pulls vertically into the
            // block. Resolve the hanging weight along the floor tangent.
            Vec3 tangent = ahead.subtract(points.get(i - sign)).multiply(1, 0, 1).normalize();
            damped =
                damped.subtract(tangent.scale((pull == 0 ? .01075 : .03225) * drop / (drop + 1)));
          }
        }
        previous.set(i, damped);
      }
    }
  }

  private void settle(int first, int limit) {
    for (int i = first; i < limit; i++) previous.set(i, points.get(i));
  }

  private void constrainLoads(Terrain terrain, List<Load> loads, boolean swept) {
    // Treat a hand as a moving constraint for this step only. Pinning it in
    // supports would make it persistent and would change retrieval and cuts.
    // The second pass runs after collision detection. Constraining a long
    // span again must not pull a link back through the step it just cleared.
    Terrain contact = swept ? terrain : null;
    TreeSet<Integer> held = null;
    for (var load : loads) {
      if (load.hand == null) continue;
      int index = (int) Math.round(load.index);
      if (held == null) held = new TreeSet<>(supports.keySet());
      if (!held.add(index)) continue;
      Integer left = held.lower(index), right = held.higher(index);
      Vec3 hand = load.hand;
      if (left != null && right != null)
        hand =
            reachable(
                hand, points.get(left), points.get(right), stock(index, left), stock(index, right));
      else if (left != null) hand = within(hand, points.get(left), stock(index, left));
      else if (right != null) hand = within(hand, points.get(right), stock(index, right));
      points.set(index, hand);
      if (left != null) tension(index, left, contact, terrain);
      if (right != null) tension(index, right, contact, terrain);
    }
    if (supports.size() > 1) {
      int start = supports.firstKey();
      for (int stop : supports.navigableKeySet().tailSet(start, false)) {
        if (held == null || held.higher(start) == stop) {
          Vec3 a = points.get(start), b = points.get(stop);
          // Local link relaxation alone leaves long spans stretched under
          // their own weight. Bound both ends without cutting a terrain bend.
          if (!swept
              && stop - start > 1
              && pathLength(start, stop, terrain) <= a.distanceTo(b) + 1.e-6) {
            if (span == null || span.capacity() <= stop - start) span = new RopeSpan(points.size());
            span.project(this, start, stop, loads);
          }
        }
        start = stop;
      }
    }
    int first = held == null ? supports.firstKey() : held.first();
    int last = held == null ? supports.lastKey() : held.last();
    for (int i = end(); i > last; i--) limit(i, last, terrain);
    for (int i = 0; i < first; i++) limit(i, first, terrain);
  }

  private void tension(int tip, int fixed, Terrain terrain, Terrain world) {
    if (terrain == null
        && Math.abs(tip - fixed) > 2
        && points.get(tip).distanceTo(points.get(fixed)) < stock(tip, fixed) - 1.e-6
        && pathLength(tip, fixed, world) <= points.get(tip).distanceTo(points.get(fixed)) + 1.e-6) {
      if (span == null || span.capacity() <= Math.abs(tip - fixed))
        span = new RopeSpan(points.size());
      span.project(this, Math.min(tip, fixed), Math.max(tip, fixed), List.of());
    }
    int sign = Integer.signum(fixed - tip);
    Vec3 pin = points.get(fixed), from = points.get(tip);
    for (int i = tip + sign; i != fixed; i += sign) {
      from = reachable(points.get(i), from, pin, stock(i, i - sign), stock(fixed, i));
      if (terrain != null && from != points.get(i)) from = terrain.sweep(points.get(i), from);
      points.set(i, from);
    }
  }

  private static Vec3 within(Vec3 point, Vec3 center, double radius) {
    if (point.distanceToSqr(center) <= radius * radius) return point;
    return center.add(point.subtract(center).normalize().scale(radius));
  }

  // A carried end drives the strand. Each link must reach the preceding point
  // and leave enough length to reach the pin, even on the first taut tick.
  private static Vec3 reachable(Vec3 point, Vec3 from, Vec3 pin, double length, double remaining) {
    Vec3 near = within(point, from, length);
    if (near.distanceToSqr(pin) <= remaining * remaining) return near;
    Vec3 far = within(point, pin, remaining);
    if (far.distanceToSqr(from) <= length * length) return far;
    // Both spheres bind. Preserve the bend direction on their intersection circle.
    double distance = from.distanceTo(pin);
    if (distance < 1.e-6) return near;
    Vec3 axis = pin.subtract(from).scale(1 / distance);
    double offset =
        (distance * distance + length * length - remaining * remaining) / (2 * distance);
    if (offset >= length - 1.e-10) return from.add(axis.scale(length));
    Vec3 radial = point.subtract(from);
    radial = radial.subtract(axis.scale(radial.dot(axis))).normalize();
    return from.add(axis.scale(offset))
        .add(radial.scale(Math.sqrt(Math.max(0, length * length - offset * offset))));
  }

  private void limit(int i, int fixed, Terrain terrain) {
    int sign = Integer.signum(fixed - i);
    int span = Math.abs(fixed - i);
    Vec3 point = points.get(i);
    for (int step = 1; ; step = Math.min(span, step * 2)) {
      Vec3 anchor = points.get(i + sign * step);
      double max = step == span ? stock(i, fixed) : step * .5;
      if (point.distanceToSqr(anchor) > max * max) {
        point = anchor.add(point.subtract(anchor).normalize().scale(max));
      }
      if (step == span) break;
    }
    if (point != points.get(i)) {
      Vec3 old = previous.get(i);
      Vec3 corrected = terrain.sweep(old, point);
      // A reach correction may stop outward motion, but must not launch the
      // link back up the strand when a long fall takes up the last slack.
      Vec3 inward = corrected.subtract(points.get(i)).normalize();
      double impulse = corrected.subtract(old).dot(inward);
      if (impulse > 0) previous.set(i, old.add(inward.scale(impulse)));
      points.set(i, corrected);
    }
  }

  private void relaxContact(int a, int b) {
    Vec3 p = points.get(a), q = points.get(b);
    double length = p.distanceTo(q);
    if (length < 1e-6) return;
    boolean fixedA = supports.containsKey(a), fixedB = supports.containsKey(b);
    if (fixedA && fixedB) return;
    // Soft compression keeps laid rope visible without making it push like a rod.
    double rest = fixedA || fixedB ? stock(a, b) : .5;
    double error = length >= rest ? length - rest : (length - rest) * .003;
    Vec3 pull = q.subtract(p).scale(error / length * (fixedA || fixedB ? 1 : .5));
    if (!fixedA) {
      points.set(a, p.add(pull));
      previous.set(a, previous.get(a).add(pull));
    }
    if (!fixedB) {
      points.set(b, q.subtract(pull));
      previous.set(b, previous.get(b).subtract(pull));
    }
  }

  record Load(double index, Vec3 force, Vec3 hand) {
    Load(double index, Vec3 force) {
      this(index, force, null);
    }
  }
}
