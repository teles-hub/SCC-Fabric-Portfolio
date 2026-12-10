package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.Ae2Book;
import de.scc.calculator.client.TradeBook;
import de.scc.calculator.network.CraftOrders;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.network.ProcessingCalculatorBlockEntity;
import de.scc.calculator.network.SccCalculationCrafterBlockEntity;
import de.scc.calculator.network.SccNetworkBlockEntity;
import de.scc.calculator.network.SccNetworkScanner;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SubstanceItem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Cost/machine/time preview of an order plan.
 *
 * <p>Ported from SCC 1.6.5 {@code client.screen.OrderPreview}. The only Fabric
 * adaptation is the network scan: {@code NetworkView}/{@code NetworkScanner}
 * become {@link SccNetworkView}/{@link SccNetworkScanner},
 * {@code NetworkBlockEntity} becomes {@link SccNetworkBlockEntity}, the
 * processor tier comes from {@link ProcessingCalculatorBlockEntity#tierFromBlock()}
 * and the crafters are {@link SccCalculationCrafterBlockEntity}. The rest is
 * the original arithmetic unchanged.</p>
 */
public final class OrderPreview {
   private static final int MAX_COSTS = 44;
   private static final int FALLBACK_TICKS = 40;
   private static final int MAX_NAMES = 4;
   private static final long RATES_NANOS = 5_000_000_000L;
   @Nullable
   private static BlockPos ratesFor;
   private static long ratesAt;
   private static int[] ratesCache = new int[]{40, 40, 1};

   private OrderPreview() {
   }

   @Nullable
   public static OrderPreview.Info of(StackKey item, long amount, Map<StackKey, Long> stock, @Nullable BlockPos terminal) {
      return item != null && amount > 0L ? fromSteps(planSteps(item, amount, stock), stock, terminal) : null;
   }

   @Nullable
   public static List<CraftStep> planSteps(StackKey item, long amount, Map<StackKey, Long> stock) {
      if (item != null && amount > 0L) {
         List<CraftStep> steps;
         try {
            steps = Ae2Book.plan(item, amount);
            if (steps == null || steps.isEmpty()) {
               steps = CraftSim.plan(item, amount, stock);
            }

            if (steps == null || steps.isEmpty()) {
               steps = TradeBook.plan(item, (int)Math.max(1L, Math.min(CraftOrders.limit(item), amount)), stock);
            }
         } catch (Throwable failure) {
            return null;
         }

         return steps != null && !steps.isEmpty() ? steps : null;
      } else {
         return null;
      }
   }

   @Nullable
   public static OrderPreview.Info fromSteps(@Nullable List<CraftStep> steps, Map<StackKey, Long> stock, @Nullable BlockPos terminal) {
      if (steps != null && !steps.isEmpty()) {
         int[] rates = rates(terminal);
         int ticksPerCraft = rates[0];
         int crafterTicks = rates[1];
         int crafterParallel = rates[2];
         LinkedHashSet<String> machines = new LinkedHashSet<>();
         long crafts = 0L;
         long ticks = 0L;
         boolean chance = false;

         for (CraftStep step : steps) {
            crafts += step.crafts();
            if (step.chancy()) {
               chance = true;
            }

            if (step.isAe2()) {
               machines.add(Component.translatable(step.isRs() ? "scc.gui.order.rs" : "scc.gui.order.ae2").getString());
            } else if (step.isCrafting()) {
               machines.add(Component.translatable("block.scc.calculation_crafter").getString());
               ticks += Math.max(1L, (step.crafts() + crafterParallel - 1L) / crafterParallel) * crafterTicks;
            } else {
               String machine = nameOf(step.machineId());
               if (!machine.isEmpty()) {
                  machines.add(machine);
               }

               ticks += step.crafts() * ticksPerCraft;
            }
         }

         ArrayList<String> names = new ArrayList<>(machines);
         if (names.size() > 4) {
            int more = names.size() - 4;
            names = new ArrayList<>(names.subList(0, 4));
            names.add("+" + more);
         }

         return new OrderPreview.Info(steps.size(), crafts, names, ticks, costs(steps, stock), chance);
      } else {
         return null;
      }
   }

   private static List<OrderPreview.Cost> costs(List<CraftStep> steps, Map<StackKey, Long> stock) {
      HashMap<StackKey, Long> promised = new HashMap<>();
      LinkedHashMap<StackKey, Long> needed = new LinkedHashMap<>();
      HashMap<StackKey, Long> returned = new HashMap<>();
      HashMap<StackKey, Long> returnedPeak = new HashMap<>();
      boolean anyReturns = false;

      for (CraftStep step : steps) {
         anyReturns |= !step.returns().isEmpty();
      }

      for (CraftStep step : steps) {
         promised.merge(step.output(), step.promised(), Long::sum);

         for (CraftStep.Ing input : step.inputs()) {
            if (input.consumed()) {
               long count = Math.max(1, input.count()) * step.crafts();
               needed.merge(input.item(), count, Long::sum);
               if (anyReturns) {
                  returnedPeak.merge(input.item(), returned.merge(input.item(), count, Long::sum), Math::max);
               }
            }
         }

         for (CraftStep.Ing back : step.returns()) {
            returned.merge(back.item(), -Math.max(1, back.count()) * step.crafts(), Long::sum);
         }

         for (CraftStep.Fluid fluid : step.fluids()) {
            if (!fluid.optional() && fluid.amount() > 0) {
               ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid.fluid());
               StackKey key = id == null ? null : SubstanceItem.fluidKey(id.toString());
               if (key != null) {
                  needed.merge(key, fluid.amount() * step.crafts(), Long::sum);
               }
            }
         }

         for (CraftStep.Chem chemical : step.chemicals()) {
            StackKey key = SubstanceItem.chemicalKey(chemical.id());
            if (key != null) {
               needed.merge(key, Math.max(1L, chemical.mbPerRun()) * step.crafts(), Long::sum);
            }
         }
      }

      if (anyReturns) {
         for (CraftStep step : steps) {
            for (CraftStep.Ing back : step.returns()) {
               Long peak = returnedPeak.get(back.item());
               if (peak != null) {
                  needed.put(back.item(), Math.max(0L, peak));
               }
            }
         }
      }

      ArrayList<OrderPreview.Cost> costs = new ArrayList<>(needed.size());

      for (Entry<StackKey, Long> entry : needed.entrySet()) {
         long total = entry.getValue();
         if (total > 0L) {
            long crafted = Math.min(total, promised.getOrDefault(entry.getKey(), 0L));
            long missing = total - crafted;
            long stored = Math.min(missing, have(entry.getKey(), stock));
            if (SubstanceItem.is(entry.getKey())) {
               stored = missing;
            }

            costs.add(new OrderPreview.Cost(entry.getKey(), stored, crafted, missing - stored));
         }
      }

      costs.sort((left, right) -> {
         int byRank = Integer.compare(rank(left), rank(right));
         return byRank != 0 ? byRank : Long.compare(right.total(), left.total());
      });
      return costs.size() > MAX_COSTS ? List.copyOf(costs.subList(0, MAX_COSTS)) : List.copyOf(costs);
   }

   public static List<OrderPreview.Cost> gap(StackKey item, long amount, Map<StackKey, Long> stock) {
      if (item != null && amount > 0L) {
         CraftSim.Result result;
         try {
            result = CraftSim.check(item, amount, stock);
         } catch (Throwable failure) {
            return List.of();
         }

         return gapOf(result, stock);
      } else {
         return List.of();
      }
   }

   public static List<OrderPreview.Cost> gapOf(@Nullable CraftSim.Result result, Map<StackKey, Long> stock) {
      if (result == null) {
         return List.of();
      }

      List<OrderPreview.Cost> costs = costs(result.steps(), stock);
      Map<StackKey, Long> missing = result.missing();
      if (missing.isEmpty()) {
         return costs;
      }

      LinkedHashMap<StackKey, OrderPreview.Cost> merged = new LinkedHashMap<>();

      for (OrderPreview.Cost cost : costs) {
         merged.put(cost.item(), cost);
      }

      for (Entry<StackKey, Long> entry : missing.entrySet()) {
         StackKey machine = machineItem(result.machines().get(entry.getKey()));
         if (machine != null) {
            merged.putIfAbsent(machine, new OrderPreview.Cost(machine, 0L, 0L, 1L));
         } else {
            OrderPreview.Cost cost = merged.get(entry.getKey());
            if (cost == null) {
               merged.put(entry.getKey(), new OrderPreview.Cost(entry.getKey(), 0L, 0L, entry.getValue()));
            } else if (entry.getValue() > cost.missing()) {
               merged.put(entry.getKey(), new OrderPreview.Cost(entry.getKey(), cost.stored(), cost.crafted(), entry.getValue()));
            }
         }
      }

      ArrayList<OrderPreview.Cost> costsOut = new ArrayList<>(merged.values());
      costsOut.sort((left, right) -> {
         int byRank = Integer.compare(rank(left), rank(right));
         return byRank != 0 ? byRank : Long.compare(right.total(), left.total());
      });
      return costsOut.size() > MAX_COSTS ? List.copyOf(costsOut.subList(0, MAX_COSTS)) : List.copyOf(costsOut);
   }

   @Nullable
   private static StackKey machineItem(@Nullable String id) {
      if (id == null) {
         return null;
      }

      if (CraftSim.CRAFTER.equals(id)) {
         id = "scc:calculation_crafter";
      }

      ResourceLocation location = ResourceLocation.tryParse(id);
      return location != null && BuiltInRegistries.ITEM.containsKey(location) ? StackKey.of(BuiltInRegistries.ITEM.get(location)) : null;
   }

   private static long have(StackKey key, @Nullable Map<StackKey, Long> stock) {
      String substance = SubstanceItem.valueOf(key);
      if (substance != null) {
         if (substance.startsWith("fluid:")) {
            return CraftSim.fluidStock(substance.substring("fluid:".length()));
         }

         if (substance.startsWith("chemical:")) {
            return CraftSim.chemicalStock(substance.substring("chemical:".length()));
         }
      }

      return stock == null ? 0L : stock.getOrDefault(key, 0L);
   }

   private static int rank(OrderPreview.Cost cost) {
      if (cost.missing() > 0L) {
         return 0;
      } else {
         return cost.stored() > 0L ? 1 : 2;
      }
   }

   private static int[] rates(@Nullable BlockPos terminal) {
      long now = System.nanoTime();
      if (terminal != null && terminal.equals(ratesFor) && now - ratesAt < RATES_NANOS) {
         return ratesCache;
      }

      int ticksPerCraft = FALLBACK_TICKS;
      int crafterTicks = FALLBACK_TICKS;
      int crafterParallel = 1;
      SccNetworkView view = scan(terminal);
      if (view != null) {
         for (ProcessingCalculatorBlockEntity processor : view.processors()) {
            ticksPerCraft = Math.min(ticksPerCraft, processor.tierFromBlock().ticksPerOperation);
         }

         for (SccCalculationCrafterBlockEntity crafter : view.crafters()) {
            crafterTicks = Math.min(crafterTicks, Math.max(1, crafter.speed()));
            crafterParallel = Math.max(crafterParallel, crafter.capacity());
         }
      }

      int[] rates = new int[]{ticksPerCraft, crafterTicks, crafterParallel};
      if (terminal != null) {
         ratesFor = terminal.immutable();
         ratesAt = now;
         ratesCache = rates;
      }

      return rates;
   }

   @Nullable
   private static SccNetworkView scan(@Nullable BlockPos terminal) {
      if (terminal == null) {
         return null;
      }

      ClientLevel level = Minecraft.getInstance().level;
      if (level == null) {
         return null;
      }

      if (!(level.getBlockEntity(terminal) instanceof SccNetworkBlockEntity)) {
         return null;
      }

      try {
         return SccNetworkScanner.scan(level, terminal);
      } catch (Throwable failure) {
         return null;
      }
   }

   private static String nameOf(String id) {
      if (id != null && !id.isEmpty()) {
         ResourceLocation location = ResourceLocation.tryParse(id);
         return location != null && BuiltInRegistries.BLOCK.containsKey(location)
                 ? BuiltInRegistries.BLOCK.get(location).getName().getString()
                 : id;
      } else {
         return "";
      }
   }

   public static String duration(long ticks) {
      if (ticks <= 0L) {
         return "";
      } else {
         long seconds = Math.max(1L, ticks / 20L);
         if (seconds < 60L) {
            return seconds + " s";
         } else {
            long minutes = seconds / 60L;
            if (minutes < 60L) {
               long rest = seconds % 60L;
               return rest == 0L ? minutes + " min" : minutes + " min " + rest + " s";
            } else {
               long hours = minutes / 60L;
               long rest = minutes % 60L;
               return rest == 0L ? hours + " h" : hours + " h " + rest + " min";
            }
         }
      }
   }

   public record Cost(StackKey item, long stored, long crafted, long missing) {
      public long total() {
         return this.stored + this.crafted + this.missing;
      }
   }

   public record Info(int steps, long crafts, List<String> machines, long ticks, List<OrderPreview.Cost> costs, boolean chance) {
   }
}
