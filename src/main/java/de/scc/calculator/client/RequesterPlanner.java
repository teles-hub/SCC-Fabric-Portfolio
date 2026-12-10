package de.scc.calculator.client;

import de.scc.calculator.calc.CalcResult;
import de.scc.calculator.calc.CalcSettings;
import de.scc.calculator.calc.CalculationEngine;
import de.scc.calculator.calc.CraftingPlan;
import de.scc.calculator.calc.ItemGraph;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.FuelOrders;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Client-side planning context for requester and module-slot orders.
 *
 * <p>The original SCC 1.6.5 {@code RequesterPlanner} was a sliced, event-driven
 * queue on top of {@code CraftSim}/{@code SimTask}, with AE2 and villager-trade
 * fallbacks and its own request/answer payloads. Those classes and payloads are
 * not part of this port slice - the Fabric port plans on the server in
 * {@code SccServerRecipePlanner} - so this adaptation keeps what the port can
 * really do: the exact stock/machine/fluid text parsers with the original stock
 * cache, and a bounded synchronous plan through the port's own
 * {@link CalculationEngine} and {@link AnalysisManager} snapshot. No NeoForge
 * render event is needed because there is no background queue to pump.</p>
 */
public final class RequesterPlanner {
    private static String lastStockText;
    private static Map<StackKey, Long> lastStock = Map.of();
    private static List<String> machines = List.of();
    private static Map<String, Long> fluids = Map.of();

    private RequesterPlanner() {
    }

    /**
     * Original entry point of {@code PlanRequestPayload}: remembers the machine
     * and fluid context and returns the parsed stock used by the order dialog.
     */
    public static Map<StackKey, Long> apply(FuelOrders.PlanContext context) {
        if (context == null) {
            return Map.of();
        }
        machines = machinesOf(context.machines());
        fluids = parseFluids(context.fluids());
        return parseStock(context.stock());
    }

    public static List<String> machines() {
        return machines;
    }

    public static Map<String, Long> fluids() {
        return fluids;
    }

    public static List<String> machinesOf(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        java.util.ArrayList<String> result = new java.util.ArrayList<>();
        for (String machine : text.split(" ")) {
            if (!machine.isBlank()) {
                result.add(machine);
            }
        }
        return result;
    }

    public static Map<String, Long> parseFluids(String text) {
        Map<String, Long> result = new HashMap<>();
        if (text == null || text.isBlank()) {
            return result;
        }
        for (String line : text.split("\n")) {
            int separator = line.lastIndexOf('=');
            if (separator <= 0) {
                continue;
            }
            try {
                result.merge(line.substring(0, separator).trim(),
                        Long.parseLong(line.substring(separator + 1).trim()), Long::sum);
            } catch (NumberFormatException ignored) {
            }
        }
        return result;
    }

    public static Map<StackKey, Long> parseStock(String text) {
        if (text != null && text.equals(lastStockText)) {
            return new HashMap<>(lastStock);
        }
        Map<StackKey, Long> parsed = new HashMap<>();
        if (text == null || text.isBlank()) {
            return parsed;
        }
        for (String line : text.split("\n")) {
            // "%" lines describe auto-compressed families; this port has no
            // AutoCompress table, so only the plain key=amount lines apply.
            if (line.startsWith("%")) {
                continue;
            }
            int separator = line.lastIndexOf('=');
            if (separator <= 0) {
                continue;
            }
            StackKey key = StackKey.decode(line.substring(0, separator));
            if (key == null) {
                continue;
            }
            try {
                parsed.merge(key, Long.parseLong(line.substring(separator + 1).trim()), Long::sum);
            } catch (NumberFormatException ignored) {
            }
        }
        lastStockText = text;
        lastStock = new HashMap<>(parsed);
        return parsed;
    }

    /**
     * Bounded plan for one target using the client analysis snapshot. Mirrors
     * the original's "can this be built with this stock" check, without the
     * sliced queue, AE2 or trade fallbacks.
     */
    public static Plan plan(StackKey item, long amount, Map<StackKey, Long> stock) {
        AnalysisManager analysis = AnalysisManager.get();
        RecipeBook book = analysis.book();
        ItemGraph graph = analysis.graph();
        CraftingPlan crafting = analysis.plan();
        if (item == null || book == null || graph == null || crafting == null) {
            return Plan.NONE;
        }
        try {
            CalcResult result = new CalculationEngine(book, graph, crafting, CalcSettings.get())
                    .stock(stock == null ? Map.of() : stock)
                    .calculate(item, Math.max(1L, amount));
            return new Plan(result.isPossible(), result.truncated(),
                    List.copyOf(result.baseResources()), List.copyOf(result.steps()),
                    result.nodeCount());
        } catch (RuntimeException failure) {
            return Plan.NONE;
        }
    }

    public record Plan(boolean possible, boolean truncated, List<CalcResult.Entry> missing,
                       List<CalcResult.Step> steps, int nodes) {
        public static final Plan NONE = new Plan(false, false, List.of(), List.of(), 0);
    }
}
