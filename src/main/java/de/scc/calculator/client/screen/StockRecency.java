package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Remembers the round in which each stack last changed so the terminal can
 * sort by recency.
 *
 * <p>Ported from SCC 1.6.5 {@code network.StockRecency}. In the Fabric port it
 * lives with the other terminal model classes and diffs
 * {@link TerminalSnapshotPayload.Entry} instead of the old
 * {@code TerminalBlockEntity.Entry}. Entries without a resolvable
 * {@link StackKey} (chemical rows without a display stack, source and soul
 * rows) cannot be tracked by this key-only structure; they simply keep no
 * recency stamp.</p>
 */
public final class StockRecency {
   private static final int LIMIT = 20000;
   private static final Map<StackKey, Long> CHANGED = new HashMap<>();
   private static long round;

   private StockRecency() {
   }

   public static synchronized long nextRound() {
      return ++round;
   }

   public static synchronized void mark(StackKey key, long round) {
      if (key != null) {
         CHANGED.put(key, round);
         if (CHANGED.size() > LIMIT) {
            forgetOlderHalf();
         }
      }
   }

   /** Marks every stack whose count differs between two terminal snapshots. */
   public static void markDiff(List<TerminalSnapshotPayload.Entry> previous,
                               List<TerminalSnapshotPayload.Entry> current) {
      if (previous != null && !previous.isEmpty() && current != null) {
         Map<StackKey, Long> counts = new HashMap<>(previous.size() * 2);

         for (TerminalSnapshotPayload.Entry entry : previous) {
            StackKey key = keyOf(entry);
            if (key != null) {
               counts.put(key, entry.count());
            }
         }

         long next = nextRound();

         for (TerminalSnapshotPayload.Entry entry : current) {
            StackKey key = keyOf(entry);
            if (key != null) {
               Long before = counts.get(key);
               if (before == null || before != entry.count()) {
                  mark(key, next);
               }
            }
         }
      }
   }

   public static synchronized long of(StackKey key) {
      Long value = key == null ? null : CHANGED.get(key);
      return value == null ? 0L : value;
   }

   public static synchronized void clear() {
      CHANGED.clear();
   }

   /** Resolves the stack key the snapshot carries, or null when it has none. */
   private static StackKey keyOf(TerminalSnapshotPayload.Entry entry) {
      try {
         return StackKey.decode(entry.variantKey());
      } catch (RuntimeException error) {
         return null;
      }
   }

   private static void forgetOlderHalf() {
      long[] rounds = CHANGED.values().stream().mapToLong(Long::longValue).sorted().toArray();
      long median = rounds[rounds.length / 2];
      CHANGED.values().removeIf(value -> value < median);
      if (CHANGED.size() > LIMIT) {
         CHANGED.values().removeIf(value -> value <= median);
      }
   }
}
