package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.compat.villagers.VillagerTrades;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.network.SubstanceItem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Expands a flat {@link CraftStep} plan into a bounded tree for the order
 * preview. Ported from SCC 1.6.5 {@code client.screen.CraftTree}; no NeoForge API.
 */
public final class CraftTree {
    private static final int MAX_DEPTH = 12;
    private static final int MAX_NODES = 600;
    private static final ThreadLocal<Map<StackKey, List<CraftStep>>> SPLITS = ThreadLocal.withInitial(Map::of);
    private static final ThreadLocal<Set<String>> BLOCKED = ThreadLocal.withInitial(Set::of);
    private static final ThreadLocal<Map<StackKey, Long>> WISH_STOCK = new ThreadLocal<>();
    private static final ThreadLocal<Map<String, Long>> WISH_FLUIDS = new ThreadLocal<>();

    private CraftTree() {
    }

    @Nullable
    public static Node build(StackKey target, long amount, List<CraftStep> steps, @Nullable Map<StackKey, Long> stock) {
        return build(target, amount, steps, stock, Set.of(), false);
    }

    @Nullable
    public static Node build(StackKey target, long amount, List<CraftStep> steps, @Nullable Map<StackKey, Long> stock,
                             Set<String> blocked) {
        return build(target, amount, steps, stock, blocked, true);
    }

    @Nullable
    private static Node build(StackKey target, long amount, List<CraftStep> steps, @Nullable Map<StackKey, Long> stock,
                              Set<String> blocked, boolean wish) {
        if (target == null || amount <= 0L || steps == null || steps.isEmpty()) {
            return null;
        }

        HashMap<StackKey, CraftStep> first = new HashMap<>();
        HashMap<StackKey, List<CraftStep>> byOutput = new HashMap<>();
        for (CraftStep step : steps) {
            first.putIfAbsent(step.output(), step);
            byOutput.computeIfAbsent(step.output(), ignored -> new ArrayList<>(1)).add(step);
        }

        HashMap<StackKey, List<CraftStep>> splits = new HashMap<>();
        byOutput.forEach((output, list) -> {
            if (list.size() < 2) {
                return;
            }
            for (CraftStep step : list) {
                for (CraftStep.Ing input : step.inputs()) {
                    if (input.item().equals(output)) {
                        return;
                    }
                }
            }
            splits.put(output, list);
        });

        Counter counter = new Counter();
        HashSet<StackKey> path = new HashSet<>();
        SPLITS.set(splits);
        BLOCKED.set(blocked);
        WISH_STOCK.set(wish && stock != null ? new HashMap<>(stock) : null);
        WISH_FLUIDS.set(wish ? new HashMap<>() : null);
        try {
            return node(target, amount, first, stock, path, new HashSet<>(), 0, counter, true);
        } finally {
            SPLITS.remove();
            BLOCKED.remove();
            WISH_STOCK.remove();
            WISH_FLUIDS.remove();
        }
    }

    public static String blockKey(CraftStep step) {
        return step.recipeId() + "@" + step.typeId();
    }

    private static Node node(StackKey target, long amount, Map<StackKey, CraftStep> byOutput,
                             @Nullable Map<StackKey, Long> stock, Set<StackKey> path, Set<StackKey> visiting,
                             int depth, Counter counter, boolean root) {
        return node(target, amount, byOutput, stock, path, visiting, depth, counter, root, false);
    }

    private static Node node(StackKey target, long amount, Map<StackKey, CraftStep> byOutput,
                             @Nullable Map<StackKey, Long> stock, Set<StackKey> path, Set<StackKey> visiting,
                             int depth, Counter counter, boolean root, boolean tool) {
        counter.left--;
        CraftStep step = byOutput.get(target);
        Map<StackKey, Long> wishStock = WISH_STOCK.get();
        if (!root && step != null && wishStock != null && wishStock.getOrDefault(target, 0L) >= amount) {
            wishStock.merge(target, -amount, Long::sum);
            SccLog.debug("order", "wish tree: " + amount + "x " + target.encode()
                    + " from storage instead of " + step.recipeId());
            return new Node(target, amount, Kind.STORAGE, null, 0L, "", List.of(), false, tool);
        }

        Kind kind;
        if (root) {
            kind = Kind.TARGET;
        } else if (step != null) {
            kind = !BLOCKED.get().contains(step.recipeId()) && !BLOCKED.get().contains(blockKey(step))
                    ? Kind.CRAFT : Kind.MISSING;
        } else if (wishStock != null) {
            long available = wishStock.getOrDefault(target, 0L);
            kind = available >= amount ? Kind.STORAGE : Kind.MISSING;
            if (available > 0L) {
                wishStock.merge(target, -Math.min(available, amount), Long::sum);
            }
        } else if (stock != null && stock.getOrDefault(target, 0L) > 0L) {
            kind = Kind.STORAGE;
        } else {
            kind = Kind.MISSING;
        }

        if (step == null) {
            return new Node(target, amount, kind, null, 0L, "", List.of(), false, tool);
        }

        String machine = machineOf(step);
        long runs = step.runsFor(amount);
        boolean repeat = !path.add(target);
        if (repeat || visiting.contains(target) || depth >= MAX_DEPTH || counter.left <= 0) {
            return new Node(target, amount, kind, step, runs, machine, List.of(), repeat, tool);
        }

        List<CraftStep> split = SPLITS.get().get(target);
        if (split == null) {
            visiting.add(target);
            List<Node> children = ingredients(step, runs, byOutput, stock, path, visiting, depth, counter);
            visiting.remove(target);
            return new Node(target, amount, kind, step, runs, machine, children, false, tool);
        }

        visiting.add(target);
        ArrayList<Node> parts = new ArrayList<>(split.size());
        long left = amount;
        long totalRuns = 0L;
        for (int index = 0; index < split.size() && left > 0L && counter.left > 0; index++) {
            CraftStep part = split.get(index);
            long partAmount = part.chancy() && part.want() > 0L
                    ? part.want() : part.crafts() * Math.max(1, part.outputCount());
            long taken = index == split.size() - 1 ? left : Math.min(left, partAmount);
            if (taken <= 0L) {
                continue;
            }

            left -= taken;
            counter.left--;
            long partRuns = part.runsFor(taken);
            totalRuns += partRuns;
            Kind partKind = !BLOCKED.get().contains(part.recipeId()) && !BLOCKED.get().contains(blockKey(part))
                    ? Kind.CRAFT : Kind.MISSING;
            parts.add(new Node(target, taken, partKind, part,
                    partRuns, machineOf(part),
                    ingredients(part, partRuns, byOutput, stock, path, visiting, depth + 1, counter),
                    false, false, index + 1, split.size()));
        }
        visiting.remove(target);
        return new Node(target, amount, kind, step, totalRuns, machine, List.copyOf(parts), false, tool, 0, split.size());
    }

    private static String machineOf(CraftStep step) {
        if (step.isCrafting()) {
            return Component.translatable("block.scc.calculation_crafter").getString();
        }
        if (step.isAe2()) {
            return Component.translatable(step.isRs() ? "scc.gui.order.rs" : "scc.gui.order.ae2").getString();
        }
        return VillagerTrades.isTrade(step.typeId())
                ? Component.translatable("scc.gui.tree.trade").getString()
                : machineName(step.machineId());
    }

    private static List<Node> ingredients(CraftStep step, long crafts, Map<StackKey, CraftStep> byOutput,
                                          @Nullable Map<StackKey, Long> stock, Set<StackKey> path,
                                          Set<StackKey> visiting, int depth, Counter counter) {
        ArrayList<Node> children = new ArrayList<>();

        for (CraftStep.Ing input : step.inputs()) {
            if (counter.left <= 0) {
                break;
            }

            if (step.seeds(input)) {
                counter.left--;
                children.add(new Node(input.item(), input.count(), Kind.STORAGE, null, 0L, "", List.of(), false, false));
                continue;
            }

            long needed;
            if (input.consumed()) {
                needed = crafts * Math.max(1, input.count());
            } else {
                int durability = input.item().display().getMaxDamage();
                long uses = durability <= 0 ? 1L : (crafts + durability - 1L) / durability;
                needed = uses * Math.max(1, input.count());
            }

            children.add(node(input.item(), needed, byOutput, stock, path, visiting, depth + 1, counter, false, !input.consumed()));
        }

        for (CraftStep.Fluid fluid : step.fluids()) {
            if (counter.left > 0 && !fluid.optional() && fluid.amount() > 0) {
                ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid.fluid());
                StackKey key = id == null ? null : SubstanceItem.fluidKey(id.toString());
                if (key != null) {
                    long needed = crafts * fluid.amount();
                    if (byOutput.containsKey(key)) {
                        children.add(node(key, needed, byOutput, stock, path, visiting, depth + 1, counter, false, false));
                    } else {
                        counter.left--;
                        Kind kind = Kind.STORAGE;
                        Map<String, Long> wishFluids = WISH_FLUIDS.get();
                        if (wishFluids != null) {
                            String fluidId = id.toString();
                            long available = wishFluids.computeIfAbsent(fluidId, CraftSim::fluidStock);
                            if (available < needed) {
                                kind = Kind.MISSING;
                            }
                            wishFluids.put(fluidId, Math.max(0L, available - needed));
                        }
                        children.add(new Node(key, needed, kind, null, 0L, "", List.of(), false, false));
                    }
                }
            }
        }

        for (CraftStep.Chem chemical : step.chemicals()) {
            if (counter.left <= 0) {
                break;
            }

            StackKey key = SubstanceItem.chemicalKey(chemical.id());
            if (key == null) {
                continue;
            }

            long needed = crafts * Math.max(1L, chemical.mbPerRun());
            if (byOutput.containsKey(key)) {
                children.add(node(key, needed, byOutput, stock, path, visiting, depth + 1, counter, false, false));
            } else {
                counter.left--;
                Kind kind = Kind.STORAGE;
                Map<String, Long> wishFluids = WISH_FLUIDS.get();
                if (wishFluids != null) {
                    String chemicalId = "chemical:" + chemical.id();
                    long available = wishFluids.computeIfAbsent(chemicalId, ignored -> CraftSim.chemicalStock(chemical.id()));
                    if (available < needed) {
                        kind = Kind.MISSING;
                    }
                    wishFluids.put(chemicalId, Math.max(0L, available - needed));
                }
                children.add(new Node(key, needed, kind, null, 0L, "", List.of(), false, false));
            }
        }

        return List.copyOf(children);
    }

    private static String machineName(String machine) {
        if (machine == null || machine.isEmpty()) {
            return "";
        }

        ResourceLocation id = ResourceLocation.tryParse(machine);
        if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) {
            try {
                return BuiltInRegistries.BLOCK.get(id).getName().getString();
            } catch (Throwable error) {
                return machine;
            }
        }
        return machine;
    }

    private static final class Counter {
        int left = MAX_NODES;
    }

    public enum Kind {
        TARGET,
        CRAFT,
        STORAGE,
        MISSING
    }

    public record Node(
            StackKey item,
            long amount,
            Kind kind,
            @Nullable CraftStep step,
            long runs,
            String machine,
            List<Node> children,
            boolean repeat,
            boolean tool,
            int part,
            int parts
    ) {
        public Node(StackKey item, long amount, Kind kind, @Nullable CraftStep step, long runs,
                    String machine, List<Node> children, boolean repeat, boolean tool) {
            this(item, amount, kind, step, runs, machine, children, repeat, tool, 0, 0);
        }

        public boolean expandable() {
            return !children.isEmpty();
        }
    }
}
