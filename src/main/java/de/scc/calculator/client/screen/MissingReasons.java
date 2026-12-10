package de.scc.calculator.client.screen;

import de.scc.calculator.calc.CraftingPlan;
import de.scc.calculator.calc.ItemGraph;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Explains why an item cannot be crafted: walks the recipe graph and reports the
 * first blocking reason (missing machine, raw resource, loop, ...).
 *
 * <p>Ported from SCC 1.6.5 {@code client.screen.MissingReasons}. The only
 * adaptation is the {@code AnalysisManager} import, which lives in
 * {@code de.scc.calculator.client} in the Fabric port.</p>
 */
public final class MissingReasons {
    private static final int MAX_DEPTH = 12;
    private static final int MAX_RECIPES = 4;
    private static final int BUDGET = 3000;
    private static int budget;

    private MissingReasons() {
    }

    @Nullable
    public static MissingReasons.Reason of(StackKey root, long amount, Map<StackKey, String> machines, Map<StackKey, Long> stock) {
        try {
            String machine = machines == null ? null : machines.get(root);
            if (machine != null) {
                return new MissingReasons.Reason(MissingReasons.Kind.MACHINE, root, amount, machine);
            }

            AnalysisManager analysis = AnalysisManager.get();
            RecipeBook book = analysis.book();
            ItemGraph graph = analysis.graph();
            if (book != null && graph != null && analysis.isReady()) {
                Map<StackKey, Long> available = new HashMap<>(stock);
                available.put(root, 0L);
                budget = BUDGET;
                MissingReasons.Reason reason = dig(root, amount, available, new HashSet<>(), 0, book, graph, analysis.plan());
                if (reason != null && reason.kind() != MissingReasons.Kind.LOOP) {
                    if (reason.kind() == MissingReasons.Kind.WEAK_MACHINE) {
                        reason = new MissingReasons.Reason(MissingReasons.Kind.MACHINE, reason.root(), reason.amount(), reason.machine());
                    }

                    return reason.root().equals(root)
                        ? reason
                        : new MissingReasons.Reason(
                            reason.kind() == MissingReasons.Kind.MACHINE ? MissingReasons.Kind.ROOT_MACHINE : MissingReasons.Kind.ROOT_RAW,
                            reason.root(),
                            reason.amount(),
                            reason.machine()
                        );
                } else {
                    return new MissingReasons.Reason(MissingReasons.Kind.UNKNOWN, root, amount, null);
                }
            } else {
                return null;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    @Nullable
    private static MissingReasons.Reason dig(
        StackKey item, long needed, Map<StackKey, Long> available, Set<StackKey> visiting, int depth, RecipeBook book, ItemGraph graph, @Nullable CraftingPlan plan
    ) {
        long have = available.getOrDefault(item, 0L);
        if (have >= needed) {
            available.put(item, have - needed);
            return null;
        }

        long missing = needed - Math.max(0L, have);
        available.put(item, 0L);
        if (depth <= MAX_DEPTH && !visiting.contains(item) && --budget >= 0) {
            List<SccRecipe> recipes = book.recipesFor(item);
            if (recipes.isEmpty()) {
                return new MissingReasons.Reason(MissingReasons.Kind.RAW, item, missing, null);
            }

            SccRecipe best = plan == null ? null : plan.bestRecipe(item);
            List<SccRecipe> runnable = new ArrayList<>(MAX_RECIPES);
            SccRecipe blocked = null;
            if (best != null) {
                if (CraftSim.canRun(best, book)) {
                    runnable.add(best);
                } else {
                    blocked = best;
                }
            }

            for (SccRecipe recipe : recipes) {
                if (recipe != best) {
                    boolean can = CraftSim.canRun(recipe, book);
                    if (!can || runnable.size() < MAX_RECIPES) {
                        if (can) {
                            runnable.add(recipe);
                        } else if (blocked == null || plainSmelting(recipe) && !plainSmelting(blocked)) {
                            blocked = recipe;
                        }
                    }
                }
            }

            if (runnable.isEmpty()) {
                return new MissingReasons.Reason(MissingReasons.Kind.MACHINE, item, missing, machineOf(blocked, book));
            }

            visiting.add(item);

            try {
                MissingReasons.Reason firstFailure = null;
                MissingReasons.Reason weak = null;

                for (SccRecipe recipe : runnable) {
                    Map<StackKey, Long> trial = new HashMap<>(available);
                    long runs = recipe.runsFor(missing);
                    MissingReasons.Reason failure = null;
                    boolean incomplete = false;

                    for (ItemGraph.Child child : graph.childrenOf(recipe)) {
                        long childNeeded = child.consumed() ? runs * Math.max(1, child.count()) : Math.max(1, child.count());
                        MissingReasons.Reason childReason = dig(option(child, graph, trial), childNeeded, trial, visiting, depth + 1, book, graph, plan);
                        if (childReason != null) {
                            if (childReason.kind() == MissingReasons.Kind.LOOP) {
                                incomplete = true;
                            } else {
                                if (childReason.kind() != MissingReasons.Kind.WEAK_MACHINE) {
                                    failure = childReason;
                                    break;
                                }

                                if (weak == null) {
                                    weak = childReason;
                                }

                                incomplete = true;
                            }
                        }
                    }

                    if (failure == null && !incomplete) {
                        available.clear();
                        available.putAll(trial);
                        return null;
                    }

                    if (failure != null && firstFailure == null) {
                        firstFailure = failure;
                    }
                }

                if (firstFailure != null) {
                    return firstFailure;
                } else if (blocked != null) {
                    return new MissingReasons.Reason(depth == 0 ? MissingReasons.Kind.MACHINE : MissingReasons.Kind.WEAK_MACHINE, item, missing, machineOf(blocked, book));
                } else if (weak != null) {
                    return weak;
                } else {
                    return depth == 0
                        ? new MissingReasons.Reason(MissingReasons.Kind.NOSOURCE, item, missing, null)
                        : new MissingReasons.Reason(MissingReasons.Kind.LOOP, item, missing, null);
                }
            } finally {
                visiting.remove(item);
            }
        } else {
            return new MissingReasons.Reason(MissingReasons.Kind.LOOP, item, missing, null);
        }
    }

    private static StackKey option(ItemGraph.Child child, ItemGraph graph, Map<StackKey, Long> available) {
        StackKey chosen = child.item();
        long best = available.getOrDefault(chosen, 0L);
        List<StackKey> options = graph.optionsOf(child.key());

        for (int i = 0; i < options.size() && i < 64; i++) {
            StackKey candidate = options.get(i);
            long have = available.getOrDefault(candidate, 0L);
            if (have > best) {
                best = have;
                chosen = candidate;
            }
        }

        return chosen;
    }

    private static boolean plainSmelting(SccRecipe recipe) {
        return "minecraft".equals(recipe.typeId().getNamespace()) && "smelting".equals(recipe.typeId().getPath());
    }

    private static String machineOf(SccRecipe recipe, RecipeBook book) {
        if ("minecraft".equals(recipe.typeId().getNamespace()) && "crafting".equals(recipe.typeId().getPath())) {
            return "@crafter";
        }

        String machine = recipe.typeId().toString();
        Iterator<String> catalysts = book.catalystsOf(machine).iterator();
        return catalysts.hasNext() ? catalysts.next() : machine;
    }

    public enum Kind {
        MACHINE,
        RAW,
        NOSOURCE,
        ROOT_RAW,
        ROOT_MACHINE,
        UNKNOWN,
        LOOP,
        WEAK_MACHINE;
    }

    public record Reason(MissingReasons.Kind kind, StackKey root, long amount, @Nullable String machine) {
        public Component text() {
            Component name = this.root.display().getHoverName();

            return switch (this.kind) {
                case MACHINE, WEAK_MACHINE -> Component.translatable("scc.gui.order.why.machine", CraftSim.machineName(this.machine))
                    .withStyle(ChatFormatting.GOLD);
                case RAW -> Component.translatable("scc.gui.order.why.raw").withStyle(ChatFormatting.RED);
                case NOSOURCE -> Component.translatable("scc.gui.order.why.nosource").withStyle(ChatFormatting.RED);
                case ROOT_RAW -> Component.translatable("scc.gui.order.why.root", name, SccGui.num(this.amount)).withStyle(ChatFormatting.RED);
                case ROOT_MACHINE -> Component.translatable("scc.gui.order.why.rootmachine", name, CraftSim.machineName(this.machine))
                    .withStyle(ChatFormatting.GOLD);
                case UNKNOWN, LOOP -> Component.translatable("scc.gui.order.why.unknown").withStyle(ChatFormatting.GRAY);
            };
        }
    }
}
