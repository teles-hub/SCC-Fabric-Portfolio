package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.AutoCompress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.Item;

/**
 * Groups items that belong to the same compression family (through the
 * reversible 9-to-1 / 4-to-1 table) and keeps the terminal stock consistent
 * when one member is taken or added.
 *
 * <p>Ported from SCC 1.6.5 {@code client.screen.StockFamilies}. It needs no
 * NeoForge API in the Fabric port: only {@link StackKey}, {@link Item} and the
 * ported {@link AutoCompress.Pair} table.</p>
 */
public final class StockFamilies {
   private static Map<Item, AutoCompress.Pair> cachedFor;
   private static Map<Item, List<Item>> members = Map.of();

   private StockFamilies() {
   }

   public static Map<Item, AutoCompress.Pair> pairsOf(Map<StackKey, Long> stock) {
      return stock instanceof Stock s ? s.pairs() : Map.of();
   }

   private static synchronized List<Item> family(Map<Item, AutoCompress.Pair> pairs, Item item) {
      if (pairs != cachedFor) {
         IdentityHashMap<Item, List<Item>> byItem = new IdentityHashMap<>();
         IdentityHashMap<Item, List<Item>> byTop = new IdentityHashMap<>();
         ArrayList<Item> items = new ArrayList<>();

         for (AutoCompress.Pair pair : pairs.values()) {
            if (!items.contains(pair.lower())) {
               items.add(pair.lower());
            }

            if (!items.contains(pair.upper())) {
               items.add(pair.upper());
            }
         }

         for (Item member : items) {
            byTop.computeIfAbsent(top(pairs, member), ignored -> new ArrayList<>()).add(member);
         }

         for (List<Item> group : byTop.values()) {
            for (Item member : group) {
               byItem.put(member, group);
            }
         }

         members = byItem;
         cachedFor = pairs;
      }

      return members.getOrDefault(item, List.of());
   }

   private static Item top(Map<Item, AutoCompress.Pair> pairs, Item item) {
      Item current = item;

      for (int depth = 0; depth < 16; depth++) {
         AutoCompress.Pair pair = pairs.get(current);
         if (pair == null) {
            return current;
         }

         current = pair.upper();
      }

      return current;
   }

   static boolean member(Map<Item, AutoCompress.Pair> pairs, StackKey key) {
      return !pairs.isEmpty() && key != null && key.plain() && !family(pairs, key.item()).isEmpty();
   }

   static void take(Map<StackKey, Long> stock, Map<Item, AutoCompress.Pair> pairs, StackKey key, long amount) {
      List<Item> family = family(pairs, key.item());
      Map<Item, Long> loose = looseOf(stock, pairs, family);
      takeLoose(loose, pairs, key.item(), amount, 0);
      writeBack(stock, pairs, family, loose);
   }

   static void add(Map<StackKey, Long> stock, Map<Item, AutoCompress.Pair> pairs, StackKey key, long amount) {
      List<Item> family = family(pairs, key.item());
      Map<Item, Long> loose = looseOf(stock, pairs, family);
      loose.merge(key.item(), amount, Long::sum);
      writeBack(stock, pairs, family, loose);
   }

   private static Map<Item, Long> looseOf(Map<StackKey, Long> stock, Map<Item, AutoCompress.Pair> pairs, List<Item> family) {
      IdentityHashMap<Item, Long> loose = new IdentityHashMap<>();

      for (Item item : family) {
         long raw = stock.getOrDefault(StackKey.of(item), 0L);
         AutoCompress.Pair pair = pairs.get(item);
         long packed = pair == null ? 0L : mul(stock.getOrDefault(StackKey.of(pair.upper()), 0L), pair.n());
         loose.put(item, Math.max(0L, raw - packed));
      }

      return loose;
   }

   private static void takeLoose(Map<Item, Long> loose, Map<Item, AutoCompress.Pair> pairs, Item item, long amount, int depth) {
      long left = loose.getOrDefault(item, 0L);
      long taken = Math.min(left, amount);
      left -= taken;
      long missing = amount - taken;
      if (missing > 0L && depth < 16) {
         AutoCompress.Pair pair = pairs.get(item);
         if (pair != null) {
            long uppers = (missing + pair.n() - 1L) / pair.n();
            takeLoose(loose, pairs, pair.upper(), uppers, depth + 1);
            left += uppers * pair.n() - missing;
            missing = 0L;
         }
      }

      loose.put(item, Math.max(0L, left));
   }

   private static void writeBack(Map<StackKey, Long> stock, Map<Item, AutoCompress.Pair> pairs, List<Item> family, Map<Item, Long> loose) {
      IdentityHashMap<Item, Long> memo = new IdentityHashMap<>();

      for (Item item : family) {
         long total = totalOf(item, pairs, loose, memo, 0);
         StackKey key = StackKey.of(item);
         Long previous = stock.get(key);
         if (total <= 0L) {
            if (previous != null && previous != 0L) {
               stock.put(key, 0L);
            }
         } else if (previous == null || previous != total) {
            stock.put(key, total);
         }
      }
   }

   private static long totalOf(Item item, Map<Item, AutoCompress.Pair> pairs, Map<Item, Long> loose, Map<Item, Long> memo, int depth) {
      Long cached = memo.get(item);
      if (cached != null) {
         return cached;
      }

      long total = loose.getOrDefault(item, 0L);
      AutoCompress.Pair pair = pairs.get(item);
      if (pair != null && depth < 16) {
         total += mul(totalOf(pair.upper(), pairs, loose, memo, depth + 1), pair.n());
      }

      memo.put(item, total);
      return total;
   }

   private static long mul(long left, long right) {
      if (left <= 0L) {
         return 0L;
      } else {
         return left > 2305843009213693951L / right ? 2305843009213693951L : left * right;
      }
   }

   public static final class Stock extends HashMap<StackKey, Long> {
      private final Map<Item, AutoCompress.Pair> pairs;

      public Stock(Map<StackKey, Long> stock, Map<Item, AutoCompress.Pair> pairs) {
         super(stock);
         this.pairs = pairs;
      }

      public Map<Item, AutoCompress.Pair> pairs() {
         return this.pairs;
      }
   }
}
