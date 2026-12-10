package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.CalcSettings;
import de.scc.calculator.calc.ItemGraph;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.SccBigClient;
import de.scc.calculator.client.SccSoundGate;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.network.payload.CraftPlanPayload;
import de.scc.calculator.registry.SccSounds;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * Alternative-ingredient chooser for a rejected or missing craft input.
 *
 * <p>Ported from SCC 1.6.5. Fabric adaptations only: the server send goes
 * through {@link SccBigClient} instead of {@code SccBig.toServer}, and sounds
 * come from the port's {@link SccSounds}. The terminal is still addressed by
 * its {@link BlockPos}, exactly as the original did here.</p>
 */
public final class IngredientChoices {
    private static final Deque<Sent> SENT = new ArrayDeque<>();
    private static final long SENT_MAX_AGE = 120000L;

    private IngredientChoices() {
    }

    public static void remember(BlockPos terminal, StackKey item, int amount,
                                @Nullable List<CraftStep> steps) {
        if (terminal != null && item != null) {
            synchronized (SENT) {
                SENT.addFirst(new Sent(terminal, item, amount,
                        steps == null ? null : List.copyOf(steps), System.currentTimeMillis()));
                while (SENT.size() > 8) {
                    SENT.removeLast();
                }
            }
        }
    }

    @Nullable
    private static Sent sentFor(StackKey item) {
        long now = System.currentTimeMillis();
        Sent fallback = null;
        synchronized (SENT) {
            for (Sent sent : SENT) {
                if (now - sent.at() <= SENT_MAX_AGE) {
                    if (fallback == null) {
                        fallback = sent;
                    }
                    if (sent.steps() != null) {
                        for (CraftStep step : sent.steps()) {
                            for (CraftStep.Ing input : step.inputs()) {
                                if (item.equals(input.item())) {
                                    return sent;
                                }
                            }
                        }
                    }
                }
            }
            return fallback;
        }
    }

    @Nullable
    public static StackKey lastItem() {
        Sent sent = latest();
        return sent == null ? null : sent.item();
    }

    public static int lastAmount() {
        Sent sent = latest();
        return sent == null ? 0 : sent.amount();
    }

    @Nullable
    private static Sent latest() {
        synchronized (SENT) {
            Sent sent = SENT.peekFirst();
            return sent != null && System.currentTimeMillis() - sent.at() <= SENT_MAX_AGE ? sent : null;
        }
    }

    @Nullable
    public static Choice forRejected(StackKey missing, long need, Map<StackKey, Long> stock) {
        if (missing == null) {
            return null;
        }
        Sent sent = sentFor(missing);
        return sent == null ? null
                : of(missing, need, sent.item(), sent.amount(), sent.steps(), sent.terminal(), stock);
    }

    @Nullable
    public static Choice of(StackKey missing, long need, StackKey ordered, long amount,
                            @Nullable List<CraftStep> steps, @Nullable BlockPos terminal,
                            Map<StackKey, Long> stock) {
        try {
            AnalysisManager manager = AnalysisManager.get();
            RecipeBook book = manager.book();
            ItemGraph graph = manager.graph();
            if (book != null && graph != null && missing != null && ordered != null) {
                String key = keyFor(missing, steps, ordered, amount, book, graph, stock);
                if (key == null) {
                    return null;
                }
                List<Option> options = optionsFor(key, missing, book, graph, stock);
                return options.isEmpty() ? null
                        : new Choice(key, missing, Math.max(1L, need), ordered, Math.max(1L, amount),
                                terminal, options, CalcSettings.get().ingredientOverride(key),
                                stock.getOrDefault(missing, 0L));
            }
            return null;
        } catch (Throwable failure) {
            SccLog.caught("choice", "alternatives for " + RecipeUtil.nameOf(missing), failure);
            return null;
        }
    }

    @Nullable
    private static String keyFor(StackKey missing, @Nullable List<CraftStep> plan, StackKey ordered,
                                 long amount, RecipeBook book, ItemGraph graph,
                                 Map<StackKey, Long> stock) {
        List<CraftStep> steps = plan;
        if (steps == null || steps.isEmpty()) {
            steps = CraftSim.wishPlan(ordered, Math.max(1L, amount), new HashSet<>(), stock);
        }
        HashSet<String> seen = new HashSet<>();
        for (CraftStep step : steps) {
            boolean uses = false;
            for (CraftStep.Ing input : step.inputs()) {
                if (missing.equals(input.item())) {
                    uses = true;
                    break;
                }
            }
            if (uses && seen.add(step.recipeId())) {
                String key = keyIn(book.byId(step.recipeId()), missing, graph);
                if (key != null) {
                    return key;
                }
            }
        }
        for (SccRecipe recipe : book.recipesFor(ordered)) {
            String key = keyIn(recipe, missing, graph);
            if (key != null) {
                return key;
            }
        }
        return null;
    }

    @Nullable
    private static String keyIn(@Nullable SccRecipe recipe, StackKey missing, ItemGraph graph) {
        if (recipe == null) {
            return null;
        }
        for (ItemGraph.Child child : graph.childrenOf(recipe)) {
            List<StackKey> options = graph.optionsOf(child.key());
            if (options.size() >= 2 && (child.item().equals(missing) || options.contains(missing))) {
                return child.key();
            }
        }
        for (SccRecipe.Input input : recipe.inputs()) {
            if (input.options().size() >= 2 && input.options().contains(missing)) {
                String key = RecipeUtil.keyOf(input.options());
                if (!graph.optionsOf(key).isEmpty()) {
                    return key;
                }
            }
        }
        return null;
    }

    private static List<Option> optionsFor(String key, StackKey missing, RecipeBook book,
                                           ItemGraph graph, Map<StackKey, Long> stock) {
        ArrayList<Option> options = new ArrayList<>();
        LinkedHashSet<StackKey> seen = new LinkedHashSet<>();
        for (StackKey option : graph.optionsOf(key)) {
            if (option != null && !option.equals(missing) && seen.add(option) && !enchanted(option)) {
                long have = stock.getOrDefault(option, 0L);
                boolean craftable = book.isCraftable(option);
                if (have > 0L || craftable) {
                    options.add(new Option(option, have, craftable));
                    if (options.size() >= 200) {
                        break;
                    }
                }
            }
        }
        options.sort(
                Comparator.<Option>comparingLong(option -> -option.have())
                        .thenComparing(option -> !option.craftable())
                        .thenComparing(option -> !"minecraft".equals(
                                BuiltInRegistries.ITEM.getKey(option.item().item()).getNamespace()))
                        .thenComparing(option -> RecipeUtil.nameOf(option.item())));
        return options;
    }

    static boolean enchanted(StackKey key) {
        try {
            return !key.plain() && key.display().isEnchanted();
        } catch (Throwable failure) {
            return false;
        }
    }

    public static void pick(Choice choice, @Nullable StackKey item) {
        CalcSettings.get().setIngredient(choice.key(), item);
        CraftSim.invalidate();
        SccLog.info("choice", RecipeUtil.nameOf(choice.ordered())
                + ": ingredient " + RecipeUtil.nameOf(choice.missing())
                + " -> " + (item == null ? "automatic" : RecipeUtil.nameOf(item)));
    }

    public static Mix mix(Choice choice, Map<StackKey, Long> stock) {
        HashMap<StackKey, Long> remaining = new HashMap<>(stock);
        ArrayList<StackKey> candidates = new ArrayList<>();
        if (choice.missingHave() > 0L) {
            candidates.add(choice.missing());
        }
        for (Option option : choice.options()) {
            if (option.have() > 0L) {
                candidates.add(option.item());
            }
        }
        candidates.sort(Comparator.comparingLong(key -> -remaining.getOrDefault(key, 0L)));
        long left = choice.amount();
        long planned = 0L;
        ArrayList<Batch> batches = new ArrayList<>();
        int tried = 0;
        for (StackKey candidate : candidates) {
            if (left <= 0L || tried++ >= 16) {
                break;
            }
            long cap = left;
            Batch batch = CalcSettings.get().withIngredient(choice.key(), candidate, () -> {
                long can = CraftSim.maxCraftable(choice.ordered(), remaining, cap);
                if (can <= 0L) {
                    return null;
                }
                List<CraftStep> steps = CraftSim.plan(choice.ordered(), can, remaining);
                return steps != null && !steps.isEmpty() ? new Batch(candidate, can, steps) : null;
            });
            if (batch != null) {
                consume(batch.steps(), remaining);
                batches.add(batch);
                left -= batch.amount();
                planned += batch.amount();
            }
        }
        SccLog.info("choice", "mix for " + choice.amount() + "x " + RecipeUtil.nameOf(choice.ordered())
                + ": " + batches.size() + " part(s), " + planned + " planned"
                + (left > 0L ? ", " + left + " short" : ""));
        return new Mix(batches, planned, Math.max(0L, left));
    }

    public static void send(Choice choice, Mix mix) {
        if (choice.terminal() != null && mix.ok()) {
            for (Batch batch : mix.batches()) {
                SccLog.info("choice", "  part: " + batch.amount() + "x "
                        + RecipeUtil.nameOf(choice.ordered()) + " with " + RecipeUtil.nameOf(batch.option()));
                SccBigClient.toServer(new CraftPlanPayload(choice.terminal(), CraftSim.encode(batch.steps())));
                remember(choice.terminal(), choice.ordered(),
                        (int) Math.min(2147483647L, batch.amount()), batch.steps());
            }
            SccSoundGate.uiThrottled(SccSounds.ORDER_PLACED, 0.6F, 1.0F, 150L);
        }
    }

    private static void consume(List<CraftStep> steps, Map<StackKey, Long> stock) {
        HashMap<StackKey, Long> used = new HashMap<>();
        for (CraftStep step : steps) {
            for (CraftStep.Ing input : step.inputs()) {
                if (input.consumed()) {
                    used.merge(input.item(), input.count() * step.crafts(), Long::sum);
                }
            }
            used.merge(step.output(), -step.promised(), Long::sum);
        }
        used.forEach((key, amount) -> {
            if (amount > 0L) {
                stock.merge(key, -amount, Long::sum);
            }
        });
    }

    public record Batch(StackKey option, long amount, List<CraftStep> steps) {
    }

    public record Choice(
            String key,
            StackKey missing,
            long need,
            StackKey ordered,
            long amount,
            @Nullable BlockPos terminal,
            List<Option> options,
            @Nullable StackKey fixed,
            long missingHave
    ) {
        public long stocked() {
            long total = this.missingHave;
            for (Option option : this.options) {
                total += option.have();
            }
            return total;
        }

        public int stockedKinds() {
            int kinds = this.missingHave > 0L ? 1 : 0;
            for (Option option : this.options) {
                if (option.have() > 0L) {
                    kinds++;
                }
            }
            return kinds;
        }
    }

    public record Mix(List<Batch> batches, long planned, long shortBy) {
        public boolean ok() {
            return this.shortBy <= 0L && !this.batches.isEmpty();
        }
    }

    public record Option(StackKey item, long have, boolean craftable) {
    }

    private record Sent(BlockPos terminal, StackKey item, int amount,
                        @Nullable List<CraftStep> steps, long at) {
    }
}
