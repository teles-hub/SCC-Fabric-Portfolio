package de.scc.calculator.client;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.CalcResult;
import de.scc.calculator.calc.ItemGraph;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.compat.villagers.VillagerTrades;
import de.scc.calculator.network.CraftStep;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Map.Entry;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Villager trade offers of the terminal, keyed by their result.
 *
 * <p>Ported from SCC 1.6.5 {@code TradeBook}. Offers are parsed by the already
 * ported {@link VillagerTrades}; the pick ids, best-offer ranking, thread-local
 * override and trade plans are unchanged.</p>
 *
 * <p>Adaptation: the original prepended the payment craft steps through
 * {@code CraftSim.plan}. {@link #addPayment} uses {@link RequesterPlanner#plan}
 * and converts its {@link CalcResult.Step}s into {@link CraftStep}s with the
 * resolved {@link ItemGraph} children.</p>
 */
public final class TradeBook {
    private static String raw = "";
    private static List<VillagerTrades.Offer> offers = List.of();
    private static Map<StackKey, VillagerTrades.Offer> byResult = Map.of();
    public static final String TRADE_PICK = "scc:villager_trade";
    private static final ThreadLocal<Map<StackKey, VillagerTrades.Offer>> OVERRIDE = new ThreadLocal<>();
    private static String overrideText = "";
    private static Map<StackKey, VillagerTrades.Offer> overrideMap = Map.of();
    private static final ThreadLocal<List<VillagerTrades.Offer>> OVERRIDE_ALL = new ThreadLocal<>();
    private static List<VillagerTrades.Offer> overrideAll = List.of();

    private TradeBook() {
    }

    public static void set(@Nullable String value) {
        String text = value == null ? "" : value;
        if (text != raw) {
            if (text.equals(raw)) {
                raw = text;
            } else {
                raw = text;
                offers = VillagerTrades.parse(text);
                LinkedHashMap<StackKey, VillagerTrades.Offer> best = new LinkedHashMap<>();

                for (VillagerTrades.Offer offer : offers) {
                    if (offer.uses() != 0) {
                        VillagerTrades.Offer previous = best.get(offer.result());
                        if (previous == null || better(offer, previous)) {
                            best.put(offer.result(), offer);
                        }
                    }
                }

                byResult = best;
            }
        }
    }

    private static boolean better(VillagerTrades.Offer candidate, VillagerTrades.Offer current) {
        int candidateRank = rank(candidate);
        int currentRank = rank(current);
        return candidateRank != currentRank ? candidateRank > currentRank : candidate.countA() < current.countA();
    }

    private static int rank(VillagerTrades.Offer offer) {
        if (offer.needsCycle()) {
            return 1;
        } else {
            return offer.uses() > 0 ? 2 : 0;
        }
    }

    public static void clear() {
        raw = "";
        offers = List.of();
        byResult = Map.of();
    }

    public static boolean isEmpty() {
        return byResult.isEmpty();
    }

    public static Iterable<StackKey> results() {
        return byResult.keySet();
    }

    @Nullable
    public static VillagerTrades.Offer offerFor(StackKey result) {
        if (result == null) {
            return null;
        }

        Map<StackKey, VillagerTrades.Offer> override = OVERRIDE.get();
        return override != null ? override.get(result) : byResult.get(result);
    }

    public static boolean isTradePick(@Nullable String pick) {
        return pick != null && (TRADE_PICK.equals(pick) || pick.startsWith(TRADE_PICK + "/"));
    }

    public static String pickFor(StackKey result) {
        return TRADE_PICK + "/" + itemId(result).replace(':', '/');
    }

    private static String itemId(StackKey key) {
        return String.valueOf(BuiltInRegistries.ITEM.getKey(key.item()));
    }

    @Nullable
    private static String payOf(String pick) {
        if (!pick.startsWith(TRADE_PICK + "/")) {
            return null;
        }

        String rest = pick.substring(TRADE_PICK.length() + 1);
        int slash = rest.indexOf('/');
        return slash < 0 ? null : rest.substring(0, slash) + ":" + rest.substring(slash + 1);
    }

    private static List<VillagerTrades.Offer> currentOffers() {
        List<VillagerTrades.Offer> override = OVERRIDE_ALL.get();
        return override != null ? override : offers;
    }

    @Nullable
    private static VillagerTrades.Offer offerPaidWith(StackKey result, String payment) {
        VillagerTrades.Offer best = null;

        for (VillagerTrades.Offer offer : currentOffers()) {
            if (offer.uses() != 0 && result.equals(offer.result()) && payment.equals(itemId(offer.costA()))
                    && (best == null || better(offer, best))) {
                best = offer;
            }
        }

        return best;
    }

    @Nullable
    public static SccRecipe recipeFor(@Nullable StackKey result, String pick) {
        if (result == null) {
            return null;
        }

        String payment = payOf(pick);
        if (payment == null) {
            return recipeFor(result);
        }

        VillagerTrades.Offer offer = offerPaidWith(result, payment);
        return offer == null ? null : recipeOf(offer, result, pick);
    }

    public static List<SccRecipe> recipesFor(@Nullable StackKey result) {
        ArrayList<SccRecipe> recipes = new ArrayList<>();
        if (result == null) {
            return recipes;
        }

        HashSet<String> seen = new HashSet<>();

        for (VillagerTrades.Offer offer : currentOffers()) {
            if (offer.uses() != 0 && result.equals(offer.result())) {
                String pick = pickFor(offer.costA());
                if (seen.add(pick)) {
                    SccRecipe recipe = recipeFor(result, pick);
                    if (recipe != null) {
                        recipes.add(recipe);
                    }
                }
            }
        }

        return recipes;
    }

    @Nullable
    public static SccRecipe recipeFor(@Nullable StackKey result) {
        VillagerTrades.Offer offer = offerFor(result);
        return offer != null && offer.uses() != 0 ? recipeOf(offer, result, TRADE_PICK) : null;
    }

    private static SccRecipe recipeOf(VillagerTrades.Offer offer, StackKey output, String id) {
        ArrayList<SccRecipe.Input> inputs = new ArrayList<>(2);
        inputs.add(new SccRecipe.Input(List.of(offer.costA()), Math.max(1, offer.countA()), true));
        if (offer.costB() != null && offer.countB() > 0) {
            inputs.add(new SccRecipe.Input(List.of(offer.costB()), offer.countB(), true));
        }

        String name;
        try {
            name = Component.translatable("scc.gui.tree.trade").getString();
        } catch (Throwable failure) {
            name = "Villager trade";
        }

        return new SccRecipe(id, VillagerTrades.TYPE, name, output, Math.max(1, offer.resultCount()), inputs);
    }

    public static List<SccRecipe> recipesUsing(@Nullable StackKey item) {
        ArrayList<SccRecipe> recipes = new ArrayList<>();
        if (item == null) {
            return recipes;
        }

        HashSet<String> seen = new HashSet<>();

        for (VillagerTrades.Offer offer : currentOffers()) {
            if (offer.uses() != 0 && (item.equals(offer.costA()) || item.equals(offer.costB()))) {
                String pick = pickFor(offer.costA());
                if (seen.add(pick + "|" + offer.result().encode())) {
                    SccRecipe recipe = recipeFor(offer.result(), pick);
                    if (recipe != null) {
                        recipes.add(recipe);
                    }
                }
            }
        }

        return recipes;
    }

    public static <T> T withOffers(@Nullable String text, Supplier<T> action) {
        if (text != null && !text.isBlank()) {
            Map<StackKey, VillagerTrades.Offer> override;
            List<VillagerTrades.Offer> all;
            synchronized (TradeBook.class) {
                if (!text.equals(overrideText)) {
                    LinkedHashMap<StackKey, VillagerTrades.Offer> best = new LinkedHashMap<>();

                    for (VillagerTrades.Offer offer : VillagerTrades.parse(text)) {
                        if (offer.uses() != 0) {
                            VillagerTrades.Offer previous = best.get(offer.result());
                            if (previous == null || better(offer, previous)) {
                                best.put(offer.result(), offer);
                            }
                        }
                    }

                    overrideText = text;
                    overrideMap = best;
                    overrideAll = VillagerTrades.parse(text);
                }

                override = overrideMap;
                all = overrideAll;
            }

            Map<StackKey, VillagerTrades.Offer> previousOverride = OVERRIDE.get();
            List<VillagerTrades.Offer> previousAll = OVERRIDE_ALL.get();
            OVERRIDE.set(override);
            OVERRIDE_ALL.set(all);
            try {
                return action.get();
            } finally {
                if (previousOverride == null) {
                    OVERRIDE.remove();
                } else {
                    OVERRIDE.set(previousOverride);
                }

                if (previousAll == null) {
                    OVERRIDE_ALL.remove();
                } else {
                    OVERRIDE_ALL.set(previousAll);
                }
            }
        } else {
            return action.get();
        }
    }

    public static boolean has(StackKey result) {
        return result != null && byResult.containsKey(result);
    }

    public static List<VillagerTrades.Offer> all() {
        return offers;
    }

    @Nullable
    public static List<CraftStep> plan(StackKey target, int amount, Map<StackKey, Long> stock) {
        VillagerTrades.Offer offer = offerFor(target);
        return plan(target, amount, stock, offer, pool(offers, offer));
    }

    private static List<VillagerTrades.Offer> pool(List<VillagerTrades.Offer> all, @Nullable VillagerTrades.Offer chosen) {
        if (chosen == null) {
            return List.of();
        }

        ArrayList<VillagerTrades.Offer> result = new ArrayList<>();

        for (VillagerTrades.Offer offer : all) {
            if (offer.uses() != 0 && chosen.result().equals(offer.result()) && chosen.costA().equals(offer.costA())
                    && Objects.equals(chosen.costB(), offer.costB())) {
                result.add(offer);
            }
        }

        if (!result.contains(chosen)) {
            result.add(0, chosen);
        }

        result.sort(Comparator.<VillagerTrades.Offer>comparingInt(
                offer -> offer.countA() * 1000 / Math.max(1, offer.resultCount()))
                .thenComparingInt(offer -> offer.countB() * 1000 / Math.max(1, offer.resultCount())));
        return result;
    }

    public static long affordable(StackKey target, long stockA, long stockB) {
        VillagerTrades.Offer chosen = offerFor(target);
        long total = 0L;

        for (VillagerTrades.Offer offer : pool(offers, chosen)) {
            long runs = stockA / Math.max(1, offer.countA());
            if (offer.costB() != null && offer.countB() > 0) {
                runs = Math.min(runs, stockB / offer.countB());
            }

            if (offer.uses() > 0) {
                runs = Math.min(runs, offer.uses());
            }

            if (runs > 0L) {
                total += runs * Math.max(1, offer.resultCount());
                stockA -= runs * offer.countA();
                if (offer.costB() != null) {
                    stockB -= runs * offer.countB();
                }
            }
        }

        return total;
    }

    @Nullable
    public static VillagerTrades.Offer offerFrom(@Nullable String text, StackKey result) {
        if (text != null && !text.isBlank() && result != null) {
            VillagerTrades.Offer best = null;

            for (VillagerTrades.Offer offer : VillagerTrades.parse(text)) {
                if (offer.uses() != 0 && result.equals(offer.result()) && (best == null || better(offer, best))) {
                    best = offer;
                }
            }

            return best;
        } else {
            return null;
        }
    }

    @Nullable
    public static List<CraftStep> planFrom(StackKey target, int amount, Map<StackKey, Long> stock, @Nullable String text) {
        VillagerTrades.Offer offer = offerFrom(text, target);
        return offer == null ? null : plan(target, amount, stock, offer, pool(VillagerTrades.parse(text), offer));
    }

    @Nullable
    private static List<CraftStep> plan(StackKey target, int amount, Map<StackKey, Long> stock,
                                        @Nullable VillagerTrades.Offer chosen, List<VillagerTrades.Offer> offers) {
        if (chosen == null) {
            return null;
        }

        long remaining = Math.max(1, amount);
        LinkedHashMap<List<Integer>, Long> runs = new LinkedHashMap<>();

        for (VillagerTrades.Offer offer : offers.isEmpty() ? List.of(chosen) : offers) {
            if (remaining <= 0L) {
                break;
            }

            int perRun = Math.max(1, offer.resultCount());
            long neededRuns = (remaining + perRun - 1L) / perRun;
            if (offer.uses() > 0) {
                neededRuns = Math.min(neededRuns, offer.uses());
            }

            if (neededRuns > 0L) {
                runs.merge(List.of(perRun, offer.countA(), offer.costB() == null ? 0 : offer.countB()), neededRuns, Long::sum);
                remaining -= neededRuns * perRun;
            }
        }

        if (runs.isEmpty()) {
            runs.put(List.of(Math.max(1, chosen.resultCount()), chosen.countA(), chosen.costB() == null ? 0 : chosen.countB()), 1L);
        }

        ArrayList<CraftStep> steps = new ArrayList<>();
        long totalA = 0L;
        long totalB = 0L;

        for (Entry<List<Integer>, Long> run : runs.entrySet()) {
            totalA += run.getValue() * run.getKey().get(1).intValue();
            totalB += run.getValue() * run.getKey().get(2).intValue();
        }

        addPayment(steps, chosen.costA(), totalA, stock);
        if (chosen.costB() != null && totalB > 0L) {
            addPayment(steps, chosen.costB(), totalB, stock);
        }

        for (Entry<List<Integer>, Long> run : runs.entrySet()) {
            ArrayList<CraftStep.Ing> inputs = new ArrayList<>(2);
            inputs.add(new CraftStep.Ing(chosen.costA(), run.getKey().get(1), true));
            if (chosen.costB() != null && run.getKey().get(2) > 0) {
                inputs.add(new CraftStep.Ing(chosen.costB(), run.getKey().get(2), true));
            }

            steps.add(new CraftStep(TRADE_PICK, VillagerTrades.TYPE, target, run.getKey().get(0), run.getValue(), inputs));
        }

        return steps;
    }

    /**
     * Prepends the craft steps of the missing payment items: the original
     * called {@code CraftSim.plan}, replaced here by {@link RequesterPlanner}.
     */
    private static void addPayment(List<CraftStep> steps, StackKey item, long needed, @Nullable Map<StackKey, Long> stock) {
        long have = stock == null ? 0L : stock.getOrDefault(item, 0L);
        if (have >= needed) {
            return;
        }

        long missing = needed - have;
        if (missing > Integer.MAX_VALUE) {
            return;
        }

        try {
            Map<StackKey, Long> copy = stock == null ? new HashMap<>() : new HashMap<>(stock);
            RequesterPlanner.Plan plan = RequesterPlanner.plan(item, missing, copy);
            if (!plan.possible() || plan.truncated()) {
                return;
            }

            ItemGraph graph = AnalysisManager.get().graph();
            for (CalcResult.Step step : plan.steps()) {
                CraftStep craft = craftStepOf(step, graph);
                if (craft != null) {
                    steps.add(craft);
                }
            }
        } catch (Throwable failure) {
            SccLog.caught("villager", "plan payment", failure);
        }
    }

    @Nullable
    private static CraftStep craftStepOf(CalcResult.Step step, @Nullable ItemGraph graph) {
        SccRecipe recipe = step.recipe();
        if (recipe == null || recipe.id() == null || recipe.typeId() == null) {
            return null;
        }

        ArrayList<CraftStep.Ing> inputs = new ArrayList<>();
        if (graph != null) {
            for (ItemGraph.Child child : graph.childrenOf(recipe)) {
                if (child != null && child.item() != null && child.count() > 0) {
                    inputs.add(new CraftStep.Ing(child.item(), child.count(), child.consumed()));
                }
            }
        }

        if (inputs.isEmpty()) {
            for (SccRecipe.Input input : recipe.inputs()) {
                if (input != null && !input.options().isEmpty()) {
                    inputs.add(new CraftStep.Ing(input.options().get(0), Math.max(1, input.count()), input.consumed()));
                }
            }
        }

        if (inputs.isEmpty()) {
            return null;
        }

        return new CraftStep(recipe.id(), recipe.typeId(), step.item(),
                Math.max(1, recipe.outputCount()), Math.max(1L, step.crafts()), inputs);
    }
}
