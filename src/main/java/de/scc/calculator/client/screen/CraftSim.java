package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.SccLog;
import de.scc.calculator.calc.BredTraits;
import de.scc.calculator.calc.CalcResult;
import de.scc.calculator.calc.CalcSettings;
import de.scc.calculator.calc.CalculationEngine;
import de.scc.calculator.calc.CraftingPlan;
import de.scc.calculator.calc.ItemGraph;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.SccExtraRecipes;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.Ae2Book;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.ClientBudget;
import de.scc.calculator.client.CustomRecipeBook;
import de.scc.calculator.client.TradeBook;
import de.scc.calculator.compat.chisel.Chisels;
import de.scc.calculator.compat.create.CreateAssembly;
import de.scc.calculator.compat.create.CreateFan;
import de.scc.calculator.compat.create.CreateKit;
import de.scc.calculator.compat.custommachinery.CmMachines;
import de.scc.calculator.compat.villagers.VillagerTrades;
import de.scc.calculator.network.AutoCompress;
import de.scc.calculator.network.CraftOrders;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.network.CustomRecipe;
import de.scc.calculator.network.LegacyCalculators;
import de.scc.calculator.network.LogicPlan;
import de.scc.calculator.network.RecipeRules;
import de.scc.calculator.network.SubstanceItem;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * The craftability brain behind the terminal: decides whether an item can be
 * crafted from the current network, simulates a plan step by step, and runs
 * background/deep checks for the terminal list.
 *
 * <p>Ported from SCC 1.6.5 {@code client.screen.CraftSim}. The only platform
 * adaptation is the terminal source: the original read stock, reservations,
 * compression pairs and tool uses from {@code TerminalBlockEntity}; the Fabric
 * port has the bounded {@code TerminalSnapshotPayload} client model instead, so
 * the stock entry points take the snapshot's stack counts directly. Reserved
 * amounts, compress pairs and per-tool uses are not carried by that model, which
 * is exactly the original's degraded path when they are empty or unknown.</p>
 */
public final class CraftSim {
    private static final int BUDGET = 200000;
    private static final int MAX_CANDIDATES = 12;
    private static final int MAX_DEPTH = 40;
    public static final int MAX_STEPS = 512;
    private static final int SEARCH_STEPS = 8192;
    private static final Map<StackKey, Boolean> ONE_CACHE = new HashMap<>();
    private static int answerGeneration;
    private static final Map<StackKey, Set<StackKey>> USED = new HashMap<>();
    private static final int USED_MAX = 20000;
    private static final Map<StackKey, List<SccRecipe>> USABLE = new HashMap<>();
    private static final Map<StackKey, List<StackKey>> BLAME = new LinkedHashMap<>();
    private static final Map<StackKey, String> NEEDS = new LinkedHashMap<>();
    public static final String CRAFTER = "@crafter";
    public static final String LENS = "@lens:";
    public static final String CM = "@cm:";
    public static final String SEED = "@seed:";
    private static final Set<StackKey> STALE = new HashSet<>();
    private static Map<StackKey, Long> passStock = Map.of();
    private static long passStamp = Long.MIN_VALUE;
    private static Map<StackKey, Long> sweepStock = Map.of();
    private static long sweepStamp = Long.MIN_VALUE;
    private static long lastSweep;
    private static long lastSlowSweep;
    private static final long SWEEP_MILLIS = 4000L;
    private static final long SLOW_SWEEP_MILLIS = 60000L;
    private static List<String> netMachines = List.of();
    private static RecipeRules netRules = RecipeRules.EMPTY;
    private static Map<String, Set<String>> netLimits = Map.of();
    private static Set<StackKey> netHeldTools = Set.of();
    private static boolean netHasCrafter = true;
    private static String netKey = "?";
    @Nullable
    private static Set<String> netCategories;
    private static Map<String, Long> netFluids = Map.of();
    @Nullable
    private static Map<String, Long> lastFluidsArg;
    @Nullable
    private static String netText;
    private static boolean netTextCrafter;
    private static String netShape = "";
    private static final Set<StackKey> CHEM_GONE = new HashSet<>();
    private static long lastChemMark;
    private static long lastChemNew;
    private static Set<String> netOwnOnly = Set.of();
    private static Map<String, Map<String, Long>> netBuffers = Map.of();
    private static Map<String, Long> netChemicals = Map.of();
    private static Map<String, Integer> netPriority = Map.of();
    private static final Set<String> ASSEMBLY_LINES = Set.of("create:sequenced_assembly");
    @Nullable
    private static StackKey seedItem;
    private static long seed;
    private static final Set<String> VANILLA_COOKING =
            Set.of("minecraft:smelting", "minecraft:blasting", "minecraft:smoking");
    private static final Map<String, Boolean> SIDE = new ConcurrentHashMap<>();
    @Nullable
    private static volatile Map<String, Set<Item>> sideOutputs;
    @Nullable
    private static volatile RecipeBook sideBook;
    private static volatile int sideCount = -1;
    private static Map<StackKey, Long> origin = Map.of();
    private static Map<Item, AutoCompress.Pair> family = Map.of();
    private static long checkDeadline;
    public static final long QUICK_MILLIS = 3L;
    public static final long DEEP_MILLIS_CAP = 8L;
    private static final int DEEP_TRIES = 3;
    private static final Map<StackKey, Integer> DEEP_SEEN = new HashMap<>();
    private static final long[] DEEP_CAP_LADDER = new long[]{8L, 14L, 24L};
    public static int devStepMicros;
    @Nullable
    private static StackKey lentItem;
    private static long lent;
    private static final Set<String> DATA_SERIALIZERS = Set.of("mekanism:mek_data");
    private static final Map<String, Boolean> CARRIES = new ConcurrentHashMap<>();
    @Nullable
    private static volatile Object carriesOwner;
    private static final Map<String, Boolean> ACCEPTS = new ConcurrentHashMap<>();
    private static final long MAX_INGREDIENT = 100000L;
    private static long orderAmount = 1L;
    private static final int MAX_SPLIT_RECIPES = 2;
    private static final int MAX_SPLIT_TRIES = 48;
    private static int splitTries = 48;
    private static final ThreadLocal<Boolean> REUSE_WISH = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static boolean reuse;
    private static final int MAX_PORTIONS = 16;
    private static final ThreadLocal<Map<StackKey, SccRecipe>> ROUTE_WISH = ThreadLocal.withInitial(Map::of);
    private static final ThreadLocal<List<String>> ROUTE_NOTES = ThreadLocal.withInitial(ArrayList::new);
    private static final Map<SccRecipe, List<Container>> CONTAINERS = new IdentityHashMap<>();
    private static final Map<StackKey, Optional<StackKey>> CONTAINER_OF = new HashMap<>();
    private static final Map<String, Boolean> ITEM_REMAINDERS = new HashMap<>();
    private static final int CUSTOM_BONUS = 30;
    private static final int COLOR_SHORT = 4;
    private static final int COLOR_MAX = 16;
    private static final int EXPAND_MAX = 6;
    private static final int LIST_MAX = 40;
    private static final int OPTION_ICONS = 24;
    private static final Map<String, Boolean> DETOUR = new HashMap<>();
    private static final Map<String, Boolean> LOOP = new HashMap<>();
    private static final int MAX_OPTION_TRIES = 4;
    private static final int OPTION_SCAN = 64;
    private static final ThreadLocal<StackKey> MATERIAL_HINT = new ThreadLocal<>();
    private static final Map<String, Optional<StackKey>> OWN_MATERIAL = new HashMap<>();
    private static final Set<String> CHOICE_LOGGED = new HashSet<>();
    private static final int REACH_STOCK = 0;
    private static final int REACH_FAR = 6;
    private static final int REACH_NONE = 7;
    private static final int NO_RECIPE = 14;
    private static final int REACH_BUDGET = 20000;
    private static final int REACH_DEPTH = 4;
    @SuppressWarnings("unchecked")
    private static final Map<StackKey, Integer>[] REACH_CACHE = new Map[5];
    @Nullable
    private static Map<StackKey, Long> reachStock;
    private static int reachBudget;
    private static int reachCuts;
    private static final long NEW_TYPE_MILLIS = 750L;
    private static long lastTypeProbe;
    private static String focused;
    @Nullable
    private static Map<StackKey, Long> lastStock;
    private static final LinkedHashSet<StackKey> WANTED;
    private static final Set<StackKey> SURE_NOT;
    private static final Set<StackKey> MAYBE;
    private static final Set<StackKey> NO_PROOF;
    private static Set<StackKey> proofKeys;
    private static Set<Item> proofKinds;
    @Nullable
    private static Map<StackKey, Long> proofStock;
    private static final int PROOF_ITEMS = 3000;
    private static final int PROOF_EDGES = 60000;
    private static final long PROOF_NANOS = 1000000L;
    private static long statProof;
    private static List<StackKey> scanList;
    private static int scanSize;
    private static int scanAt;
    private static final int QUICK_BUDGET = 4000;
    private static final int QUICK_CANDIDATES = 4;
    private static final int DEEP_BUDGET = 40000;
    private static final int DEEP_CANDIDATES = 8;
    private static final long DEEP_MILLIS = 4L;
    private static final Map<StackKey, int[]> RESUME;
    private static final Set<StackKey> DEEP;
    private static final Map<StackKey, long[]> GAVE_UP;
    private static final long GAVE_UP_FIRST_MILLIS = 120000L;
    private static final long GAVE_UP_MAX_MILLIS = 1800000L;
    private static int giveUpLogged;
    private static int deepLogged;
    private static long deepPauseUntil;
    @Nullable
    private static SimTask<Result> deepTask;
    @Nullable
    private static StackKey deepItem;
    private static volatile long deepBusy;
    private static final long DEEP_SLICE_NANOS = 5000000L;
    private static int slowLogged;
    public static int devListBuilds;
    public static long devListNanos;
    private static long statQueries;
    private static long statNanos;
    private static long statMax;
    private static long statOver20;
    private static long statDeep;
    private static long statGiveUps;
    private static long statSince;
    public static int devOldCatchUp;

    public static int answerGeneration() {
        return answerGeneration;
    }

    private static void answer(StackKey key, @Nullable Boolean value) {
        Boolean previous = value == null ? ONE_CACHE.remove(key) : ONE_CACHE.put(key, value);
        if (!Objects.equals(previous, value)) {
            answerGeneration++;
        }
    }

    private static void noteMachine(StackKey key, List<SccRecipe> recipes, @Nullable SccRecipe chosen,
                                    RecipeBook book) {
        if (NEEDS.containsKey(key) || NEEDS.size() >= 16) {
            return;
        }

        SccRecipe recipe = chosen == null || !recipes.isEmpty() && !recipes.contains(chosen)
                ? (recipes.isEmpty() ? null : recipes.get(0))
                : chosen;
        if (recipe == null) {
            return;
        }

        CreateAssembly.Info assembly = splitAssembly(recipe);
        List<String> missing = assembly == null ? List.of() : missingStations(assembly, book);
        String need;
        if (isCrafting(recipe)) {
            need = CRAFTER;
        } else if (!missing.isEmpty()) {
            need = String.join("+", missing);
        } else {
            String type = recipe.typeId().toString();
            Iterator<String> catalysts = book.catalystsOf(type).iterator();
            need = catalysts.hasNext() ? catalysts.next() : type;
            if (onlyReconstructor(type)) {
                need = LENS + type;
            } else if ("custommachinery:custom_machine_block".equals(need)) {
                need = CM + type;
            }
        }

        NEEDS.put(key, need);
    }

    /**
     * Fabric adaptation of {@code AaReconstructor.onlyReconstructor}: the port omits the
     * Actually Additions integration, so the two pure type guards live here.
     */
    private static boolean onlyReconstructor(@Nullable String type) {
        return "actuallyadditions:laser".equals(type) || "actuallyadditions:color_change".equals(type);
    }

    private static final ResourceLocation RECONSTRUCTOR =
            ResourceLocation.fromNamespaceAndPath("actuallyadditions", "atomic_reconstructor");

    public static List<Component> machineLines(Result result, int limit) {
        Map<StackKey, String> machines = result.machines();
        if (machines == null || machines.isEmpty()) {
            return List.of();
        }

        ArrayList<Entry<StackKey, String>> missing = new ArrayList<>();
        for (Entry<StackKey, String> entry : machines.entrySet()) {
            if (result.missing().containsKey(entry.getKey())) {
                missing.add(entry);
            }
        }

        HashSet<String> seen = new HashSet<>();
        ArrayList<Component> lines = new ArrayList<>();
        for (Entry<StackKey, String> entry : missing) {
            if (!seen.add(entry.getValue())) {
                continue;
            }
            if (lines.size() >= limit) {
                break;
            }
            if (!entry.getValue().startsWith(SEED)) {
                String key = netOwnOnly.contains(entry.getValue()) ? "scc.gui.order.needs.ownonly" : "scc.gui.order.needs";
                lines.add(Component.translatable(key, machineName(entry.getValue()),
                        entry.getKey().display().getHoverName()));
            }
        }
        return lines;
    }

    public static List<Component> seedLines(Result result, int limit) {
        Map<StackKey, String> machines = result.machines();
        if (machines == null || machines.isEmpty()) {
            return List.of();
        }

        ArrayList<Component> lines = new ArrayList<>();
        for (Entry<StackKey, String> entry : machines.entrySet()) {
            if (lines.size() >= limit) {
                break;
            }
            if (!entry.getValue().startsWith(SEED) || !result.missing().containsKey(entry.getKey())) {
                continue;
            }

            long amount;
            try {
                amount = Long.parseLong(entry.getValue().substring(SEED.length()));
            } catch (NumberFormatException error) {
                amount = 1L;
            }
            lines.add(Component.translatable("scc.gui.order.needs.seed", amount,
                    entry.getKey().display().getHoverName()));
        }
        return lines;
    }

    public static Component machineName(String machine) {
        if (CRAFTER.equals(machine)) {
            return Component.translatable("scc.gui.order.needs.crafter");
        }

        if (machine.indexOf('+') > 0) {
            MutableComponent text = Component.empty();
            String[] parts = machine.split("\\+");
            for (int index = 0; index < parts.length; index++) {
                if (index > 0) {
                    text.append(" + ");
                }
                text.append(machineName(parts[index]));
            }
            return text;
        }

        if (CraftStep.inWorld(ResourceLocation.tryParse(machine))) {
            return Component.translatable("scc.gui.order.needs.inworld");
        }

        if (machine.startsWith(LENS)) {
            return Component.translatable("actuallyadditions:color_change".equals(machine.substring(LENS.length()))
                    ? "scc.recon.needs.color" : "scc.recon.needs.laser");
        }

        if (machine.startsWith(CM)) {
            Component name = CmMachines.machineName(machine.substring(CM.length()));
            return name != null ? name : Component.literal(machine.substring(CM.length()));
        }

        String goo = "scc:just_gooey_calculator_t";
        if (machine.startsWith(goo) && machine.length() > goo.length()
                && machine.charAt(goo.length()) >= '1' && machine.charAt(goo.length()) <= '4') {
            return Component.translatable(machine.endsWith("_s")
                            ? "scc.gui.order.needs.goo_smelter" : "scc.gui.order.needs.goo",
                    machine.charAt(goo.length()) - '0');
        }

        ResourceLocation id = ResourceLocation.tryParse(machine);
        if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
            return new ItemStack(BuiltInRegistries.ITEM.get(id)).getHoverName();
        }
        return id != null && BuiltInRegistries.BLOCK.containsKey(id)
                ? BuiltInRegistries.BLOCK.get(id).getName()
                : Component.literal(machine);
    }

    public static List<StackKey> blameOf(StackKey key) {
        List<StackKey> blame = BLAME.get(key);
        return blame == null ? List.of() : blame;
    }

    public static RecipeRules netRules() {
        return netRules;
    }

    public static void previewRule(String rule) {
        RecipeRules copy = netRules.copy();
        if (copy.apply(rule, "", 0L) == null) {
            exclusive("recipe rule");
            netRules = copy;
            netCategories = null;
            netKey = "?";
            netShape = "";
            netText = null;
            invalidate();
        }
    }

    @Nullable
    private static StackKey heldTool(ItemGraph.Child child, ItemGraph graph) {
        if (netHeldTools.isEmpty() || child.consumed()) {
            return null;
        }

        if (netHeldTools.contains(child.item())) {
            return child.item();
        }

        for (StackKey option : graph.baseOptionsOf(child.key())) {
            if (netHeldTools.contains(option)) {
                return option;
            }
        }
        return null;
    }

    private static boolean runs(String machine, String type, RecipeBook book) {
        if (!book.catalystsOf(type).contains(machine)) {
            return false;
        }
        if (netRules.forbidsMachine(type, machine)) {
            return false;
        }

        Set<String> limits = netLimits.get(machine);
        return limits == null || limits.contains(type);
    }

    public static void setFluids(Map<String, Long> fluids) {
        if (fluids == lastFluidsArg) {
            return;
        }

        lastFluidsArg = fluids;
        if (!netFluids.equals(fluids == null ? Map.of() : fluids)) {
            exclusive("tank contents changed");
            netFluids = fluids == null ? Map.of() : Map.copyOf(fluids);
        }
    }

    private static boolean fluidsAvailable(SccRecipe recipe, long runs) {
        return fluidsAvailable(recipe, runs, Map.of());
    }

    private static boolean fluidsAvailable(SccRecipe recipe, long runs, Map<String, Long> used) {
        if (recipe.fluids().isEmpty()) {
            return true;
        }

        boolean substance = recipe.hasRequiredSubstance();
        for (SccRecipe.Fluid fluid : recipe.fluids()) {
            if (!fluid.optional() || !substance) {
                String id = fluidFor(fluid);
                long available = netFluids.getOrDefault(id, 0L) - used.getOrDefault(id, 0L);
                if (available < mul(runs, fluid.amount())) {
                    return false;
                }
            }
        }
        return true;
    }

    @Nullable
    private static Map<StackKey, Long> craftFluids(SccRecipe recipe, long runs, Sim sim, CraftingPlan plan,
                                                   ItemGraph graph, RecipeBook book, Deque<StackKey> path,
                                                   int[] budget, int maxCandidates) {
        boolean substance = recipe.hasRequiredSubstance();
        ArrayList<Object[]> gaps = new ArrayList<>(1);
        for (SccRecipe.Fluid fluid : recipe.fluids()) {
            if (!fluid.optional() || !substance) {
                String id = fluidFor(fluid);
                long available = netFluids.getOrDefault(id, 0L) - sim.fluidUsed.getOrDefault(id, 0L);
                long missing = mul(runs, fluid.amount()) - Math.max(0L, available);
                if (missing > 0L) {
                    StackKey key = SubstanceItem.fluidKey(id);
                    if (key == null || book.recipesFor(key).isEmpty()) {
                        return null;
                    }
                    gaps.add(new Object[]{id, key, missing});
                }
            }
        }

        Map<String, Long> held = null;
        for (SccRecipe.Fluid fluid : recipe.fluids()) {
            if (!fluid.optional() || !substance) {
                String id = fluidFor(fluid);
                long available = netFluids.getOrDefault(id, 0L) - sim.fluidUsed.getOrDefault(id, 0L);
                held = hold(sim.fluidUsed, held, id, Math.min(mul(runs, fluid.amount()), Math.max(0L, available)));
            }
        }

        LinkedHashMap<StackKey, Long> missing = new LinkedHashMap<>();
        for (Object[] gap : gaps) {
            String id = (String) gap[0];
            StackKey key = (StackKey) gap[1];
            long amount = (Long) gap[2];
            Map<StackKey, Long> resolved = resolve(key, amount, sim, plan, graph, book, path, budget, maxCandidates);
            if (!resolved.isEmpty()) {
                resolved.forEach((item, count) -> missing.merge(item, count, Long::sum));
            } else {
                sim.fluidUsed.merge(id, -amount, Long::sum);
            }
        }

        release(sim.fluidUsed, held);
        return missing;
    }

    private static Map<String, Long> hold(Map<String, Long> used, @Nullable Map<String, Long> held,
                                          String id, long amount) {
        if (amount <= 0L) {
            return held;
        }

        Map<String, Long> result = held == null ? new HashMap<>(2) : held;
        used.merge(id, amount, Long::sum);
        result.merge(id, amount, Long::sum);
        return result;
    }

    private static boolean anyInStock(Collection<StackKey> keys, Sim sim) {
        for (StackKey key : keys) {
            if (sim.stock.getOrDefault(key, 0L) > 0L) {
                return true;
            }
        }
        return false;
    }

    private static void release(Map<String, Long> used, @Nullable Map<String, Long> held) {
        if (held != null) {
            held.forEach((id, amount) -> used.merge(id, -amount, Long::sum));
            held.clear();
        }
    }

    private static Map<StackKey, Long> fluidGaps(SccRecipe recipe, long runs, Map<String, Long> used) {
        LinkedHashMap<StackKey, Long> gaps = new LinkedHashMap<>();
        boolean substance = recipe.hasRequiredSubstance();
        for (SccRecipe.Fluid fluid : recipe.fluids()) {
            if (!fluid.optional() || !substance) {
                String id = fluidFor(fluid);
                long available = netFluids.getOrDefault(id, 0L) - used.getOrDefault(id, 0L);
                long missing = mul(runs, fluid.amount()) - Math.max(0L, available);
                if (missing > 0L) {
                    StackKey key = SubstanceItem.fluidKey(id);
                    if (key == null) {
                        return Map.of();
                    }
                    gaps.merge(key, missing, Long::sum);
                }
            }
        }
        return gaps;
    }

    public static String fluidFor(SccRecipe.Fluid fluid) {
        return fluid.alts().isEmpty() ? fluid.id() : fluid.pick(id -> netFluids.getOrDefault(id, 0L));
    }

    public static long fluidStock(String id) {
        return netFluids.getOrDefault(id, 0L);
    }

    public static long chemicalStock(String id) {
        return netChemicals.getOrDefault(id, 0L);
    }

    private static void useFluids(SccRecipe recipe, long runs, Map<String, Long> used) {
        boolean substance = recipe.hasRequiredSubstance();
        for (SccRecipe.Fluid fluid : recipe.fluids()) {
            if (!fluid.optional() || !substance) {
                used.merge(fluidFor(fluid), mul(runs, fluid.amount()), Long::sum);
            }
        }
    }

    private static List<CraftStep.Fluid> fluidsOf(SccRecipe recipe) {
        if (recipe.fluids().isEmpty()) {
            return List.of();
        }

        ArrayList<CraftStep.Fluid> fluids = new ArrayList<>(recipe.fluids().size());
        for (SccRecipe.Fluid fluid : recipe.fluids()) {
            ResourceLocation id = ResourceLocation.tryParse(fluidFor(fluid));
            if (id != null && BuiltInRegistries.FLUID.containsKey(id)) {
                fluids.add(new CraftStep.Fluid(BuiltInRegistries.FLUID.get(id), fluid.amount(),
                        fluid.optional() && recipe.hasRequiredSubstance()));
            }
        }
        return List.copyOf(fluids);
    }

    public static void setNetworkText(String text, boolean hasCrafter) {
        if (text != netText || hasCrafter != netTextCrafter) {
            setNetwork(text != null && !text.isEmpty() ? List.of(text.split(" ")) : List.of(), hasCrafter);
            netText = text;
            netTextCrafter = hasCrafter;
        }
    }

    public static void setNetwork(List<String> tokens, boolean hasCrafter) {
        netText = null;
        String key = String.join(" ", tokens) + "|" + hasCrafter;
        if (key.equals(netKey)) {
            return;
        }

        StringBuilder shapeBuilder = new StringBuilder(key.length());
        for (String token : tokens) {
            if (!token.startsWith("^") && !token.startsWith("~")) {
                shapeBuilder.append(token).append(' ');
            }
        }

        String shape = shapeBuilder.append('|').append(hasCrafter).toString();
        boolean sameShape = shape.equals(netShape);
        if (!sameShape) {
            exclusive("network changed");
        }

        netKey = key;
        netShape = shape;
        ArrayList<String> machines = new ArrayList<>(tokens.size());
        HashMap<String, Integer> priority = new HashMap<>();
        HashMap<String, Map<String, Long>> buffers = new HashMap<>();
        HashMap<String, Set<String>> limits = new HashMap<>();
        HashMap<String, Long> chemicals = new HashMap<>();
        HashSet<String> ownOnly = new HashSet<>();
        RecipeRules rules = new RecipeRules();
        HashSet<StackKey> heldTools = new HashSet<>();

        for (String token : tokens) {
            if (!token.isEmpty() && token.charAt(0) == '#') {
                rules.readMark(token);
            } else if (token.startsWith("^")) {
                int split = token.lastIndexOf('=');
                if (split > 1) {
                    try {
                        chemicals.merge(token.substring(1, split), Long.parseLong(token.substring(split + 1)), Long::sum);
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else if (token.startsWith("!")) {
                int split = token.indexOf('=');
                if (split > 1) {
                    limits.put(token.substring(1, split), Set.of(token.substring(split + 1).split(",")));
                }
            } else if (token.startsWith("@")) {
                try {
                    StackKey held = StackKey.decode(new String(
                            Base64.getUrlDecoder().decode(token.substring(1)), StandardCharsets.UTF_8));
                    if (held != null) {
                        heldTools.add(held);
                    }
                } catch (IllegalArgumentException ignored) {
                }
            } else if (token.startsWith("~")) {
                String[] parts = token.substring(1).split("=");
                if (parts.length == 3) {
                    try {
                        buffers.computeIfAbsent(parts[0], ignored -> new HashMap<>())
                                .merge(parts[1], Long.parseLong(parts[2]), Long::sum);
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else if (token.startsWith("%")) {
                if (token.length() > 1) {
                    ownOnly.add(token.substring(1));
                }
            } else if (token.startsWith("+")) {
                int split = token.lastIndexOf('=');
                if (split > 1) {
                    try {
                        priority.put(token.substring(1, split), Integer.parseInt(token.substring(split + 1)));
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else {
                machines.add(token);
            }
        }

        if (sameShape) {
            Map<String, Long> before = chemicalTotals();
            netBuffers = Map.copyOf(buffers);
            netChemicals = Map.copyOf(chemicals);
            chemicalsMoved(before, chemicalTotals());
        } else {
            netMachines = List.copyOf(machines);
            netLimits = Map.copyOf(limits);
            netHeldTools = Set.copyOf(heldTools);
            netPriority = Map.copyOf(priority);
            netBuffers = Map.copyOf(buffers);
            netChemicals = Map.copyOf(chemicals);
            netOwnOnly = Set.copyOf(ownOnly);
            netRules = rules.isEmpty() ? RecipeRules.EMPTY : rules;
            netHasCrafter = hasCrafter;
            netCategories = null;
            invalidate();
        }
    }

    private static Map<String, Long> chemicalTotals() {
        HashMap<String, Long> totals = new HashMap<>(netChemicals);
        for (Map<String, Long> buffer : netBuffers.values()) {
            buffer.forEach((id, amount) -> totals.merge(id, amount, Long::sum));
        }
        return totals;
    }

    private static void chemicalsMoved(Map<String, Long> before, Map<String, Long> after) {
        boolean newChemical = false;
        for (Entry<String, Long> entry : before.entrySet()) {
            if (after.getOrDefault(entry.getKey(), 0L) < entry.getValue()) {
                StackKey key = SubstanceItem.chemicalKey(entry.getKey());
                if (key != null && CHEM_GONE.size() < 256) {
                    CHEM_GONE.add(key);
                }
            }
        }

        for (Entry<String, Long> entry : after.entrySet()) {
            if (entry.getValue() > 0L && before.getOrDefault(entry.getKey(), 0L) <= 0L) {
                newChemical = true;
            }
        }

        long now = Util.getMillis();
        if (!CHEM_GONE.isEmpty() && now - lastChemMark >= 2000L) {
            lastChemMark = now;
            for (Entry<StackKey, Boolean> entry : ONE_CACHE.entrySet()) {
                if (Boolean.TRUE.equals(entry.getValue())) {
                    Set<StackKey> used = USED.get(entry.getKey());
                    if (used != null && intersects(used, CHEM_GONE)) {
                        STALE.add(entry.getKey());
                        RESUME.remove(entry.getKey());
                    }
                }
            }
            CHEM_GONE.clear();
        }

        if (newChemical && now - lastChemNew >= 5000L) {
            lastChemNew = now;
            lastSlowSweep = 0L;
        }
    }

    private static long bufferFor(SccRecipe recipe, RecipeBook book, String chemical) {
        long total = netChemicals.getOrDefault(chemical, 0L);
        if (netBuffers.isEmpty()) {
            return total;
        }

        for (String catalyst : book.catalystsOf(recipe.typeId().toString())) {
            Map<String, Long> buffer = netBuffers.get(catalyst);
            if (buffer != null) {
                total += buffer.getOrDefault(chemical, 0L);
            }
        }
        return total;
    }

    @Nullable
    private static Set<StackKey> chemicalCover(SccRecipe recipe, RecipeBook book, long runs) {
        List<RecipeBook.ChemicalInput> inputs = book.chemicalInputsOf(recipe.id());
        if (inputs.isEmpty()) {
            return Set.of();
        }

        HashSet<StackKey> covered = new HashSet<>();
        for (RecipeBook.ChemicalInput input : inputs) {
            boolean enough = bufferFor(recipe, book, input.chemical()) >= mul(runs, input.mbPerRun());
            if (enough) {
                covered.addAll(input.items());
            } else if (input.items().isEmpty()) {
                return null;
            }
        }
        return covered;
    }

    private static int machinePriority(SccRecipe recipe, RecipeBook book) {
        if (netPriority.isEmpty() || isCrafting(recipe)) {
            return 0;
        }

        String type = recipe.typeId().toString();
        int best = Integer.MIN_VALUE;
        for (String machine : netMachines) {
            if (runs(machine, type, book)) {
                best = Math.max(best, netPriority.getOrDefault(machine, 0));
            }
        }
        return best == Integer.MIN_VALUE ? 0 : best;
    }

    private static Set<String> netCategories(RecipeBook book) {
        Set<String> cached = netCategories;
        if (cached != null) {
            return cached;
        }

        HashSet<String> categories = new HashSet<>();
        for (String machine : netMachines) {
            Set<String> limits = netLimits.get(machine);
            for (String category : book.categoriesForMachine(machine)) {
                if ((limits == null || limits.contains(category)) && !netRules.forbidsMachine(category, machine)) {
                    categories.add(category);
                }
            }
            categories.add(machine);
        }

        netCategories = categories;
        return categories;
    }

    public static List<String> diagnose(RecipeBook book) {
        ArrayList<String> lines = new ArrayList<>();
        lines.add("H\t" + tr("scc.report.catalogue"));
        if (book == null) {
            lines.add("B\t" + tr("scc.report.nobook"));
            return lines;
        }

        lines.add("T\t" + tr("scc.report.recipes", book.recipeCount(), book.source(), book.blockedCount()));
        lines.add((netHasCrafter ? "G\t" : "B\t")
                + tr(netHasCrafter ? "scc.report.crafter.yes" : "scc.report.crafter.no"));
        if (!netPriority.isEmpty()) {
            ArrayList<String> priorities = new ArrayList<>();
            netPriority.forEach((id, value) -> priorities.add(id + "=" + value));
            lines.add("M\t" + tr("scc.report.priority", String.join(", ", priorities)));
        }

        TreeSet<String> covered = new TreeSet<>(netCategories(book));
        lines.add("H\t" + tr("scc.report.covered", covered.size()));
        for (String category : covered) {
            lines.add("M\t" + category);
        }

        TreeMap<String, Integer> gaps = new TreeMap<>();
        book.typeCounts().forEach((type, count) -> {
            String id = type.toString();
            if (!covered.contains(id) && !SccExtraRecipes.isDirect(type) && !id.startsWith("minecraft:crafting")) {
                gaps.put(id, count);
            }
        });

        ArrayList<Entry<String, Integer>> sorted = new ArrayList<>(gaps.entrySet());
        sorted.sort((left, right) -> Integer.compare(right.getValue(), left.getValue()));
        lines.add("H\t" + tr("scc.report.gaps", sorted.size()));
        for (int index = 0; index < Math.min(12, sorted.size()); index++) {
            Entry<String, Integer> gap = sorted.get(index);
            Set<String> catalysts = book.catalystsOf(gap.getKey());
            lines.add("L\t" + tr("scc.report.gap", gap.getKey(), gap.getValue()) + "\t" + String.join(" ", catalysts));
        }

        ArrayList<String> noCategory = new ArrayList<>();
        for (String machine : netMachines) {
            if (book.categoriesForMachine(machine).isEmpty()) {
                noCategory.add(machine);
            }
        }
        if (!noCategory.isEmpty()) {
            lines.add("B\t" + tr("scc.report.nocategory", String.join(", ", noCategory)));
        }

        List<String> blockedTypes = SccConfig.get().blockedRecipeTypes;
        if (blockedTypes != null && !blockedTypes.isEmpty()) {
            lines.add("M\t" + tr("scc.report.blockedtypes", String.join(", ", blockedTypes)));
        }
        return lines;
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    public static boolean canRun(SccRecipe recipe, RecipeBook book) {
        return executable(recipe, book);
    }

    public static boolean assemblyLine(SccRecipe recipe) {
        return ASSEMBLY_LINES.contains(recipe.typeId().toString());
    }

    @Nullable
    private static String assemblyBlocked(SccRecipe recipe) {
        ClientLevel level = Minecraft.getInstance().level;
        return CreateAssembly.whyNot(level, recipe.id());
    }

    @Nullable
    private static CreateAssembly.Info splitAssembly(SccRecipe recipe) {
        if (!assemblyLine(recipe)) {
            return null;
        }

        CreateAssembly.Info info = CreateAssembly.byId(Minecraft.getInstance().level, recipe.id());
        return info != null && !info.deployOnly() ? info : null;
    }

    private static List<String> missingStations(CreateAssembly.Info info, RecipeBook book) {
        LinkedHashSet<String> missing = new LinkedHashSet<>();
        Set<String> categories = netCategories(book);
        for (CreateAssembly.Segment segment : info.segments()) {
            String category = segment.category();
            if (category == null || !categories.contains(category)) {
                missing.add(segment.machine());
            }
        }
        return List.copyOf(missing);
    }

    private static boolean executable(SccRecipe recipe, RecipeBook book) {
        if (!netRules.isEmpty()
                && (netRules.forbidsRecipe(recipe.output(), recipe.typeId().toString())
                    || netRules.forbidsRecipeId(recipe.output(), recipe.id()))) {
            return false;
        }

        if (assemblyLine(recipe) && assemblyBlocked(recipe) != null) {
            return false;
        }

        if (VillagerTrades.isTrade(recipe.typeId())) {
            return TradeBook.offerFor(recipe.output()) != null;
        }

        CreateAssembly.Info assembly = splitAssembly(recipe);
        if (assembly != null) {
            return missingStations(assembly, book).isEmpty();
        }

        if (CreateAssembly.deployerRefuses(Minecraft.getInstance().level, recipe.id()) != null) {
            return false;
        }

        if (CraftStep.isExternal(recipe.typeId())) {
            return Ae2Book.canCraft(recipe.output());
        }

        if (SccExtraRecipes.isDirect(recipe.typeId())) {
            return true;
        }

        if (isCrafting(recipe)) {
            return netHasCrafter;
        }

        String type = recipe.typeId().toString();
        if (!fanStationFits(recipe, type)) {
            return false;
        }

        if (netCategories(book).contains(type)) {
            return true;
        }

        if (CustomRecipe.isCustomCategory(recipe.typeId())) {
            return false;
        }

        if (!book.catalystsOf(type).isEmpty()) {
            return false;
        }

        if (!namespaceFallback(recipe)) {
            return false;
        }

        String prefix = recipe.typeId().getNamespace() + ":";
        for (String machine : netMachines) {
            if (machine.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean fanStationFits(SccRecipe recipe, String type) {
        if (netLimits.isEmpty() || recipe.inputs().isEmpty()) {
            return true;
        }

        String mark = CreateFan.TYPE_MARK;
        boolean anyFan = false;
        ClientLevel level = Minecraft.getInstance().level;
        ItemStack output = recipe.output().display();
        for (Set<String> limits : netLimits.values()) {
            for (String limit : limits) {
                if (!limit.startsWith(mark)) {
                    continue;
                }

                String fanType = limit.substring(mark.length());
                if (!CreateFan.acceptedCategories(CreateFan.categoryOf(fanType)).contains(type)) {
                    continue;
                }

                anyFan = true;
                for (SccRecipe.Input input : recipe.inputs()) {
                    if (input.consumed() && !input.options().isEmpty()) {
                        for (int index = 0; index < Math.min(3, input.options().size()); index++) {
                            if (CreateFan.makes(level, fanType, input.options().get(index).display(), output)) {
                                return true;
                            }
                        }
                        break;
                    }
                }
            }
        }
        return !anyFan;
    }

    private static boolean tryTakeSeed(StackKey key, long amount) {
        if (key != null && key.equals(seedItem) && amount > 0L && seed >= amount) {
            seed -= amount;
            return true;
        }
        return false;
    }

    public static boolean namespaceFallback(SccRecipe recipe) {
        return CraftStep.inWorld(recipe.typeId()) ? false : !"create".equals(recipe.typeId().getNamespace());
    }

    private static List<CraftStep> assemblySteps(SccRecipe recipe, CraftStep step, RecipeBook book) {
        CreateAssembly.Info info = splitAssembly(recipe);
        ResourceLocation recipeId = ResourceLocation.tryParse(recipe.id());
        if (info == null || recipeId == null) {
            return List.of(step);
        }

        StackKey base = null;
        for (CraftStep.Ing input : step.inputs()) {
            if (info.base().test(input.item().display())) {
                base = input.item();
                break;
            }
        }
        if (base == null) {
            return List.of(step);
        }

        List<CreateAssembly.Segment> segments = info.segments();
        ArrayList<CraftStep> result = new ArrayList<>(segments.size());
        StackKey current = base;
        for (int index = 0; index < segments.size(); index++) {
            CreateAssembly.Segment segment = segments.get(index);
            String category = segment.category();
            ResourceLocation categoryId = category == null ? null : ResourceLocation.tryParse(category);
            if (categoryId == null) {
                return List.of(step);
            }

            ArrayList<CraftStep.Ing> inputs = new ArrayList<>();
            inputs.add(new CraftStep.Ing(current, 1, true));
            LinkedHashMap<StackKey, Integer> held = new LinkedHashMap<>();
            for (Ingredient ingredient : segment.held()) {
                StackKey found = null;
                for (CraftStep.Ing input : step.inputs()) {
                    if (!input.item().equals(base) && ingredient.test(input.item().display())) {
                        found = input.item();
                        break;
                    }
                }
                if (found == null) {
                    return List.of(step);
                }
                held.merge(found, 1, Integer::sum);
            }
            held.forEach((item, count) -> inputs.add(new CraftStep.Ing(item, count, true)));

            ArrayList<CraftStep.Fluid> fluids = new ArrayList<>();
            for (CreateKit.FluidAmount fluid : segment.fluids()) {
                ResourceLocation fluidId = ResourceLocation.tryParse(fluid.id());
                if (fluidId == null || !BuiltInRegistries.FLUID.containsKey(fluidId)) {
                    return List.of(step);
                }
                fluids.add(new CraftStep.Fluid(BuiltInRegistries.FLUID.get(fluidId), fluid.amount()));
            }

            boolean last = index == segments.size() - 1;
            String machine = machineForCategory(category, book);
            if (machine.isEmpty()) {
                machine = segment.machine();
            }

            if (last) {
                result.add(new CraftStep(step.recipeId(), categoryId, step.output(), step.outputCount(),
                        step.crafts(), inputs, machine, fluids, List.of(), step.chance(),
                        step.chancy() ? step.want() : 0L));
            } else {
                ItemStack transitional = CreateAssembly.transitionalAt(info, recipeId, segment.to());
                StackKey key = transitional == null ? null : StackKey.of(transitional);
                if (key == null) {
                    return List.of(step);
                }
                result.add(new CraftStep(step.recipeId(), categoryId, key, 1, step.crafts(), inputs, machine, fluids));
                current = key;
            }
        }
        return result;
    }

    private static String machineForCategory(String category, RecipeBook book) {
        String pinned = pinnedMachine(category, book);
        if (pinned != null) {
            return pinned;
        }

        String best = "";
        int bestPriority = Integer.MIN_VALUE;
        boolean bestSide = true;
        int bestRank = Integer.MAX_VALUE;
        for (String machine : netMachines) {
            if (!runs(machine, category, book)) {
                continue;
            }

            int rank = netRules.machineRank(category, machine);
            int priority = netPriority.getOrDefault(machine, 0);
            boolean side = sideMode(machine, category, book);
            if (best.isEmpty() || rank < bestRank
                    || rank == bestRank && (priority > bestPriority
                        || priority == bestPriority && bestSide && !side)) {
                bestRank = rank;
                bestPriority = priority;
                bestSide = side;
                best = machine;
            }
        }
        return best;
    }

    @Nullable
    static String pinnedMachine(String category, RecipeBook book) {
        String rule = netRules.machinePick(category);
        if (rule != null && netMachines.contains(rule) && runs(rule, category, book)) {
            return rule;
        }

        String override = CalcSettings.get().machineOverride(category);
        return override != null && netMachines.contains(override) && runs(override, category, book) ? override : null;
    }

    static List<String> otherMachines(SccRecipe recipe, String machine, RecipeBook book) {
        String type = recipe.typeId().toString();
        if (isCrafting(recipe) || CustomRecipe.isCustomCategory(recipe.typeId())) {
            return List.of();
        }

        if (!runs(machine, type, book)) {
            return List.of();
        }

        boolean side = sideMode(machine, type, book);
        int rank = netRules.machineRank(type, machine);
        ArrayList<String> others = new ArrayList<>();
        for (String other : netMachines) {
            if (!other.equals(machine) && runs(other, type, book)
                    && (side || !sideMode(other, type, book))
                    && netRules.machineRank(type, other) <= rank) {
                others.add(other);
                if (others.size() >= 8) {
                    break;
                }
            }
        }
        return others;
    }

    static List<String> machinesForCategory(String category, RecipeBook book) {
        ArrayList<String> machines = new ArrayList<>();
        for (String machine : netMachines) {
            if (runs(machine, category, book)) {
                machines.add(machine);
            }
        }
        return machines;
    }

    static String plannedMachine(SccRecipe recipe, RecipeBook book) {
        return machineFor(recipe, book);
    }

    static boolean sideMode(String machine, String category, RecipeBook book) {
        int split = machine.indexOf(':');
        if (split <= 0 || category.indexOf(':') <= 0) {
            return false;
        }

        String prefix = machine.substring(0, split + 1);
        if (category.startsWith(prefix)) {
            return false;
        }

        if (sideBook != book || sideCount != book.recipeCount()) {
            SIDE.clear();
            sideOutputs = null;
            sideBook = book;
            sideCount = book.recipeCount();
        }

        String cacheKey = machine + "|" + category;
        Boolean cached = SIDE.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        boolean side = false;
        Map<String, Set<Item>> outputs = outputsByType(book);
        Set<Item> own = outputs.getOrDefault(category, Set.of());
        for (String categoryOfMachine : book.categoriesForMachine(machine)) {
            if (!categoryOfMachine.equals(category) && categoryOfMachine.startsWith(prefix)) {
                Set<Item> other = outputs.get(categoryOfMachine);
                if (other != null && !other.isEmpty()) {
                    int foreign = 0;
                    for (Item item : other) {
                        if (!own.contains(item)) {
                            foreign++;
                        }
                    }
                    if (foreign >= 3) {
                        side = true;
                        break;
                    }
                }
            }
        }

        SIDE.put(cacheKey, side);
        return side;
    }

    @Nullable
    static SccRecipe cookingOriginal(SccRecipe recipe, RecipeBook book) {
        if (recipe == null || recipe.output() == null || VANILLA_COOKING.contains(recipe.typeId().toString())) {
            return null;
        }

        if (recipe.inputs().size() != 1) {
            return null;
        }

        SccRecipe fallback = null;
        for (SccRecipe candidate : book.recipesFor(recipe.output())) {
            if (!mirrors(recipe, candidate)) {
                continue;
            }
            if (canRun(candidate, book)) {
                return candidate;
            }
            if (fallback == null) {
                fallback = candidate;
            }
        }
        return fallback;
    }

    private static boolean mirrors(SccRecipe recipe, SccRecipe other) {
        if (recipe == null || other == null || recipe == other || recipe.output() == null) {
            return false;
        }

        return VANILLA_COOKING.contains(other.typeId().toString())
                && !VANILLA_COOKING.contains(recipe.typeId().toString())
                && recipe.inputs().size() == 1
                && recipe.output().equals(other.output())
                && recipe.outputCount() == other.outputCount()
                && sameInputs(recipe, other);
    }

    private static boolean sameInputs(SccRecipe left, SccRecipe right) {
        if (left.inputs().size() != right.inputs().size()) {
            return false;
        }

        for (int index = 0; index < left.inputs().size(); index++) {
            SccRecipe.Input a = left.inputs().get(index);
            SccRecipe.Input b = right.inputs().get(index);
            if (a.count() != b.count()) {
                return false;
            }
            if (!new HashSet<>(a.options()).equals(new HashSet<>(b.options()))) {
                return false;
            }
        }
        return true;
    }

    private static int copyPenalty(SccRecipe recipe, RecipeBook book) {
        SccRecipe original = cookingOriginal(recipe, book);
        if (original == null || !canRun(original, book)) {
            return 0;
        }

        String type = recipe.typeId().toString();
        String originalType = original.typeId().toString();
        if (pinnedMachine(originalType, book) != null && pinnedMachine(type, book) == null) {
            return 30;
        }

        String machine = machineForCategory(type, book);
        return !machine.isEmpty() && sideMode(machine, originalType, book) ? 2 : 0;
    }

    private static Map<String, Set<Item>> outputsByType(RecipeBook book) {
        Map<String, Set<Item>> cached = sideOutputs;
        if (cached != null) {
            return cached;
        }

        HashMap<String, Set<Item>> outputs = new HashMap<>();
        for (SccRecipe recipe : book.all().values()) {
            if (recipe.output() != null) {
                outputs.computeIfAbsent(recipe.typeId().toString(), ignored -> new HashSet<>())
                        .add(recipe.output().item());
            }
        }

        sideOutputs = outputs;
        return outputs;
    }

    private static String machineFor(SccRecipe recipe, RecipeBook book) {
        if (isCrafting(recipe)) {
            return "";
        }

        String type = recipe.typeId().toString();
        if (CustomRecipe.isCustomCategory(recipe.typeId())) {
            return type;
        }

        String machine = machineForCategory(type, book);
        if (!machine.isEmpty()) {
            return machine;
        }

        if (!namespaceFallback(recipe)) {
            return "";
        }

        String prefix = recipe.typeId().getNamespace() + ":";
        for (String candidate : netMachines) {
            if (candidate.startsWith(prefix)) {
                return candidate;
            }
        }
        return "";
    }

    private CraftSim() {
    }

    /**
     * Terminal stock with the same preparation as the original: bred traits are
     * folded first, then compression families are expanded. The Fabric terminal
     * snapshot carries no reserved amounts and no compression pairs, so nothing
     * is subtracted and the expansion table is empty.
     */
    public static Map<StackKey, Long> stockOf(@Nullable Map<StackKey, Long> snapshot) {
        HashMap<StackKey, Long> stock = new HashMap<>();
        if (snapshot == null) {
            return stock;
        }

        if (BredTraits.planWith()) {
            HashMap<StackKey, Long> folded = new HashMap<>();
            for (Entry<StackKey, Long> entry : snapshot.entrySet()) {
                folded.merge(entry.getKey(), entry.getValue(), Long::sum);
            }
            BredTraits.fold(folded);
            for (Entry<StackKey, Long> entry : folded.entrySet()) {
                if (entry.getValue() > 0L) {
                    stock.put(entry.getKey(), entry.getValue());
                }
            }
        } else {
            for (Entry<StackKey, Long> entry : snapshot.entrySet()) {
                if (entry.getValue() > 0L) {
                    stock.put(entry.getKey(), entry.getValue());
                }
            }
        }

        AutoCompress.expand(stock, Map.of());
        return stock;
    }

    private static long stampOf(@Nullable Map<StackKey, Long> snapshot) {
        if (snapshot == null) {
            return 0L;
        }

        long stamp = snapshot.size();
        for (Entry<StackKey, Long> entry : snapshot.entrySet()) {
            stamp = stamp * 31L + entry.getValue();
        }
        return stamp * 31L + (BredTraits.planWith() ? 1 : 0);
    }

    public static Result check(StackKey target, long amount, Map<StackKey, Long> stock) {
        return check(target, amount, stock, BUDGET, MAX_CANDIDATES);
    }

    private static long deepCapFor(int round) {
        return DEEP_CAP_LADDER[Math.min(round, DEEP_CAP_LADDER.length - 1)];
    }

    private static void exclusive(String reason) {
        if (SimTask.parked()) {
            SimTask.cancelParked(reason);
        }
    }

    private static boolean overtime() {
        return checkDeadline != 0L && clock() > checkDeadline;
    }

    private static long clock() {
        return System.nanoTime() - SimTask.pausedNanos();
    }

    private static boolean stop(int[] budget) {
        SimTask.checkpoint();
        if (!overtime() && !SimTask.aborting()) {
            return false;
        }
        budget[0] = 0;
        budget[1] = 1;
        return true;
    }

    public static Result checkTimed(StackKey target, long amount, Map<StackKey, Long> stock,
                                    int budget, int candidates, long millis) {
        long previous = checkDeadline;
        checkDeadline = millis <= 0L ? 0L : clock() + millis * 1000000L;
        try {
            return check(target, amount, stock, budget, candidates);
        } finally {
            checkDeadline = previous;
        }
    }

    public static Result check(StackKey target, long amount, Map<StackKey, Long> stock, int budget, int candidates) {
        exclusive("another planning request");
        AnalysisManager manager = AnalysisManager.get();
        CraftingPlan plan = manager.plan();
        ItemGraph graph = manager.graph();
        RecipeBook book = manager.book();
        if (plan == null || graph == null || book == null) {
            return new Result(false, one(target, amount), List.of());
        }

        BLAME.clear();
        NEEDS.clear();
        Sim sim = new Sim(new StockLayer(new HashMap<>(stock)), new ArrayList<>());
        Map<StackKey, Long> previousOrigin = origin;
        origin = stock;
        Map<Item, AutoCompress.Pair> previousFamily = family;
        family = StockFamilies.pairsOf(stock);
        if (StockFamilies.member(family, target)) {
            family = Map.of();
        }

        Long inStock = sim.stock.remove(target);
        long previousSeed = seed;
        long previousOrder = orderAmount;
        orderAmount = amount;
        seedItem = target;
        seed = inStock == null ? 0L : inStock;
        int[] state = new int[]{budget, 0, 0};
        boolean previousReuse = reuse;
        reuse = REUSE_WISH.get();
        int previousSplitTries = splitTries;
        splitTries = MAX_SPLIT_TRIES;
        try {
            Map<StackKey, Long> missing = resolve(target, amount, sim, plan, graph, book,
                    new ArrayDeque<>(), state, candidates);
            NEEDS.keySet().removeIf(key -> !key.equals(target) && stock.getOrDefault(key, 0L) > 0L);
            List<CraftStep> steps = sim.steps;
            boolean ok = missing.isEmpty();
            boolean truncated = state[1] != 0;
            if (ok) {
                steps = targetLast(compact(steps, stock), target);
                if (steps.size() > MAX_STEPS) {
                    ok = false;
                    truncated = true;
                }
            }

            return new Result(ok, missing, steps, truncated, state[2] != 0,
                    NEEDS.isEmpty() ? Map.of() : new LinkedHashMap<>(NEEDS), sim.saved);
        } finally {
            origin = previousOrigin;
            family = previousFamily;
            seed = previousSeed;
            orderAmount = previousOrder;
            reuse = previousReuse;
            splitTries = previousSplitTries;
        }
    }

    @Nullable
    public static List<CraftStep> plan(StackKey target, long amount, Map<StackKey, Long> stock) {
        Result result = check(target, amount, stock);
        if (!result.isOk()) {
            return null;
        }
        return !result.steps().isEmpty() && result.steps().size() <= MAX_STEPS ? result.steps() : null;
    }

    static List<CraftStep> compact(List<CraftStep> steps, Map<StackKey, Long> stock) {
        if (steps.size() < 2) {
            return steps;
        }

        HashMap<List<Object>, Integer> mergedAt = new HashMap<>();
        ArrayList<ArrayList<CraftStep>> groups = new ArrayList<>();
        for (CraftStep step : steps) {
            Integer group = null;
            List<Object> key = null;
            if (mergeable(step)) {
                key = List.of(step.recipeId(), String.valueOf(step.typeId()), step.output(), step.outputCount(),
                        step.inputs(), String.valueOf(step.machineId()), step.pinned(), step.fluids(), step.chemicals());
                group = mergedAt.get(key);
            }

            if (group == null) {
                group = groups.size();
                groups.add(new ArrayList<>(2));
                if (key != null) {
                    mergedAt.put(key, group);
                }
            }
            groups.get(group).add(step);
        }

        if (groups.size() == steps.size()) {
            return steps;
        }

        int size = groups.size();
        ArrayList<CraftStep> merged = new ArrayList<>(size);
        HashMap<StackKey, List<Integer>> producers = new HashMap<>();
        for (int index = 0; index < size; index++) {
            List<CraftStep> group = groups.get(index);
            CraftStep first = group.get(0);
            CraftStep step = first;
            if (group.size() > 1) {
                long crafts = 0L;
                for (CraftStep part : group) {
                    crafts = Math.addExact(crafts, part.crafts());
                }
                step = new CraftStep(first.recipeId(), first.typeId(), first.output(), first.outputCount(),
                        crafts, first.inputs(), first.machineId(), first.fluids(), first.chemicals(),
                        first.chance(), first.want(), first.returns(), first.pinned(), first.others());
            }

            merged.add(step);
            producers.computeIfAbsent(step.output(), ignored -> new ArrayList<>(1)).add(index);
            for (CraftStep.Ing returned : step.returns()) {
                producers.computeIfAbsent(returned.item(), ignored -> new ArrayList<>(1)).add(index);
            }
        }

        int[] waiting = new int[size];
        ArrayList<ArrayList<Integer>> dependents = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            dependents.add(new ArrayList<>(2));
        }

        for (int index = 0; index < size; index++) {
            HashSet<Integer> edges = new HashSet<>();
            for (CraftStep.Ing input : merged.get(index).inputs()) {
                for (int producer : producers.getOrDefault(input.item(), List.of())) {
                    if (producer != index && edges.add(producer)) {
                        dependents.get(producer).add(index);
                    }
                }
            }
            waiting[index] = edges.size();
        }

        PriorityQueue<Integer> ready = new PriorityQueue<>();
        for (int index = 0; index < size; index++) {
            if (waiting[index] == 0) {
                ready.add(index);
            }
        }

        ArrayList<CraftStep> ordered = new ArrayList<>(size);
        while (!ready.isEmpty()) {
            int next = ready.poll();
            ordered.add(merged.get(next));
            for (int dependent : dependents.get(next)) {
                if (--waiting[dependent] == 0) {
                    ready.add(dependent);
                }
            }
        }

        if (ordered.size() != size) {
            return steps;
        }
        return !verifyPlan(ordered, stock).isEmpty() ? steps : ordered;
    }

    private static boolean mergeable(CraftStep step) {
        return step.chance() >= 1.0F && step.returns().isEmpty() && !CraftStep.isExternal(step.typeId());
    }

    public static Map<StackKey, Long> verifyPlan(List<CraftStep> steps, Map<StackKey, Long> stock) {
        HashMap<StackKey, Long> available = new HashMap<>(stock);
        LinkedHashMap<StackKey, Long> missing = new LinkedHashMap<>();
        for (CraftStep step : steps) {
            long producedFromSeeds = 0L;
            for (CraftStep.Ing input : step.inputs()) {
                long have = available.getOrDefault(input.item(), 0L);
                if (step.seeds(input)) {
                    if (have < input.count()) {
                        missing.merge(input.item(), input.count() - have, Long::sum);
                    } else {
                        producedFromSeeds += mul(input.count(), step.crafts());
                    }
                } else if (input.consumed()) {
                    long needed = mul(input.count(), step.crafts());
                    long used = Math.min(have, needed);
                    available.put(input.item(), have - used);
                    if (used < needed) {
                        missing.merge(input.item(), needed - used, Long::sum);
                    }
                } else if (have < input.count()) {
                    missing.merge(input.item(), input.count() - have, Long::sum);
                }
            }

            available.merge(step.output(), step.promised() - producedFromSeeds, Long::sum);
            for (CraftStep.Ing returned : step.returns()) {
                available.merge(returned.item(), mul(returned.count(), step.crafts()), Long::sum);
            }
        }
        return missing;
    }

    public static List<CraftStep> wishPlan(StackKey target, long amount, Set<String> blocked) {
        return wishPlan(target, amount, blocked, null);
    }

    public static List<CraftStep> wishPlan(StackKey target, long amount, Set<String> blocked,
                                           @Nullable Map<StackKey, Long> stock) {
        AnalysisManager manager = AnalysisManager.get();
        RecipeBook book = manager.book();
        ItemGraph graph = manager.graph();
        CraftingPlan plan = manager.plan();
        if (book == null || graph == null || plan == null) {
            return List.of();
        }

        CalcResult result = new CalculationEngine(book, graph, plan, CalcSettings.get())
                .runnableCheck(recipe -> canRun(recipe, book))
                .recipeLookup((key, id) -> recipeById(id, key, null))
                .calculate(target, Math.max(1L, amount));
        ArrayList<CraftStep> steps = new ArrayList<>();
        for (CalcResult.Step calculated : result.steps()) {
            SccRecipe recipe = calculated.recipe();
            ArrayList<CraftStep.Ing> inputs = new ArrayList<>();
            for (ItemGraph.Child child : graph.childrenOf(recipe)) {
                StackKey item = child.item();
                long needed = mul(Math.max(1, child.count()), calculated.crafts());
                if (stock != null && stock.getOrDefault(item, 0L) < needed) {
                    for (StackKey option : graph.optionsOf(child.key())) {
                        if (stock.getOrDefault(option, 0L) >= needed) {
                            item = option;
                            break;
                        }
                    }
                }
                inputs.add(new CraftStep.Ing(item, child.count(), child.consumed()));
            }

            String machine = "";
            if (!isCrafting(recipe)) {
                machine = machineFor(recipe, book);
                Iterator<String> catalysts = book.catalystsOf(recipe.typeId().toString()).iterator();
                if (machine.isEmpty() && catalysts.hasNext()) {
                    machine = catalysts.next();
                }
            }

            CraftStep step = new CraftStep(recipe.id(), recipe.typeId(), calculated.item(), recipe.outputCount(),
                    calculated.crafts(), inputs, machine, fluidsOf(recipe), List.of(), recipe.chance(),
                    recipe.chancy() ? calculated.needed() : 0L);
            if (!assemblyLine(recipe)) {
                steps.add(step);
                if (!canRun(recipe, book)) {
                    blocked.add(recipe.id());
                }
            } else {
                List<CraftStep> parts = assemblySteps(recipe, step, book);
                steps.addAll(parts);
                if (parts.size() == 1) {
                    if (!canRun(recipe, book)) {
                        blocked.add(recipe.id());
                    }
                } else {
                    Set<String> categories = netCategories(book);
                    for (CraftStep part : parts) {
                        if (!categories.contains(part.typeId().toString())) {
                            blocked.add(CraftTree.blockKey(part));
                        }
                    }
                }
            }
        }
        return steps;
    }

    public static boolean quickOk(StackKey target, Map<StackKey, Long> stock, long millis) {
        return checkTimed(target, 1L, stock, BUDGET, MAX_CANDIDATES, millis).isOk();
    }

    public static Result review(StackKey target, long amount, Map<StackKey, Long> stock) {
        return reviewOf(check(target, amount, stock), stock);
    }

    public static Result reviewOf(Result result, Map<StackKey, Long> stock) {
        if (!result.isOk() || result.steps().isEmpty()) {
            return result;
        }

        Map<StackKey, Long> missing = verifyPlan(result.steps(), stock);
        return missing.isEmpty() ? result : new Result(false, missing, List.of(), false, false);
    }

    public static String encode(List<CraftStep> steps) {
        StringBuilder text = new StringBuilder(steps.size() * 80);
        for (CraftStep step : steps) {
            text.append(step.encode()).append('\n');
        }
        return text.toString();
    }

    private static void devSpin(int micros) {
        long until = System.nanoTime() + micros * 1000L;
        while (System.nanoTime() < until) {
            Thread.onSpinWait();
        }
    }

    private static Map<StackKey, Long> resolve(StackKey target, long amount, Sim sim, CraftingPlan plan,
                                               ItemGraph graph, RecipeBook book, Deque<StackKey> path,
                                               int[] budget, int maxCandidates) {
        if (amount <= 0L) {
            return Map.of();
        }

        if (devStepMicros > 0) {
            devSpin(devStepMicros);
        }

        if (budget[0]-- <= 0 || path.size() > MAX_DEPTH || stop(budget)) {
            budget[1] = 1;
            return one(target, amount);
        }

        long available = sim.stock.getOrDefault(target, 0L);
        long taken = Math.min(available, amount);
        if (taken > 0L) {
            if (StockFamilies.member(family, target)) {
                StockFamilies.take(sim.stock, family, target, taken);
            } else {
                sim.stock.put(target, available - taken);
            }
            sim.taken += taken;
            amount -= taken;
        }

        if (amount <= 0L) {
            return Map.of();
        }

        StackKey previousItem = lentItem;
        long previousLent = lent;
        lentItem = target;
        lent = taken;
        try {
            return resolveRest(target, amount, sim, plan, graph, book, path, budget, maxCandidates);
        } finally {
            lentItem = previousItem;
            lent = previousLent;
        }
    }

    private static Map<StackKey, Long> resolveRest(StackKey target, long amount, Sim sim, CraftingPlan plan,
                                                   ItemGraph graph, RecipeBook book, Deque<StackKey> path,
                                                   int[] budget, int maxCandidates) {
        if (path.contains(target)) {
            return one(target, amount, path);
        }

        if (sim.steps.size() > SEARCH_STEPS) {
            budget[1] = 1;
            return one(target, amount, path);
        }

        List<SccRecipe> candidates = candidatesFor(target, amount, plan, book, graph, sim.stock, maxCandidates, budget);
        if (candidates.isEmpty()) {
            return one(target, amount, path);
        }

        boolean keepOrigin = !path.isEmpty() && origin.getOrDefault(target, 0L) > 0L;
        boolean nested = !path.isEmpty();
        long takenBefore = sim.taken;
        int stepsBefore = sim.steps.size();
        path.push(target);
        try {
            Map<StackKey, Long> bestMissing = null;
            Sim bestSim = null;
            boolean bestUnpacked = false;
            if (candidates.size() == 1 && !keepOrigin) {
                Map<StackKey, Long> missing = attempt(candidates.get(0), target, amount, sim, plan, graph, book,
                        path, budget, maxCandidates);
                return nested && !missing.isEmpty() && sim.taken == takenBefore && sim.steps.size() == stepsBefore
                        ? one(target, amount, path) : missing;
            }

            boolean resumable = path.size() == 1 && checkDeadline != 0L;
            int startAt = resumable ? resumeAt(target, candidates.size()) : 0;
            int index = -1;
            for (SccRecipe candidate : candidates) {
                if (++index < startAt) {
                    continue;
                }

                if (stop(budget)) {
                    break;
                }

                int truncatedBefore = budget[1];
                Sim trial = sim.copy();
                Map<StackKey, Long> missing = attempt(candidate, target, amount, trial, plan, graph, book,
                        path, budget, maxCandidates);
                if (missing.isEmpty()) {
                    Sim earlier = splitEarlier(candidates, index, target, amount, sim, trial, stepsBefore,
                            plan, graph, book, path, budget, maxCandidates);
                    sim.adopt(earlier != null ? earlier : trial);
                    return Map.of();
                }

                if (resumable && budget[1] == truncatedBefore) {
                    noteResume(target, candidates.size(), index + 1);
                }

                StackKey unpacked = unpackDetour(candidate, graph, book) ? soleInput(candidate, graph) : null;
                boolean unpackedMissing = unpacked != null && missing.containsKey(unpacked);
                if (betterGap(missing, unpackedMissing, bestMissing, bestUnpacked, path)) {
                    bestMissing = missing;
                    bestSim = trial;
                    bestUnpacked = unpackedMissing;
                }

                if (budget[0] <= 0) {
                    break;
                }
            }

            if (keepOrigin) {
                return partly(candidates, target, amount, sim, plan, graph, book, path, budget, maxCandidates);
            }

            if (bestSim != null && nested && bestSim.taken == takenBefore && bestSim.steps.size() == stepsBefore) {
                return one(target, amount, path);
            }

            if (bestSim != null) {
                sim.adopt(bestSim);
            }
            return bestMissing == null ? one(target, amount, path) : bestMissing;
        } finally {
            path.pop();
        }
    }

    private static Map<StackKey, Long> partly(List<SccRecipe> candidates, StackKey target, long amount, Sim sim,
                                              CraftingPlan plan, ItemGraph graph, RecipeBook book,
                                              Deque<StackKey> path, int[] budget, int maxCandidates) {
        long done = 0L;
        Sim best = null;
        for (SccRecipe candidate : candidates) {
            long low = done;
            long high = amount - 1L;
            while (low < high && !stop(budget) && budget[0] > 0) {
                long middle = low + (high - low + 1L) / 2L;
                Sim trial = sim.copy();
                if (attempt(candidate, target, middle, trial, plan, graph, book, path, budget, maxCandidates).isEmpty()) {
                    low = middle;
                    best = trial;
                } else {
                    high = middle - 1L;
                }
            }

            done = low;
            if (stop(budget) || budget[0] <= 0) {
                break;
            }
        }

        if (best != null) {
            sim.adopt(best);
        }
        return one(target, amount - done, path);
    }

    private static boolean betterGap(Map<StackKey, Long> missing, boolean unpacked,
                                     @Nullable Map<StackKey, Long> best, boolean bestUnpacked,
                                     Deque<StackKey> path) {
        if (best == null) {
            return true;
        }

        boolean loops = loops(missing, path);
        boolean bestLoops = loops(best, path);
        if (loops != bestLoops) {
            return !loops;
        }
        return unpacked != bestUnpacked ? !unpacked : total(missing) < total(best);
    }

    private static boolean loops(Map<StackKey, Long> missing, Deque<StackKey> path) {
        for (StackKey key : missing.keySet()) {
            if (path.contains(key)) {
                return true;
            }
        }
        return false;
    }

    private static long toolsFor(@Nullable StackKey key, long amount, int count, Map<StackKey, Long> stock) {
        int durability = key == null ? 0 : key.display().getMaxDamage();
        if (durability <= 0) {
            return count;
        }

        long perTool = Math.max(1, durability);
        long owned = stock == null ? 0L : stock.getOrDefault(key, 0L);
        long points = toolPoints(key);
        if (points < 0L) {
            points = mul(owned, perTool);
        }

        if (points >= amount) {
            long needed = Math.max(1L, (amount + perTool - 1L) / perTool);
            return mul(Math.min(owned <= 0L ? needed : owned, needed), Math.max(1, count));
        }

        long missing = amount - points;
        long extra = (missing + perTool - 1L) / perTool;
        return mul(owned + extra, Math.max(1, count));
    }

    @Nullable
    private static StackKey keptVariant(ItemGraph.Child child, long crafts, long amount, ItemGraph graph,
                                        Map<StackKey, Long> stock) {
        if (stock == null || stock.isEmpty()) {
            return null;
        }

        List<StackKey> options = graph.optionsOf(child.key());
        if (options == null || options.isEmpty()) {
            options = List.of(child.item());
        }

        for (StackKey option : options) {
            if (stock.getOrDefault(option, 0L) >= amount) {
                return null;
            }
        }

        HashSet<StackKey> optionsSet = new HashSet<>(options);
        HashSet<Item> items = new HashSet<>();
        for (StackKey option : options) {
            items.add(option.item());
        }

        StackKey best = null;
        long bestPoints = Long.MIN_VALUE;
        for (Entry<StackKey, Long> entry : stock.entrySet()) {
            StackKey key = entry.getKey();
            if (key.plain() || !items.contains(key.item()) || entry.getValue() < amount) {
                continue;
            }
            if (!optionsSet.contains(key.withoutEnchantments()) && !optionsSet.contains(StackKey.of(key.item()))) {
                continue;
            }

            int durability = key.display().getMaxDamage();
            long points = durability <= 0 ? Long.MAX_VALUE : toolPoints(key);
            if (points < 0L || points >= crafts) {
                if (points < 0L) {
                    points = durability;
                }
                if (points > bestPoints) {
                    bestPoints = points;
                    best = key;
                }
            }
        }
        return best;
    }

    static boolean carriesData(SccRecipe recipe) {
        if (recipe == null || !isCrafting(recipe)) {
            return false;
        }

        try {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) {
                return false;
            }

            RecipeManager manager = level.getRecipeManager();
            if (manager != carriesOwner) {
                CARRIES.clear();
                ACCEPTS.clear();
                carriesOwner = manager;
            }

            Boolean cached = CARRIES.get(recipe.id());
            if (cached != null) {
                return cached;
            }

            boolean carries = false;
            ResourceLocation id = ResourceLocation.tryParse(recipe.id());
            if (id != null) {
                RecipeHolder<?> holder = level.getRecipeManager().byKey(id).orElse(null);
                if (holder != null) {
                    ResourceLocation serializer = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
                    carries = serializer != null && DATA_SERIALIZERS.contains(serializer.toString());
                }
            }

            CARRIES.put(recipe.id(), carries);
            return carries;
        } catch (Throwable error) {
            return false;
        }
    }

    @Nullable
    private static Loaded takeLoaded(SccRecipe recipe, ItemGraph.Child child, long amount, ItemGraph graph, Sim sim) {
        if (amount <= 0L || sim.stock.isEmpty()) {
            return null;
        }

        List<StackKey> options = child.key() == null ? List.of() : graph.optionsOf(child.key());
        if (options == null || options.isEmpty()) {
            options = List.of(child.item());
        }

        HashSet<Item> items = new HashSet<>();
        long available = 0L;
        for (StackKey option : options) {
            if (option != null && option.plain() && items.add(option.item())) {
                available += sim.stock.getOrDefault(option, 0L);
            }
        }

        if (items.isEmpty() || available >= amount) {
            return null;
        }

        StackKey best = null;
        long bestCount = 0L;
        for (Entry<StackKey, Long> entry : sim.stock.entrySet()) {
            StackKey key = entry.getKey();
            Long count = entry.getValue();
            if (!key.plain() && count != null && count >= amount && items.contains(key.item())
                    && (count <= bestCount || acceptsLoaded(recipe, key)) && count > bestCount) {
                bestCount = count;
                best = key;
            }
        }

        if (best == null) {
            return null;
        }

        sim.stock.put(best, bestCount - amount);
        sim.taken += amount;
        return new Loaded(best, amount);
    }

    private static boolean acceptsLoaded(SccRecipe recipe, StackKey key) {
        try {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) {
                return true;
            }

            if (level.getRecipeManager() != carriesOwner) {
                carriesData(recipe);
            }

            String cacheKey = recipe.id() + "|" + key.encode();
            Boolean cached = ACCEPTS.get(cacheKey);
            if (cached != null) {
                return cached;
            }

            boolean accepts = true;
            ResourceLocation id = ResourceLocation.tryParse(recipe.id());
            RecipeHolder<?> holder = id == null ? null : level.getRecipeManager().byKey(id).orElse(null);
            if (holder != null && holder.value() instanceof CraftingRecipe) {
                @SuppressWarnings("unchecked")
                RecipeHolder<CraftingRecipe> crafting = (RecipeHolder<CraftingRecipe>) holder;
                accepts = CraftOrders.acceptsVariant(level, crafting, key);
            }

            if (ACCEPTS.size() > 4096) {
                ACCEPTS.clear();
            }
            ACCEPTS.put(cacheKey, accepts);
            return accepts;
        } catch (Throwable error) {
            return true;
        }
    }

    private static long toolPoints(StackKey key) {
        // The Fabric terminal snapshot carries no remaining tool uses; -1 is the
        // original's "unknown" answer when no terminal block entity was known.
        return -1L;
    }

    private static long ingredientLimit() {
        return Math.max(MAX_INGREDIENT, mul(Math.max(1L, orderAmount), 64L));
    }

    private static boolean stockCovers(ItemGraph.Child child, long amount, ItemGraph graph, Map<StackKey, Long> stock) {
        if (stock.getOrDefault(child.item(), 0L) >= amount) {
            return true;
        }
        for (StackKey option : graph.optionsOf(child.key())) {
            if (stock.getOrDefault(option, 0L) >= amount) {
                return true;
            }
        }
        return false;
    }

    static List<CraftStep> targetLast(List<CraftStep> steps, StackKey target) {
        int produced = 0;
        for (CraftStep step : steps) {
            if (target.equals(step.output())) {
                produced++;
            }
            for (CraftStep.Ing input : step.inputs()) {
                if (target.equals(input.item())) {
                    return steps;
                }
            }
        }

        if (produced < 2) {
            return steps;
        }

        ArrayList<CraftStep> others = new ArrayList<>(steps.size());
        ArrayList<CraftStep> targets = new ArrayList<>(produced);
        for (CraftStep step : steps) {
            (target.equals(step.output()) ? targets : others).add(step);
        }
        others.addAll(targets);
        return others;
    }

    private static long subCost(Sim sim, int from, StackKey target) {
        long cost = 0L;
        for (int index = Math.max(0, from); index < sim.steps.size(); index++) {
            CraftStep step = sim.steps.get(index);
            if (!target.equals(step.output())) {
                cost = Math.min(2305843009213693951L, cost + Math.max(1L, step.crafts()));
            }
        }
        return cost;
    }

    private static long stockRuns(SccRecipe recipe, Sim sim, ItemGraph graph, RecipeBook book) {
        List<ItemGraph.Child> children = graph.childrenOf(recipe);
        if (children.isEmpty()) {
            return 0L;
        }

        long runs = Long.MAX_VALUE;
        HashMap<StackKey, Long> chemicalRuns = new HashMap<>();
        for (RecipeBook.ChemicalInput input : book.chemicalInputsOf(recipe.id())) {
            long available = bufferFor(recipe, book, input.chemical()) - sim.chemUsed.getOrDefault(input.chemical(), 0L);
            long possible = Math.max(0L, available) / Math.max(1L, input.mbPerRun());
            if (input.items().isEmpty()) {
                runs = Math.min(runs, possible);
            } else {
                for (StackKey item : input.items()) {
                    chemicalRuns.merge(item, possible, Math::max);
                }
            }
        }

        for (ItemGraph.Child child : children) {
            long perRun = Math.max(1, child.count());
            long available = sim.stock.getOrDefault(child.item(), 0L);
            for (StackKey option : graph.optionsOf(child.key())) {
                available = Math.max(available, sim.stock.getOrDefault(option, 0L));
            }

            if (!child.consumed()) {
                if (available < perRun) {
                    return 0L;
                }
            } else {
                long possible = available / perRun;
                Long chemical = chemicalRuns.get(child.item());
                if (chemical != null) {
                    possible = Math.max(possible, chemical);
                }
                runs = Math.min(runs, possible);
                if (runs <= 0L) {
                    return 0L;
                }
            }
        }

        boolean substance = recipe.hasRequiredSubstance();
        for (SccRecipe.Fluid fluid : recipe.fluids()) {
            if (!fluid.optional() || !substance) {
                String id = fluidFor(fluid);
                long available = netFluids.getOrDefault(id, 0L) - sim.fluidUsed.getOrDefault(id, 0L);
                runs = Math.min(runs, Math.max(0L, available) / Math.max(1, fluid.amount()));
            }
        }

        return runs == Long.MAX_VALUE ? 0L : runs;
    }

    @Nullable
    private static Sim splitEarlier(List<SccRecipe> candidates, int index, StackKey target, long amount, Sim sim,
                                    Sim trial, int stepsBefore, CraftingPlan plan, ItemGraph graph, RecipeBook book,
                                    Deque<StackKey> path, int[] budget, int maxCandidates) {
        if (candidates.size() < 2 || amount < 2L || splitTries <= 0) {
            return null;
        }

        SccRecipe chosen = candidates.get(index);
        if (chosen.chancy() || selfInput(chosen) > 0 || selfTool(chosen) > 0) {
            return null;
        }

        if (colorChange(chosen)) {
            return null;
        }

        long before = subCost(trial, stepsBefore, target);
        if (before <= 0L) {
            return null;
        }

        boolean ranked = netRules.hasOrder(target);
        int chosenRank = ranked ? netRules.categoryRank(target, chosen.typeId().toString()) : 0;
        Sim best = null;
        long left = amount;
        int used = 0;
        for (int other = 0; other < candidates.size() && used < MAX_SPLIT_RECIPES && left > 0L; other++) {
            if (other == index) {
                continue;
            }

            SccRecipe alternative = candidates.get(other);
            if (alternative.chancy() || selfInput(alternative) > 0 || selfTool(alternative) > 0
                    || CraftStep.isExternal(alternative.typeId())
                    || ranked && netRules.categoryRank(target, alternative.typeId().toString()) > chosenRank) {
                continue;
            }

            if (stop(budget) || budget[0] <= 0 || splitTries <= 0) {
                return null;
            }

            Sim source = best == null ? sim : best;
            long runs = stockRuns(alternative, source, graph, book);
            if (runs <= 0L) {
                continue;
            }

            long take = Math.min(left, mul(runs, Math.max(1, alternative.outputCount())));
            splitTries--;
            Sim copy = source.copy();
            if (attempt(alternative, target, take, copy, plan, graph, book, path, budget, maxCandidates).isEmpty()) {
                best = copy;
                left -= take;
                used++;
            }
        }

        if (best == null) {
            return null;
        }

        if (left > 0L) {
            if (stop(budget) || budget[0] <= 0) {
                return null;
            }
            splitTries--;
            if (!attempt(chosen, target, left, best, plan, graph, book, path, budget, maxCandidates).isEmpty()) {
                return null;
            }
        }

        long after = subCost(best, stepsBefore, target);
        if (after >= before) {
            return null;
        }

        SccLog.debug("plan", "split " + amount + "x " + target.encode() + " over " + (used + (left > 0L ? 1 : 0))
                + " recipes (made below: " + before + " -> " + after + " runs)");
        return best;
    }

    private static long partialChemRuns(SccRecipe recipe, long amount, Sim sim, RecipeBook book) {
        if (recipe.chancy() || selfInput(recipe) > 0) {
            return 0L;
        }

        List<RecipeBook.ChemicalInput> inputs = book.chemicalInputsOf(recipe.id());
        if (inputs.isEmpty()) {
            return 0L;
        }

        long needed = recipe.runsFor(amount);
        if (needed < 2L) {
            return 0L;
        }

        long runs = Long.MAX_VALUE;
        for (RecipeBook.ChemicalInput input : inputs) {
            long available = bufferFor(recipe, book, input.chemical()) - sim.chemUsed.getOrDefault(input.chemical(), 0L);
            long possible = Math.max(0L, available) / Math.max(1L, input.mbPerRun());
            if (possible < needed) {
                if (input.items().isEmpty() || possible <= 0L) {
                    return 0L;
                }
                runs = Math.min(runs, possible);
            }
        }
        return runs == Long.MAX_VALUE ? 0L : runs;
    }

    private static Map<StackKey, Long> chemicalSplit(SccRecipe recipe, StackKey target, long amount, long storedRuns,
                                                     Sim sim, CraftingPlan plan, ItemGraph graph, RecipeBook book,
                                                     Deque<StackKey> path, int[] budget, int maxCandidates) {
        int stepsBefore = sim.steps.size();
        Sim first = sim.copy();
        Map<StackKey, Long> firstMissing = attemptOnce(recipe, target, amount, first, plan, graph, book,
                path, budget, maxCandidates);
        long firstCost = subCost(first, stepsBefore, target);
        if (firstMissing.isEmpty() && firstCost == 0L || budget[0] <= 0 || stop(budget)) {
            sim.adopt(first);
            return firstMissing;
        }

        long fromChemical = Math.min(amount - 1L, mul(storedRuns, Math.max(1, recipe.outputCount())));
        if (fromChemical > 0L) {
            Sim second = sim.copy();
            if (attemptOnce(recipe, target, fromChemical, second, plan, graph, book, path, budget, maxCandidates).isEmpty()) {
                Map<StackKey, Long> restMissing = attemptOnce(recipe, target, amount - fromChemical, second,
                        plan, graph, book, path, budget, maxCandidates);
                if (restMissing.isEmpty() && (firstMissing.isEmpty() || subCost(second, stepsBefore, target) < firstCost)) {
                    SccLog.debug("plan", "chemical split " + amount + "x " + target.encode() + ": " + fromChemical
                            + " from the stored chemical, " + (amount - fromChemical) + " with items");
                    sim.adopt(second);
                    return Map.of();
                }

                if (!restMissing.isEmpty() && !firstMissing.isEmpty() && total(restMissing) < total(firstMissing)) {
                    sim.adopt(second);
                    return restMissing;
                }
            }
        }

        sim.adopt(first);
        return firstMissing;
    }

    private static Map<StackKey, Long> attempt(SccRecipe recipe, StackKey target, long amount, Sim sim,
                                               CraftingPlan plan, ItemGraph graph, RecipeBook book,
                                               Deque<StackKey> path, int[] budget, int maxCandidates) {
        long chemicalRuns = partialChemRuns(recipe, amount, sim, book);
        if (chemicalRuns > 0L) {
            return chemicalSplit(recipe, target, amount, chemicalRuns, sim, plan, graph, book, path, budget, maxCandidates);
        }

        if (!recipe.chancy() && carriesData(recipe) && hasLoaded(recipe, graph, sim.stock)) {
            return loadedPortions(recipe, target, amount, sim, plan, graph, book, path, budget, maxCandidates);
        }

        if (!reuse || recipe.chancy() || !isCrafting(recipe)) {
            return attemptOnce(recipe, target, amount, sim, plan, graph, book, path, budget, maxCandidates);
        }

        long runs = recipe.runsFor(amount);
        List<Container> containers = runs < 2L ? List.of() : containersOf(recipe, graph);
        if (containers.isEmpty() || !itemRemainders(recipe)) {
            return attemptOnce(recipe, target, amount, sim, plan, graph, book, path, budget, maxCandidates);
        }

        int stepsBefore = sim.steps.size();
        Sim trial = sim.copy();
        Map<StackKey, Long> missing = attemptOnce(recipe, target, amount, trial, plan, graph, book,
                path, budget, maxCandidates);
        Map<StackKey, Long> made = containersMade(trial, stepsBefore, containers);
        if (missing.isEmpty() && made.isEmpty() || budget[0] <= 0 || stop(budget)) {
            sim.adopt(trial);
            return missing;
        }

        LinkedHashMap<StackKey, Long> needed = new LinkedHashMap<>();
        for (Container container : containers) {
            long required = mul(runs, container.perRun()) - available(container, sim.stock);
            if (required > 0L) {
                needed.merge(container.empty(), required, Long::sum);
            }
        }

        Sim portioned = sim.copy();
        int outputCount = Math.max(1, recipe.outputCount());
        long chunk = Math.max(1L, Math.ceilDiv(runs, MAX_PORTIONS));
        long left = runs;
        long covered = 0L;
        boolean complete = true;
        while (left > 0L) {
            long batch = Math.min(left, Math.max(chunk, runsFromContainers(containers, portioned.stock)));
            long batchAmount = batch == left ? amount - covered : mul(batch, outputCount);
            if (batchAmount <= 0L) {
                break;
            }

            Map<StackKey, Long> batchMissing = attemptOnce(recipe, target, batchAmount, portioned, plan, graph,
                    book, path, budget, maxCandidates);
            if (!batchMissing.isEmpty() || portioned.steps.size() > SEARCH_STEPS) {
                complete = false;
                break;
            }

            covered += batchAmount;
            left -= batch;
        }

        if (complete) {
            Map<StackKey, Long> madeLater = containersMade(portioned, stepsBefore, containers);
            Map<StackKey, Long> expected = missing.isEmpty() ? made : needed;
            LinkedHashMap<StackKey, Long> saved = new LinkedHashMap<>(portioned.saved);
            for (Entry<StackKey, Long> entry : expected.entrySet()) {
                long extra = entry.getValue() - madeLater.getOrDefault(entry.getKey(), 0L);
                if (extra > 0L) {
                    saved.merge(entry.getKey(), extra, Long::sum);
                }
            }

            if (!missing.isEmpty() || !saved.equals(portioned.saved)) {
                portioned.saved = saved;
                sim.adopt(portioned);
                return Map.of();
            }
        }

        sim.adopt(trial);
        return missing;
    }

    private static boolean hasLoaded(SccRecipe recipe, ItemGraph graph, Map<StackKey, Long> stock) {
        HashSet<Item> consumedItems = null;
        for (ItemGraph.Child child : graph.childrenOf(recipe)) {
            if (child.consumed()) {
                if (consumedItems == null) {
                    consumedItems = new HashSet<>();
                }
                consumedItems.add(child.item().item());
            }
        }

        if (consumedItems == null) {
            return false;
        }

        for (Entry<StackKey, Long> entry : stock.entrySet()) {
            if (!entry.getKey().plain() && entry.getValue() != null && entry.getValue() > 0L
                    && consumedItems.contains(entry.getKey().item())) {
                return true;
            }
        }
        return false;
    }

    private static Map<StackKey, Long> loadedPortions(SccRecipe recipe, StackKey target, long amount, Sim sim,
                                                      CraftingPlan plan, ItemGraph graph, RecipeBook book,
                                                      Deque<StackKey> path, int[] budget, int maxCandidates) {
        Sim first = sim.copy();
        Map<StackKey, Long> firstMissing = attemptOnce(recipe, target, amount, first, plan, graph, book,
                path, budget, maxCandidates);
        long runs = recipe.runsFor(amount);
        if (firstMissing.isEmpty() || runs < 2L || budget[0] <= 0 || stop(budget)) {
            sim.adopt(first);
            return firstMissing;
        }

        Sim portioned = sim.copy();
        int outputCount = Math.max(1, recipe.outputCount());
        long chunk = Math.max(1L, Math.ceilDiv(runs, MAX_PORTIONS));
        long left = runs;
        long covered = 0L;
        while (left > 0L) {
            long batch = Math.min(left, chunk);
            long batchAmount = batch == left ? amount - covered : mul(batch, outputCount);
            if (batchAmount <= 0L) {
                break;
            }

            Map<StackKey, Long> batchMissing = attemptOnce(recipe, target, batchAmount, portioned, plan, graph,
                    book, path, budget, maxCandidates);
            if (!batchMissing.isEmpty() || portioned.steps.size() > SEARCH_STEPS) {
                sim.adopt(first);
                return firstMissing;
            }

            covered += batchAmount;
            left -= batch;
        }

        sim.adopt(portioned);
        return Map.of();
    }

    private static int selfInput(SccRecipe recipe) {
        int count = 0;
        for (SccRecipe.Input input : recipe.inputs()) {
            if (!input.consumed() || input.options().isEmpty()) {
                continue;
            }

            boolean allSelf = true;
            for (StackKey option : input.options()) {
                if (!option.equals(recipe.output())) {
                    allSelf = false;
                    break;
                }
            }
            if (allSelf) {
                count += Math.max(1, input.count());
            }
        }
        return count;
    }

    private static int selfTool(SccRecipe recipe) {
        int count = 0;
        for (SccRecipe.Input input : recipe.inputs()) {
            if (input.consumed() || input.options().isEmpty()) {
                continue;
            }

            boolean allSelf = true;
            for (StackKey option : input.options()) {
                if (!option.equals(recipe.output())) {
                    allSelf = false;
                    break;
                }
            }
            if (allSelf) {
                count = Math.max(count, Math.max(1, input.count()));
            }
        }
        return count;
    }

    private static Map<StackKey, Long> attemptOnce(SccRecipe recipe, StackKey target, long amount, Sim sim,
                                                   CraftingPlan plan, ItemGraph graph, RecipeBook book,
                                                   Deque<StackKey> path, int[] budget, int maxCandidates) {
        int outputCount = Math.max(1, recipe.outputCount());
        long runs = recipe.runsFor(amount);
        LinkedHashMap<StackKey, Long> missing = new LinkedHashMap<>();
        ArrayList<CraftStep.Ing> inputs = new ArrayList<>();
        int selfInputs = selfInput(recipe);
        long perRunOutput = outputCount;
        if (selfInputs > 0 && target.equals(recipe.output())) {
            perRunOutput = outputCount - selfInputs;
            if (perRunOutput <= 0L) {
                return one(target, amount, path);
            }

            runs = SccRecipe.runsFor(amount, (int) perRunOutput, recipe.chance());
            long available = sim.stock.getOrDefault(target, 0L)
                    + (target.equals(lentItem) ? lent : 0L)
                    + (target.equals(seedItem) ? seed : 0L);
            if (available < selfInputs) {
                if (!NEEDS.containsKey(target) && NEEDS.size() < 16) {
                    NEEDS.put(target, SEED + (selfInputs - available));
                }
                return one(target, amount, path);
            }
            inputs.add(new CraftStep.Ing(target, selfInputs, true));
        }

        int selfTools = selfTool(recipe);
        if (selfTools > 0 && target.equals(recipe.output())) {
            long available = sim.stock.getOrDefault(target, 0L)
                    + (target.equals(lentItem) ? lent : 0L)
                    + (target.equals(seedItem) ? seed : 0L);
            if (available < selfTools) {
                if (!NEEDS.containsKey(target) && NEEDS.size() < 16) {
                    NEEDS.put(target, SEED + (selfTools - available));
                }
                return one(target, amount, path);
            }
            inputs.add(new CraftStep.Ing(target, selfTools, false));
        }

        List<ItemGraph.Child> children = graph.childrenOf(recipe);
        if (CraftStep.isExternal(recipe.typeId())) {
            sim.steps.add(new CraftStep(recipe.id(), recipe.typeId(), recipe.output(), 1, amount, List.of()));
            return missing;
        }

        if (children.isEmpty() && !book.noItemInputs(recipe)) {
            return one(target, amount, path);
        }

        if (recipe.fluidOnly() && fluidsOf(recipe).isEmpty()) {
            return one(target, amount, path);
        }

        Set<StackKey> chemicalItems = Set.of();
        List<CraftStep.Chem> chemicals = List.of();
        Map<String, Long> heldChemicals = null;
        for (RecipeBook.ChemicalInput chemical : book.chemicalInputsOf(recipe.id())) {
            long needed = mul(runs, chemical.mbPerRun());
            long available = bufferFor(recipe, book, chemical.chemical()) - sim.chemUsed.getOrDefault(chemical.chemical(), 0L);
            if (available < needed) {
                if (!chemical.items().isEmpty()) {
                    if (!anyInStock(chemical.items(), sim)) {
                        StackKey chemicalKey = SubstanceItem.chemicalKey(chemical.chemical());
                        if (chemicalKey != null && !book.recipesFor(chemicalKey).isEmpty() && !path.contains(chemicalKey)) {
                            long gap = needed - Math.max(0L, available);
                            Sim trial = sim.copy();
                            trial.chemUsed.merge(chemical.chemical(), Math.max(0L, available), Long::sum);
                            Map<StackKey, Long> resolved = resolve(chemicalKey, gap, trial, plan, graph, book,
                                    path, budget, maxCandidates);
                            if (resolved.isEmpty()) {
                                trial.chemUsed.merge(chemical.chemical(), -Math.max(0L, available), Long::sum);
                                sim.adopt(trial);
                                heldChemicals = hold(sim.chemUsed, heldChemicals, chemical.chemical(), Math.max(0L, available));
                                sim.chemUsed.merge(chemical.chemical(), -gap, Long::sum);
                                heldChemicals = hold(sim.chemUsed, heldChemicals, chemical.chemical(), gap);
                                if (chemicalItems.isEmpty()) {
                                    chemicalItems = new HashSet<>();
                                }
                                chemicalItems.addAll(chemical.items());
                                if (chemicals.isEmpty()) {
                                    chemicals = new ArrayList<>(1);
                                }
                                chemicals.add(new CraftStep.Chem(chemical.chemical(), chemical.mbPerRun()));
                            }
                        }
                    }
                    continue;
                }

                long gap = needed - Math.max(0L, available);
                StackKey chemicalKey = SubstanceItem.chemicalKey(chemical.chemical());
                if (chemicalKey == null) {
                    release(sim.chemUsed, heldChemicals);
                    return one(target, amount, path);
                }

                if (book.recipesFor(chemicalKey).isEmpty()) {
                    missing.merge(chemicalKey, gap, Long::sum);
                    continue;
                }

                heldChemicals = hold(sim.chemUsed, heldChemicals, chemical.chemical(), Math.max(0L, available));
                Map<StackKey, Long> resolved = resolve(chemicalKey, gap, sim, plan, graph, book,
                        path, budget, maxCandidates);
                if (!resolved.isEmpty()) {
                    resolved.forEach((item, count) -> missing.merge(item, count, Long::sum));
                    continue;
                }

                sim.chemUsed.merge(chemical.chemical(), -gap, Long::sum);
                heldChemicals = hold(sim.chemUsed, heldChemicals, chemical.chemical(), gap);
            } else {
                heldChemicals = hold(sim.chemUsed, heldChemicals, chemical.chemical(), needed);
            }

            if (chemicalItems.isEmpty()) {
                chemicalItems = new HashSet<>();
            }
            chemicalItems.addAll(chemical.items());
            if (chemicals.isEmpty()) {
                chemicals = new ArrayList<>(1);
            }
            chemicals.add(new CraftStep.Chem(chemical.chemical(), chemical.mbPerRun()));
        }

        StackKey materialHint = MATERIAL_HINT.get();
        StackKey material = materialResult(recipe) == null ? materialHint : materialHint(recipe, children, graph, materialHint);
        for (ItemGraph.Child child : children) {
            if (child.consumed() && chemicalItems.contains(child.item())) {
                continue;
            }

            long needed = child.consumed()
                    ? mul(runs, child.count())
                    : toolsFor(child.item(), runs, child.count(), sim.stock);
            if (child.consumed() && carriesData(recipe)) {
                Loaded loaded = takeLoaded(recipe, child, needed, graph, sim);
                if (loaded != null) {
                    needed -= loaded.taken();
                    if (needed <= 0L) {
                        inputs.add(new CraftStep.Ing(loaded.first(), Math.max(1, child.count()), true));
                        continue;
                    }
                }
            }

            if (needed > ingredientLimit() && !stockCovers(child, needed, graph, sim.stock)) {
                missing.merge(child.item(), needed, Long::sum);
                inputs.add(new CraftStep.Ing(child.item(), Math.max(1, child.count()), child.consumed()));
            } else if (budget[0] > 0 && !stop(budget)) {
                if (child.consumed() && child.item().equals(target) && tryTakeSeed(target, needed)) {
                    inputs.add(new CraftStep.Ing(target, Math.max(1, child.count()), true));
                    continue;
                }

                StackKey picked = null;
                Map<StackKey, Long> pickedMissing = null;
                Sim pickedSim = null;
                StackKey held = heldTool(child, graph);
                if (held != null) {
                    inputs.add(new CraftStep.Ing(held, Math.max(1, child.count()), false));
                    continue;
                }

                List<StackKey> order = optionOrder(child, needed, graph, book, sim.stock, materialResult(recipe));
                if (!child.consumed()) {
                    StackKey kept = keptVariant(child, runs, needed, graph, sim.stock);
                    if (kept != null) {
                        order = List.of(kept);
                    }
                }

                if (order.size() == 1) {
                    picked = order.get(0);
                    MATERIAL_HINT.set(material);
                    try {
                        pickedMissing = resolve(picked, needed, sim, plan, graph, book, path, budget, maxCandidates);
                    } finally {
                        MATERIAL_HINT.set(materialHint);
                    }
                    order = List.of();
                }

                Iterator<StackKey> iterator = order.iterator();
                while (true) {
                    boolean keepTrying = false;
                    if (iterator.hasNext() && !stop(budget)) {
                        StackKey option = iterator.next();
                        Sim trial = sim.copy();
                        MATERIAL_HINT.set(material);
                        Map<StackKey, Long> optionMissing;
                        try {
                            optionMissing = resolve(option, needed, trial, plan, graph, book, path, budget, maxCandidates);
                        } finally {
                            MATERIAL_HINT.set(materialHint);
                        }

                        if (optionMissing.isEmpty()) {
                            sim.adopt(trial);
                            picked = option;
                            pickedMissing = Map.of();
                            pickedSim = null;
                        } else {
                            if (betterGap(optionMissing, false, pickedMissing, false, path)) {
                                pickedMissing = optionMissing;
                                picked = option;
                                pickedSim = trial;
                            }

                            keepTrying = budget[0] > 0;
                        }
                    }

                    if (keepTrying) {
                        continue;
                    }

                    if (picked == null) {
                        picked = child.item();
                        pickedMissing = one(picked, needed, path);
                    } else if (pickedSim != null && !pickedMissing.isEmpty()) {
                        sim.adopt(pickedSim);
                    }

                    StackKey finalPicked = picked;
                    pickedMissing.forEach((item, count) -> missing.merge(item, count, Long::sum));
                    if (!child.consumed()) {
                        putBack(sim, finalPicked, child.count());
                    }
                    inputs.add(new CraftStep.Ing(finalPicked, Math.max(1, child.count()), child.consumed()));
                    break;
                }
            } else {
                missing.merge(child.item(), needed, Long::sum);
                inputs.add(new CraftStep.Ing(child.item(), Math.max(1, child.count()), child.consumed()));
            }
        }

        if (missing.isEmpty() && !fluidsAvailable(recipe, runs, sim.fluidUsed)) {
            Map<StackKey, Long> fluidMissing = craftFluids(recipe, runs, sim, plan, graph, book, path, budget, maxCandidates);
            if (fluidMissing == null) {
                Map<StackKey, Long> gaps = fluidGaps(recipe, runs, sim.fluidUsed);
                if (gaps.isEmpty()) {
                    missing.put(recipe.output(), amount);
                } else {
                    gaps.forEach((item, count) -> missing.merge(item, count, Long::sum));
                }
            } else {
                fluidMissing.forEach((item, count) -> missing.merge(item, count, Long::sum));
            }
        }

        release(sim.chemUsed, heldChemicals);
        if (missing.isEmpty()) {
            for (CraftStep.Chem chemical : chemicals) {
                sim.chemUsed.merge(chemical.id(), mul(runs, chemical.mbPerRun()), Long::sum);
            }

            useFluids(recipe, runs, sim.fluidUsed);
            if (!inputs.isEmpty() || recipe.fluidOnly() || !chemicals.isEmpty()
                    || CraftStep.isExternal(recipe.typeId())) {
                List<CraftStep.Ing> returns = reuse ? returnsOf(recipe, inputs) : List.of();
                String machine = machineFor(recipe, book);
                CraftStep step = new CraftStep(recipe.id(), recipe.typeId(), recipe.output(), outputCount, runs,
                        inputs, machine, fluidsOf(recipe), chemicals, recipe.chance(),
                        recipe.chancy() ? amount : 0L, returns,
                        !machine.isEmpty() && machine.equals(pinnedMachine(recipe.typeId().toString(), book)));
                if (!step.pinned() && !machine.isEmpty()) {
                    step = step.withOthers(otherMachines(recipe, machine, book));
                }

                if (assemblyLine(recipe)) {
                    sim.steps.addAll(assemblySteps(recipe, step, book));
                } else {
                    sim.steps.add(step);
                }

                for (CraftStep.Ing returned : returns) {
                    putBack(sim, returned.item(), mul(runs, returned.count()));
                }
            }

            long produced = recipe.chancy() ? amount : mul(runs, perRunOutput);
            if (produced > amount) {
                putBack(sim, target, produced - amount);
            }
        }

        return missing;
    }

    private static void putBack(Sim sim, StackKey key, long amount) {
        if (amount <= 0L) {
            return;
        }

        if (StockFamilies.member(family, key)) {
            StockFamilies.add(sim.stock, family, key, amount);
        } else {
            sim.stock.merge(key, amount, Long::sum);
        }
    }

    public static <T> T withRoutes(@Nullable String text, List<String> notes, Supplier<T> action) {
        if (text == null || text.isBlank()) {
            return action.get();
        }

        RecipeBook book = AnalysisManager.get().book();
        Map<StackKey, SccRecipe> routes = book == null ? Map.of() : parseRoutes(text, book);
        if (routes.isEmpty()) {
            return action.get();
        }

        Map<StackKey, SccRecipe> previousRoutes = ROUTE_WISH.get();
        List<String> previousNotes = ROUTE_NOTES.get();
        ROUTE_WISH.set(routes);
        ROUTE_NOTES.set(notes);
        invalidate();
        try {
            return action.get();
        } finally {
            ROUTE_WISH.set(previousRoutes);
            ROUTE_NOTES.set(previousNotes);
            invalidate();
        }
    }

    private static Map<StackKey, SccRecipe> parseRoutes(String text, RecipeBook book) {
        LinkedHashMap<StackKey, SccRecipe> routes = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            String[] fields = line.split("\t");
            try {
                if (fields.length >= 3 && fields[0].equals("R")) {
                    StackKey output = StackKey.decode(fields[1]);
                    if (output != null) {
                        SccRecipe recipe = recipeById(fields[2], output, book);
                        if (recipe != null) {
                            routes.put(output, recipe);
                        }
                    }
                } else if (fields.length >= 5 && fields[0].equals("O")) {
                    ResourceLocation category = ResourceLocation.tryParse(fields[2]);
                    StackKey output = StackKey.decode(fields[3]);
                    if (category != null && output != null && LogicPlan.isOwnRecipeId(fields[1])
                            && LogicPlan.ownCategoryAllowed(category)) {
                        int count = Math.max(1, Integer.parseInt(fields[4]));
                        ArrayList<SccRecipe.Input> inputs = new ArrayList<>();
                        for (int index = 5; index + 1 < fields.length; index += 2) {
                            StackKey input = StackKey.decode(fields[index]);
                            if (input != null) {
                                inputs.add(new SccRecipe.Input(List.of(input),
                                        Math.max(1, Integer.parseInt(fields[index + 1])), true));
                            }
                        }

                        if (!inputs.isEmpty()) {
                            routes.put(output, new SccRecipe(fields[1], category, "Logic route", output, count, inputs));
                        }
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        return routes;
    }

    @Nullable
    private static SccRecipe routed(StackKey key) {
        Map<StackKey, SccRecipe> routes = ROUTE_WISH.get();
        return routes.isEmpty() ? null : routes.get(key);
    }

    public static <T> T withReuse(boolean enabled, Supplier<T> action) {
        Boolean previous = REUSE_WISH.get();
        REUSE_WISH.set(enabled);
        try {
            return action.get();
        } finally {
            REUSE_WISH.set(previous);
        }
    }

    private static List<Container> containersOf(SccRecipe recipe, ItemGraph graph) {
        List<Container> cached = CONTAINERS.get(recipe);
        if (cached != null) {
            return cached;
        }

        LinkedHashMap<StackKey, Container> containers = new LinkedHashMap<>();
        for (ItemGraph.Child child : graph.childrenOf(recipe)) {
            if (!child.consumed()) {
                continue;
            }

            List<StackKey> options = graph.optionsOf(child.key());
            if (options == null || options.isEmpty()) {
                options = List.of(child.item());
            }

            StackKey empty = null;
            ArrayList<StackKey> filled = new ArrayList<>(1);
            for (StackKey option : options) {
                StackKey container = containerOf(option);
                if (container != null && (empty == null || empty.equals(container))) {
                    empty = container;
                    filled.add(option);
                }
            }

            if (empty == null) {
                continue;
            }

            int perRun = Math.max(1, child.count());
            Container existing = containers.get(empty);
            if (existing != null) {
                ArrayList<StackKey> merged = new ArrayList<>(existing.filled());
                for (StackKey option : filled) {
                    if (!merged.contains(option)) {
                        merged.add(option);
                    }
                }
                containers.put(empty, new Container(empty, List.copyOf(merged), existing.perRun() + perRun));
            } else {
                containers.put(empty, new Container(empty, List.copyOf(filled), perRun));
            }
        }

        List<Container> result = containers.isEmpty() ? List.of() : List.copyOf(containers.values());
        if (CONTAINERS.size() > 20000) {
            CONTAINERS.clear();
        }
        CONTAINERS.put(recipe, result);
        return result;
    }

    @Nullable
    private static StackKey containerOf(StackKey key) {
        Optional<StackKey> cached = CONTAINER_OF.get(key);
        if (cached == null) {
            StackKey container = null;
            try {
                ItemStack returned = RecipeUtil.containerReturn(key.display());
                if (!returned.isEmpty()) {
                    container = StackKey.of(returned.copyWithCount(1));
                }
            } catch (Throwable ignored) {
            }

            cached = Optional.ofNullable(container);
            if (CONTAINER_OF.size() > 20000) {
                CONTAINER_OF.clear();
            }
            CONTAINER_OF.put(key, cached);
        }
        return cached.orElse(null);
    }

    private static boolean itemRemainders(SccRecipe recipe) {
        return itemRemainders(recipe.id());
    }

    private static boolean itemRemainders(String recipeId) {
        Boolean cached = ITEM_REMAINDERS.get(recipeId);
        if (cached != null) {
            return cached;
        }

        boolean remainders = true;
        try {
            ClientLevel level = Minecraft.getInstance().level;
            ResourceLocation id = ResourceLocation.tryParse(recipeId);
            if (level != null && id != null) {
                Optional<RecipeHolder<?>> holder = level.getRecipeManager().byKey(id);
                if (holder.isPresent()) {
                    remainders = !RecipeUtil.ownRemainders(holder.get().value());
                }
            }
        } catch (Throwable error) {
            remainders = false;
        }

        if (ITEM_REMAINDERS.size() > 20000) {
            ITEM_REMAINDERS.clear();
        }
        ITEM_REMAINDERS.put(recipeId, remainders);
        return remainders;
    }

    private static List<CraftStep.Ing> returnsOf(SccRecipe recipe, List<CraftStep.Ing> inputs) {
        if (!isCrafting(recipe) || recipe.chancy() || !itemRemainders(recipe)) {
            return List.of();
        }

        LinkedHashMap<StackKey, Integer> returned = null;
        for (CraftStep.Ing input : inputs) {
            if (!input.consumed()) {
                continue;
            }

            StackKey container = containerOf(input.item());
            if (container != null) {
                if (returned == null) {
                    returned = new LinkedHashMap<>(2);
                }
                returned.merge(container, Math.max(1, input.count()), Integer::sum);
            }
        }

        if (returned == null) {
            return List.of();
        }

        ArrayList<CraftStep.Ing> result = new ArrayList<>(returned.size());
        returned.forEach((item, count) -> result.add(new CraftStep.Ing(item, count, true)));
        return result;
    }

    private static Map<StackKey, Long> containersMade(Sim sim, int from, List<Container> containers) {
        Map<StackKey, Long> made = Map.of();
        for (int index = from; index < sim.steps.size(); index++) {
            CraftStep step = sim.steps.get(index);
            for (Container container : containers) {
                if (container.empty().equals(step.output())) {
                    if (made.isEmpty()) {
                        made = new LinkedHashMap<>();
                    }
                    made.merge(container.empty(), step.promised(), Long::sum);
                }
            }
        }
        return made;
    }

    private static long available(Container container, Map<StackKey, Long> stock) {
        long total = stock.getOrDefault(container.empty(), 0L);
        for (StackKey filled : container.filled()) {
            total += stock.getOrDefault(filled, 0L);
        }
        return total;
    }

    private static long runsFromContainers(List<Container> containers, Map<StackKey, Long> stock) {
        long runs = Long.MAX_VALUE;
        for (Container container : containers) {
            runs = Math.min(runs, available(container, stock) / Math.max(1, container.perRun()));
        }
        return runs == Long.MAX_VALUE ? 0L : runs;
    }

    public static Map<StackKey, Long> returningContainers(@Nullable List<CraftStep> steps) {
        if (steps == null || steps.isEmpty()) {
            return Map.of();
        }

        LinkedHashMap<StackKey, Long> returned = null;
        for (CraftStep step : steps) {
            if (!step.isCrafting() || step.chancy() || !itemRemainders(step.recipeId())) {
                continue;
            }

            for (CraftStep.Ing input : step.inputs()) {
                if (!input.consumed()) {
                    continue;
                }

                StackKey container = containerOf(input.item());
                if (container != null) {
                    if (returned == null) {
                        returned = new LinkedHashMap<>();
                    }
                    returned.merge(container, mul(Math.max(1, input.count()), step.crafts()), Long::sum);
                }
            }
        }
        return returned == null ? Map.of() : returned;
    }

    @Nullable
    public static SccRecipe recipeById(@Nullable String id, StackKey output, @Nullable RecipeBook book) {
        if (id == null) {
            return null;
        }

        if (TradeBook.isTradePick(id)) {
            return TradeBook.recipeFor(output, id);
        }

        if (LogicPlan.isOwnRecipeId(id)) {
            for (SccRecipe route : ROUTE_WISH.get().values()) {
                if (id.equals(route.id())) {
                    return route;
                }
            }
            return null;
        }

        SccRecipe found = book == null ? null : book.byId(id);
        if (found != null) {
            return found;
        }

        for (SccRecipe custom : CustomRecipeBook.forOutput(output)) {
            if (id.equals(custom.id())) {
                return custom;
            }
        }
        return null;
    }

    private static List<SccRecipe> customFor(StackKey key, RecipeBook book) {
        List<SccRecipe> recipes = CustomRecipeBook.forOutput(key);
        if (recipes.isEmpty()) {
            return recipes;
        }

        ArrayList<SccRecipe> runnable = new ArrayList<>(recipes.size());
        for (SccRecipe recipe : recipes) {
            if (executable(recipe, book)) {
                runnable.add(recipe);
            }
        }
        return runnable;
    }

    private static List<SccRecipe> candidatesFor(StackKey target, long amount, CraftingPlan plan, RecipeBook book,
                                                 ItemGraph graph, Map<StackKey, Long> stock, int maxCandidates,
                                                 int[] budget) {
        if (budget[0] <= 0) {
            return List.of();
        }

        SccRecipe routed = routed(target);
        if (routed != null) {
            if (executable(routed, book)) {
                return List.of(routed);
            }

            List<String> notes = ROUTE_NOTES.get();
            String type = routed.typeId().toString();
            if (!notes.contains(type) && notes.size() < 8) {
                notes.add(type);
            }
            return List.of();
        }

        String preferred = netRules.preferredRecipe(target);
        if (preferred != null) {
            SccRecipe recipe = recipeById(preferred, target, book);
            if (recipe != null && executable(recipe, book)) {
                return List.of(recipe);
            }
        }

        String override = CalcSettings.get().recipeOverride(target);
        if (override != null) {
            SccRecipe recipe = recipeById(override, target, book);
            if (recipe != null && executable(recipe, book)) {
                return List.of(recipe);
            }
        }

        if (Ae2Book.canCraft(target)) {
            return List.of(Ae2Book.recipeFor(target));
        }

        List<SccRecipe> custom = customFor(target, book);
        List<SccRecipe> recipes = book.recipesFor(target);
        SccRecipe best = plan.bestRecipe(target);
        if (recipes.isEmpty()) {
            if (!custom.isEmpty()) {
                return custom.subList(0, Math.min(maxCandidates, custom.size()));
            }

            if (best == null) {
                return List.of();
            }

            if (executable(best, book)) {
                return List.of(best);
            }

            budget[2] = 1;
            noteMachine(target, recipes, best, book);
            return List.of();
        }

        List<SccRecipe> usable = USABLE.get(target);
        if (usable == null) {
            ArrayList<SccRecipe> runnable = new ArrayList<>(recipes.size());
            for (SccRecipe recipe : recipes) {
                if (executable(recipe, book)) {
                    runnable.add(recipe);
                }
            }
            usable = List.copyOf(runnable);
            USABLE.put(target, usable);
        }

        if (!custom.isEmpty()) {
            ArrayList<SccRecipe> merged = new ArrayList<>(custom.size() + usable.size());
            merged.addAll(custom);
            merged.addAll(usable);
            usable = merged;
        }

        if (usable.isEmpty()) {
            budget[2] = 1;
            noteMachine(target, recipes, best, book);
            return List.of();
        }

        if (usable.size() == 1) {
            return usable;
        }

        if (stop(budget)) {
            if (netRules.hasOrder(target)) {
                ArrayList<SccRecipe> sorted = new ArrayList<>(usable);
                sorted.sort(Comparator.comparingInt(recipe -> netRules.categoryRank(target, recipe.typeId().toString())));
                usable = sorted;
            }
            return usable.subList(0, Math.min(maxCandidates, usable.size()));
        }

        ArrayList<SccRecipe> sorted = new ArrayList<>(usable);
        IdentityHashMap<SccRecipe, Integer> scores = new IdentityHashMap<>();
        for (SccRecipe recipe : sorted) {
            scores.put(recipe, scoreOf(recipe, amount, best, graph, book, stock));
        }

        boolean ranked = netRules.hasOrder(target);
        Set<SccRecipe> colorFirst = colorChainFirst(sorted, amount, graph, stock);
        sorted.sort(Comparator.<SccRecipe>comparingInt(
                        recipe -> ranked ? netRules.categoryRank(target, recipe.typeId().toString()) : 0)
                .thenComparingInt(recipe -> fillsContainer(recipe) ? 0 : 1)
                .thenComparingInt(recipe -> colorFirst.contains(recipe) ? 0 : 1)
                .thenComparingInt(scores::get));

        ArrayList<SccRecipe> result = new ArrayList<>(Math.min(maxCandidates, sorted.size()));
        for (SccRecipe recipe : sorted) {
            if (result.size() >= maxCandidates) {
                break;
            }
            result.add(recipe);
        }
        return result;
    }

    private static Set<SccRecipe> colorChainFirst(List<SccRecipe> candidates, long amount, ItemGraph graph,
                                                  Map<StackKey, Long> stock) {
        Set<SccRecipe> first = null;
        int shortest = Integer.MAX_VALUE;
        for (SccRecipe recipe : candidates) {
            if (colorChange(recipe)) {
                int chain = colorChain(recipe, amount, graph, stock);
                if (chain > 0) {
                    if (first == null) {
                        first = Collections.newSetFromMap(new IdentityHashMap<>());
                    }
                    first.add(recipe);
                    shortest = Math.min(shortest, chain);
                }
            }
        }

        if (first == null) {
            return Set.of();
        }

        if (shortest > COLOR_SHORT) {
            for (SccRecipe recipe : candidates) {
                if (!first.contains(recipe) && readyFromStock(recipe, amount, graph, stock)) {
                    return Set.of();
                }
            }
        }
        return first;
    }

    private static boolean colorChange(SccRecipe recipe) {
        return recipe != null && recipe.typeId() != null
                && "actuallyadditions:color_change".equals(recipe.typeId().toString());
    }

    private static int colorChain(SccRecipe recipe, long amount, ItemGraph graph, Map<StackKey, Long> stock) {
        long needed = Math.max(1L, recipe.runsFor(Math.max(1L, amount)));
        StackKey input = soleInput(recipe, graph);
        RecipeBook book = graph.book();
        for (int depth = 1; input != null && depth <= COLOR_MAX; depth++) {
            if (stock.getOrDefault(input, 0L) >= needed) {
                return depth;
            }
            if (input == recipe.output()) {
                return 0;
            }

            SccRecipe next = null;
            for (SccRecipe candidate : book.recipesFor(input)) {
                if (colorChange(candidate)) {
                    next = candidate;
                }
            }
            if (next == null) {
                return 0;
            }

            needed = Math.max(1L, next.runsFor(needed));
            input = soleInput(next, graph);
        }
        return 0;
    }

    private static boolean readyFromStock(SccRecipe recipe, long amount, ItemGraph graph, Map<StackKey, Long> stock) {
        List<ItemGraph.Child> children = graph.childrenOf(recipe);
        if (children.isEmpty()) {
            return false;
        }

        long runs = Math.max(1L, recipe.runsFor(Math.max(1L, amount)));
        for (ItemGraph.Child child : children) {
            long needed = mul(runs, Math.max(1, child.count()));
            if (stock.getOrDefault(child.item(), 0L) >= needed) {
                continue;
            }

            boolean any = false;
            for (StackKey option : graph.optionsOf(child.key())) {
                if (stock.getOrDefault(option, 0L) >= needed) {
                    any = true;
                    break;
                }
            }
            if (!any) {
                return false;
            }
        }
        return true;
    }

    private static boolean fillsContainer(SccRecipe recipe) {
        return recipe != null && recipe.id() != null && recipe.id().startsWith("scc:fill_bucket/");
    }

    private static String reachOrDash(StackKey key, Map<StackKey, Long> stock) {
        try {
            AnalysisManager manager = AnalysisManager.get();
            return String.valueOf(reach(key, manager.book(), manager.graph(), stock));
        } catch (Throwable error) {
            return "?";
        }
    }

    public static List<String> diagnose(StackKey target, Map<StackKey, Long> stock) {
        exclusive("report");
        ArrayList<String> lines = new ArrayList<>();
        for (Row row : report(target, stock)) {
            StringBuilder text = new StringBuilder();
            text.append("  ".repeat(Math.max(0, row.indent()))).append(row.text());
            for (StackKey icon : row.icons()) {
                text.append("  ").append(name(icon)).append('(').append(stock.getOrDefault(icon, 0L))
                        .append(", r").append(reachOrDash(icon, stock)).append(')');
            }
            lines.add(text.toString());
        }
        return lines;
    }

    public static List<Row> report(StackKey target, Map<StackKey, Long> stock) {
        exclusive("report");
        ArrayList<Row> rows = new ArrayList<>();
        AnalysisManager manager = AnalysisManager.get();
        RecipeBook book = manager.book();
        ItemGraph graph = manager.graph();
        if (book == null || graph == null || !manager.isReady()) {
            rows.add(new Row(0, "Analysis is not finished yet.", Tone.WARN));
            return rows;
        }

        List<SccRecipe> recipes = book.recipesFor(target);
        long stored = stock.getOrDefault(target, 0L);
        rows.add(new Row(0, name(target) + "   x" + stored + " in storage", Tone.TITLE, target));
        rows.add(new Row(1, target.encode(), Tone.MUTED));
        StackKey replacement = LegacyCalculators.replacementKey(target);
        if (replacement != null) {
            rows.add(new Row(1, Component.translatable("scc.msg.legacy.order",
                            target.display().getHoverName(), replacement.display().getHoverName()).getString(),
                    Tone.WARN, replacement));
        }

        boolean craftable = book.isCraftable(target);
        rows.add(new Row(1, recipes.size() + " recipe(s) in the catalogue   -   in the craftable list: "
                + (craftable ? "yes" : "NO"), craftable ? Tone.TEXT : Tone.BAD));
        SccRecipe analyzed = manager.plan() == null ? null : manager.plan().bestRecipe(target);
        if (analyzed != null) {
            rows.add(new Row(1, "analysis picks: " + analyzed.id(), Tone.MUTED));
        }

        if (recipes.isEmpty()) {
            rows.add(new Row(1, "The catalogue has no recipe for it.", Tone.BAD));
            String displayName = name(target);
            int shown = 0;
            for (StackKey other : book.allItems()) {
                if (target.equals(other) || shown >= 5 || !displayName.equals(name(other))) {
                    continue;
                }

                int count = book.recipesFor(other).size();
                if (count != 0) {
                    if (shown++ == 0) {
                        rows.add(new Row(1, "But another item with the same name has recipes:", Tone.WARN));
                    }
                    rows.add(new Row(2, other.encode() + "   " + count + " recipes", Tone.WARN, other));
                }
            }

            rows.add(new Row(1, "If JEI shows one, the scan is missing its category.", Tone.MUTED));
            return rows;
        }

        if (recipes.size() > 6) {
            rows.add(new Row(1, "all " + recipes.size() + " routes:", Tone.ACCENT));
            int shown = 0;
            for (SccRecipe recipe : recipes) {
                if (shown++ >= LIST_MAX) {
                    rows.add(new Row(2, "... " + (recipes.size() - LIST_MAX) + " more", Tone.MUTED));
                    break;
                }

                boolean runnable = executable(recipe, book);
                rows.add(new Row(2, recipe.typeId() + "  x" + recipe.outputCount() + chanceTag(recipe)
                        + (runnable ? "" : "   NOT RUNNABLE"), runnable ? Tone.TEXT : Tone.BAD));
            }
        }

        int index = 0;
        for (SccRecipe recipe : recipes) {
            if (index >= 6) {
                rows.add(new Row(1, "... " + (recipes.size() - index) + " more, see the list above", Tone.MUTED));
                break;
            }

            index++;
            boolean runnable = executable(recipe, book);
            rows.add(new Row(1, "[" + index + "]  " + recipe.typeId() + "  x" + recipe.outputCount()
                    + chanceTag(recipe) + (runnable ? "" : "   NOT RUNNABLE"), runnable ? Tone.ACCENT : Tone.BAD));
            if (!runnable) {
                rows.add(new Row(2, whyNotRunnable(recipe, book), Tone.WARN));
                continue;
            }

            for (ItemGraph.Child child : graph.childrenOf(recipe)) {
                long have = stock.getOrDefault(child.item(), 0L);
                Tone tone;
                String state;
                if (have >= child.count()) {
                    state = "in storage";
                    tone = Tone.GOOD;
                } else if (book.isCraftable(child.item())) {
                    state = "craftable";
                    tone = Tone.TEXT;
                } else {
                    state = "MISSING - no recipe";
                    tone = Tone.BAD;
                }
                rows.add(new Row(2, "x" + child.count() + "  " + name(child.item())
                        + "   (" + have + ", " + state + ")", tone, child.item()));
                addOptions(rows, child, graph, book, stock, recipe);
            }

            for (SccRecipe.Fluid fluid : recipe.fluids()) {
                String id = fluidFor(fluid);
                long available = netFluids.getOrDefault(id, 0L);
                boolean enough = available >= fluid.amount() || fluid.optional();
                rows.add(new Row(2, id + "   " + available + " / " + fluid.amount() + " mB"
                        + (fluid.alts().isEmpty() ? "" : "   (any of " + String.join(", ", fluid.all()) + ")")
                        + (fluid.optional() ? "   (optional)" : "")
                        + (enough ? "" : "   MISSING"), enough ? Tone.GOOD : Tone.BAD));
            }
        }

        Result result = check(target, 1L, stock);
        if (result.isOk()) {
            rows.add(new Row(0, "Plan: works out, " + result.steps().size() + " step(s).", Tone.GOOD));
        } else if (result.truncated()) {
            rows.add(new Row(0, "Plan: gave up - the chain is too deep or too large.", Tone.WARN));
        } else if (result.missing().isEmpty()) {
            rows.add(new Row(0, "Plan: no route found.", Tone.BAD));
        } else {
            rows.add(new Row(0, "Plan: missing", Tone.BAD));
            int shown = 0;
            for (Entry<StackKey, Long> entry : result.missing().entrySet()) {
                if (shown++ >= 6) {
                    break;
                }
                rows.add(new Row(1, entry.getValue() + "x " + name(entry.getKey()), Tone.BAD, entry.getKey()));
            }
        }
        return rows;
    }

    private static void addOptions(List<Row> rows, ItemGraph.Child child, ItemGraph graph, RecipeBook book,
                                   Map<StackKey, Long> stock, SccRecipe recipe) {
        List<StackKey> options = graph.optionsOf(child.key());
        if (options.size() < 2) {
            return;
        }

        List<StackKey> filtered = graph.baseOptionsOf(child.key());
        StackKey picked;
        try {
            picked = bestOption(child, child.count(), graph, book, stock, materialResult(recipe));
        } catch (Throwable error) {
            picked = child.item();
        }

        rows.add(new Row(3, options.size() + " options, " + filtered.size() + " after filtering   ->   picked: "
                + name(picked), Tone.MUTED, picked));
        ArrayList<StackKey> others = new ArrayList<>();
        for (StackKey option : filtered) {
            if (others.size() >= OPTION_ICONS) {
                break;
            }
            if (option != picked) {
                others.add(option);
            }
        }
        if (!others.isEmpty()) {
            rows.add(new Row(3, "", Tone.MUTED, null, List.copyOf(others)));
        }
    }

    private static String whyNotRunnable(SccRecipe recipe, RecipeBook book) {
        if (isCrafting(recipe)) {
            return "no Calculation Crafter in the network";
        }

        if (assemblyLine(recipe)) {
            String blocked = assemblyBlocked(recipe);
            if (blocked != null) {
                return "sequenced assembly with " + blocked + " steps - SCC has no station for that kind of step";
            }

            CreateAssembly.Info info = splitAssembly(recipe);
            List<String> missing = info == null ? List.of() : missingStations(info, book);
            if (!missing.isEmpty()) {
                return "sequenced assembly needs these stations in the network: " + String.join(", ", missing)
                        + " (each over a Depot with a Processing Calculator; the saw on its own)";
            }
        }

        String type = recipe.typeId().toString();
        if (!fanStationFits(recipe, type)) {
            return "no fan station makes this - the fan streams of this kind in the network have a different catalyst (another dye, for example)";
        }

        String lens = reconLensHint(type);
        if (lens != null) {
            return lens;
        }

        Set<String> catalysts = book.catalystsOf(type);
        if (catalysts.isEmpty()) {
            return "no machine in the network from the namespace " + recipe.typeId().getNamespace();
        }
        if (catalysts.contains("custommachinery:custom_machine_block")) {
            Component machine = CmMachines.machineName(type);
            return "needs a Processing Calculator at the Custom Machinery machine "
                    + (machine != null ? machine.getString() + " (" + type + ")" : type);
        }
        return "machine not attached: " + String.join(", ", catalysts);
    }

    @Nullable
    private static String reconLensHint(String type) {
        if (!onlyReconstructor(type)) {
            return null;
        }

        Set<String> limits = netLimits.get(RECONSTRUCTOR.toString());
        if (limits == null || limits.contains(type)) {
            return null;
        }

        String lens = "actuallyadditions:color_change".equals(type) ? "the Lens of Color" : "no lens or the plain Lens";
        return "needs a Reconstructor Calculator at an Atomic Reconstructor with " + lens
                + " - the ones in the network have a different lens or no free beam";
    }

    private static String chanceTag(SccRecipe recipe) {
        return recipe.chancy() ? " @" + SccRecipe.percent(recipe.chance()) + "%" : "";
    }

    private static String name(StackKey key) {
        return RecipeUtil.nameOf(key);
    }

    private static int scoreOf(SccRecipe recipe, long amount, @Nullable SccRecipe best, ItemGraph graph,
                               RecipeBook book, Map<StackKey, Long> stock) {
        List<ItemGraph.Child> children = graph.childrenOf(recipe);
        if (children.isEmpty() && !book.noItemInputs(recipe)) {
            return 10000;
        }

        int outputCount = Math.max(1, recipe.outputCount());
        if (book.chemOnly(recipe)) {
            long runs = Math.max(1L, (Math.max(1L, amount) + outputCount - 1L) / outputCount);
            int score = 2 + (chemicalCover(recipe, book, runs) == null ? 40 : 0);
            score -= Math.max(-20, Math.min(20, machinePriority(recipe, book)));
            if (best != null && recipe.id().equals(best.id())) {
                score -= 12;
            }
            return score;
        }

        if (recipe.fluidOnly()) {
            long runs = Math.max(1L, (Math.max(1L, amount) + outputCount - 1L) / outputCount);
            int score = 2 + (fluidsAvailable(recipe, runs) ? 0 : 40);
            score -= Math.max(-20, Math.min(20, machinePriority(recipe, book)));
            if (best != null && recipe.id().equals(best.id())) {
                score -= 12;
            }
            if (CustomRecipe.isCustomCategory(recipe.typeId())) {
                score -= CUSTOM_BONUS;
            }
            return score;
        }

        long runs = Math.max(1L, recipe.runsFor(Math.max(1L, amount)));
        int score = children.size();
        if (recipe.chancy()) {
            score += 3;
        }

        Set<StackKey> covered = chemicalCover(recipe, book, runs);
        if (covered == null) {
            score += 40;
            covered = Set.of();
        }

        int consumed = 0;
        boolean satisfiable = true;
        for (ItemGraph.Child child : children) {
            if (child.consumed() && covered.contains(child.item())) {
                continue;
            }

            if (child.consumed()) {
                consumed += child.count();
            }

            long needed = mul(runs, Math.max(1, child.count()));
            long have = stock.getOrDefault(child.item(), 0L);
            if (have >= needed) {
                continue;
            }

            boolean alternative = false;
            for (StackKey option : graph.optionsOf(child.key())) {
                if (stock.getOrDefault(option, 0L) >= needed) {
                    alternative = true;
                    break;
                }
            }

            if (alternative) {
                continue;
            }

            if (child.consumed()) {
                satisfiable = false;
            }

            long gaps = Math.max(1L, (needed - have + runs - 1L) / runs);
            score += book.isCraftable(child.item()) ? 4 : 40;
            score += (int) Math.min(24L, gaps);
        }

        if (!isCrafting(recipe)) {
            score += 2;
        }

        score -= Math.max(-20, Math.min(20, machinePriority(recipe, book)));
        if (satisfiable && consumed > 0) {
            double expected = (double) outputCount * recipe.chance();
            if (expected > consumed) {
                score -= Math.min(6, (int) Math.round(2.0 * (expected / consumed - 1.0)));
            }
        }

        if (best != null && (recipe.id().equals(best.id()) || RecipeBook.cookingTwins(recipe, best)
                || copyOf(recipe, best, book))) {
            score -= 12;
        }

        score += copyPenalty(recipe, book);
        if (RecipeBook.isFastCooking(recipe)) {
            score--;
        }

        if (CustomRecipe.isCustomCategory(recipe.typeId())) {
            // The Fabric custom-recipe format carries no per-recipe priority.
            score -= CUSTOM_BONUS;
        }

        if (!satisfiable && unpackDetour(recipe, graph, book)) {
            if (loopOnly(recipe, graph, book)) {
                score += 400;
            } else if (best == null || !recipe.id().equals(best.id()) && !RecipeBook.cookingTwins(recipe, best)) {
                score += 30;
            }
        }

        return score;
    }

    private static boolean copyOf(SccRecipe recipe, SccRecipe other, RecipeBook book) {
        return recipe != null && other != null && recipe != other
                && (mirrors(recipe, other) || mirrors(other, recipe));
    }

    private static boolean unpackDetour(SccRecipe recipe, ItemGraph graph, RecipeBook book) {
        Boolean cached = DETOUR.get(recipe.id());
        if (cached != null) {
            return cached;
        }

        boolean detour = computeDetour(recipe, graph, book);
        DETOUR.put(recipe.id(), detour);
        return detour;
    }

    private static boolean computeDetour(SccRecipe recipe, ItemGraph graph, RecipeBook book) {
        StackKey input = soleInput(recipe, graph);
        if (input == null) {
            return false;
        }

        for (SccRecipe candidate : book.recipesFor(input)) {
            for (ItemGraph.Child child : graph.childrenOf(candidate)) {
                if (child.consumed() && child.item() == recipe.output()) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private static StackKey soleInput(SccRecipe recipe, ItemGraph graph) {
        StackKey found = null;
        for (ItemGraph.Child child : graph.childrenOf(recipe)) {
            if (!child.consumed()) {
                continue;
            }

            if (found != null) {
                return null;
            }
            found = child.item();
        }
        return found != null && found != recipe.output() ? found : null;
    }

    private static boolean loopOnly(SccRecipe recipe, ItemGraph graph, RecipeBook book) {
        Boolean cached = LOOP.get(recipe.id());
        if (cached != null) {
            return cached;
        }

        boolean loop = computeLoop(recipe, graph, book);
        LOOP.put(recipe.id(), loop);
        return loop;
    }

    private static boolean computeLoop(SccRecipe recipe, ItemGraph graph, RecipeBook book) {
        StackKey input = soleInput(recipe, graph);
        if (input == null) {
            return false;
        }

        List<SccRecipe> recipes = book.recipesFor(input);
        if (recipes == null || recipes.isEmpty()) {
            return false;
        }

        for (SccRecipe candidate : recipes) {
            boolean returnsToOutput = false;
            for (ItemGraph.Child child : graph.childrenOf(candidate)) {
                if (child.consumed() && child.item() == recipe.output()) {
                    returnsToOutput = true;
                    break;
                }
            }
            if (!returnsToOutput) {
                return false;
            }
        }
        return true;
    }

    public static List<String> whyRecipe(StackKey target, Map<StackKey, Long> stock) {
        exclusive("recipe report");
        ArrayList<String> lines = new ArrayList<>();
        whyRecipe(target, stock, 0, new HashSet<>(), lines);
        return lines;
    }

    private static void whyRecipe(StackKey target, Map<StackKey, Long> stock, int depth, Set<StackKey> seen,
                                  List<String> lines) {
        if (depth > 1 || !seen.add(target)) {
            return;
        }

        String indent = depth == 0 ? "" : "    ";
        AnalysisManager manager = AnalysisManager.get();
        RecipeBook book = manager.book();
        ItemGraph graph = manager.graph();
        CraftingPlan plan = manager.plan();
        if (book == null || graph == null) {
            return;
        }

        SccRecipe best = plan == null ? null : plan.bestRecipe(target);
        List<SccRecipe> recipes = book.recipesFor(target);
        if (recipes.isEmpty()) {
            lines.add(indent + name(target) + ": no recipe in the catalogue");
            return;
        }

        ArrayList<SccRecipe> runnable = new ArrayList<>();
        int blocked = 0;
        for (SccRecipe recipe : recipes) {
            if (executable(recipe, book)) {
                runnable.add(recipe);
            } else {
                blocked++;
            }
        }

        boolean cycle = plan != null && plan.brokenCycles().contains(target);
        lines.add(indent + name(target) + (cycle ? " [cycle base]" : "") + priceOf(target) + ": "
                + recipes.size() + " recipe(s), of them " + runnable.size() + " runnable"
                + (blocked > 0 ? " (" + blocked + " without a machine)" : "")
                + "   analysis suggests: " + (best == null ? "-" : best.id()));

        IdentityHashMap<SccRecipe, Integer> scores = new IdentityHashMap<>();
        for (SccRecipe recipe : runnable) {
            scores.put(recipe, scoreOf(recipe, 1L, best, graph, book, stock));
        }
        runnable.sort(Comparator.comparingInt(scores::get));

        int limit = depth == 0 ? EXPAND_MAX : 3;
        ArrayList<StackKey> expand = new ArrayList<>();
        int shown = 0;
        for (SccRecipe recipe : runnable) {
            if (shown >= limit) {
                lines.add(indent + "  ... " + (runnable.size() - shown) + " more");
                break;
            }

            shown++;
            StringBuilder text = new StringBuilder(indent).append("  ");
            text.append(scores.get(recipe)).append(" points")
                    .append(best != null && recipe.id().equals(best.id()) ? " *" : "  ")
                    .append("  ").append(recipe.id())
                    .append("  x").append(recipe.outputCount())
                    .append(chanceTag(recipe))
                    .append("  [");
            boolean first = true;
            for (ItemGraph.Child child : graph.childrenOf(recipe)) {
                if (!first) {
                    text.append(", ");
                }
                first = false;
                long have = stock.getOrDefault(child.item(), 0L);
                text.append(name(child.item())).append(" x").append(child.count())
                        .append('(').append(have).append(')').append(priceOf(child.item()));
                if (!child.consumed()) {
                    text.append("W");
                }
                if (have < child.count() && shown <= 3 && expand.size() < 3 && !expand.contains(child.item())) {
                    expand.add(child.item());
                }
            }
            lines.add(text.append(']').toString());
        }

        for (StackKey next : expand) {
            whyRecipe(next, stock, depth + 1, seen, lines);
        }
    }

    private static String priceOf(StackKey key) {
        Double cost = AnalysisManager.get().costOf(key);
        return cost == null ? "" : " {" + String.format(Locale.ROOT, "%.3f", cost) + "}";
    }

    private static boolean isCrafting(SccRecipe recipe) {
        return "minecraft".equals(recipe.typeId().getNamespace()) && "crafting".equals(recipe.typeId().getPath());
    }

    private static List<StackKey> optionOrder(ItemGraph.Child child, long amount, ItemGraph graph, RecipeBook book,
                                              Map<StackKey, Long> stock, @Nullable StackKey material) {
        ArrayList<StackKey> order = new ArrayList<>(6);
        order.add(bestOption(child, amount, graph, book, stock, material));
        if (order.get(0).equals(preferredMaterial(material, child, graph))) {
            StackKey plain = bestOption(child, amount, graph, book, stock, null);
            if (!order.contains(plain)) {
                order.add(plain);
            }
        }

        if (!order.contains(child.item())) {
            order.add(child.item());
        }

        List<StackKey> base = graph.baseOptionsOf(child.key());
        if (base.size() < 2) {
            addRefinedLast(order, child, base, graph, book, stock);
            return order;
        }

        int scan = Math.min(base.size(), OPTION_SCAN);
        while (order.size() < MAX_OPTION_TRIES) {
            StackKey best = null;
            int bestScore = Integer.MAX_VALUE;
            for (int index = 0; index < scan; index++) {
                StackKey option = base.get(index);
                if (isVanilla(option) && !order.contains(option)) {
                    int score = makeScore(option, book, graph, stock);
                    if (score < NO_RECIPE && score < bestScore) {
                        bestScore = score;
                        best = option;
                    }
                }
            }

            if (best == null) {
                break;
            }
            order.add(best);
        }

        addRefinedLast(order, child, base, graph, book, stock);
        return order;
    }

    private static void addRefinedLast(List<StackKey> order, ItemGraph.Child child, List<StackKey> base,
                                       ItemGraph graph, RecipeBook book, Map<StackKey, Long> stock) {
        List<StackKey> options = graph.optionsOf(child.key());
        if (options.size() <= base.size()) {
            return;
        }

        StackKey best = null;
        int bestScore = NO_RECIPE;
        int scan = Math.min(options.size(), OPTION_SCAN);
        for (int index = 0; index < scan; index++) {
            StackKey option = options.get(index);
            if (!order.contains(option) && !base.contains(option)) {
                int score = makeScore(option, book, graph, stock);
                if (score < bestScore) {
                    bestScore = score;
                    best = option;
                }
            }
        }

        if (best != null) {
            order.add(best);
        }
    }

    private static StackKey bestOption(ItemGraph.Child child, long amount, ItemGraph graph, RecipeBook book,
                                       Map<StackKey, Long> stock, @Nullable StackKey material) {
        StackKey fallback = child.item();
        if (CalcSettings.get().ingredientOverride(child.key()) != null) {
            return fallback;
        }

        StackKey preferred = preferredMaterial(material, child, graph);
        if (preferred != null) {
            if (stock.getOrDefault(preferred, 0L) >= amount) {
                return preferred;
            }
            if (reach(preferred, book, graph, stock) < REACH_FAR) {
                return preferred;
            }
        }

        if (netRules.hasMaterialRules()) {
            for (StackKey candidate : netRules.preferredMaterials(graph.optionsOf(child.key()))) {
                if (stock.getOrDefault(candidate, 0L) >= amount) {
                    return candidate;
                }
                if (reach(candidate, book, graph, stock) < REACH_FAR) {
                    return candidate;
                }
            }
        }

        if (stock.getOrDefault(fallback, 0L) >= amount) {
            return fallback;
        }

        List<StackKey> base = graph.baseOptionsOf(child.key());
        if (base.isEmpty()) {
            return fallback;
        }

        for (StackKey option : base) {
            if (isVanilla(option) && stock.getOrDefault(option, 0L) >= amount) {
                return option;
            }
        }

        StackKey mostStock = null;
        long mostStockCount = stock.getOrDefault(fallback, 0L);
        StackKey bestScored = null;
        int bestScore = Integer.MAX_VALUE;
        int seen = 0;
        for (StackKey option : base) {
            long have = stock.getOrDefault(option, 0L);
            if (have >= amount) {
                return noteChoice(child, base, option, book, graph, stock);
            }

            if (have > mostStockCount) {
                mostStockCount = have;
                mostStock = option;
            }

            if (seen++ < OPTION_SCAN) {
                int score = makeScore(option, book, graph, stock);
                if (score < bestScore) {
                    bestScore = score;
                    bestScored = option;
                }
            }
        }

        if (mostStock == null) {
            for (StackKey option : graph.optionsOf(child.key())) {
                if (stock.getOrDefault(option, 0L) >= amount) {
                    return noteChoice(child, base, option, book, graph, stock);
                }
            }
        }

        if (mostStock != null) {
            return noteChoice(child, base, mostStock, book, graph, stock);
        }

        return bestScored != null && bestScore < makeScore(fallback, book, graph, stock)
                ? noteChoice(child, base, bestScored, book, graph, stock)
                : noteChoice(child, base, fallback, book, graph, stock);
    }

    @Nullable
    private static StackKey materialResult(SccRecipe recipe) {
        return Chisels.isChiselCategory(recipe.typeId().toString()) ? null : recipe.output();
    }

    @Nullable
    private static StackKey materialHint(SccRecipe recipe, List<ItemGraph.Child> children, ItemGraph graph,
                                         @Nullable StackKey fallback) {
        for (ItemGraph.Child child : children) {
            StackKey material = ownMaterial(recipe.output(), child, graph);
            if (material != null) {
                return material;
            }
        }
        return fallback;
    }

    @Nullable
    private static StackKey preferredMaterial(@Nullable StackKey material, ItemGraph.Child child, ItemGraph graph) {
        if (material == null) {
            return null;
        }

        StackKey own = ownMaterial(material, child, graph);
        if (own != null) {
            return own;
        }

        StackKey hint = MATERIAL_HINT.get();
        return hint != null && graph.optionsOf(child.key()).size() > 1 && graph.optionsOf(child.key()).contains(hint)
                ? hint : null;
    }

    @Nullable
    private static StackKey ownMaterial(@Nullable StackKey output, ItemGraph.Child child, ItemGraph graph) {
        if (output == null) {
            return null;
        }

        List<StackKey> options = graph.optionsOf(child.key());
        if (options.size() < 2) {
            return null;
        }

        String cacheKey = output.encode() + "|" + child.key();
        synchronized (OWN_MATERIAL) {
            Optional<StackKey> cached = OWN_MATERIAL.get(cacheKey);
            if (cached != null) {
                return cached.orElse(null);
            }
        }

        StackKey material = RecipeUtil.ownMaterial(output, options);
        synchronized (OWN_MATERIAL) {
            if (OWN_MATERIAL.size() > 20000) {
                OWN_MATERIAL.clear();
            }
            OWN_MATERIAL.put(cacheKey, Optional.ofNullable(material));
        }
        return material;
    }

    private static StackKey noteChoice(ItemGraph.Child child, List<StackKey> base, StackKey picked,
                                       RecipeBook book, @Nullable ItemGraph graph, @Nullable Map<StackKey, Long> stock) {
        try {
            if (picked == null || isVanilla(picked) || base.size() < 2) {
                return picked;
            }

            StackKey vanilla = null;
            for (StackKey option : base) {
                if (isVanilla(option)) {
                    vanilla = option;
                    break;
                }
            }

            if (vanilla == null || !CHOICE_LOGGED.add(child.key() + ">" + picked)) {
                return picked;
            }

            if (CHOICE_LOGGED.size() > 400) {
                CHOICE_LOGGED.clear();
            }

            SccLog.info("choice", "ingredient " + child.key() + ": taken " + name(picked)
                    + " (points " + makeScore(picked, book, graph, stock)
                    + ", storage " + (stock == null ? 0L : stock.getOrDefault(picked, 0L)) + ") instead of "
                    + name(vanilla) + " (points " + makeScore(vanilla, book, graph, stock)
                    + ", storage " + (stock == null ? 0L : stock.getOrDefault(vanilla, 0L))
                    + ")   choice total: " + base.size());
        } catch (Throwable ignored) {
        }
        return picked;
    }

    private static int makeScore(StackKey key, RecipeBook book, @Nullable ItemGraph graph,
                                 @Nullable Map<StackKey, Long> stock) {
        int reach = reach(key, book, graph, stock);
        return reach * 2 + (isVanilla(key) ? 0 : 1);
    }

    private static int reach(StackKey key, RecipeBook book, @Nullable ItemGraph graph,
                             @Nullable Map<StackKey, Long> stock) {
        if (key == null) {
            return REACH_NONE;
        }

        if (graph == null || stock == null) {
            return book.recipesFor(key).isEmpty() ? REACH_NONE : REACH_FAR;
        }

        Map<StackKey, Long> current = !passStock.isEmpty() ? passStock : (!origin.isEmpty() ? origin : stock);
        if (current != reachStock) {
            reachStock = current;
            for (Map<StackKey, Integer> cache : REACH_CACHE) {
                cache.clear();
            }
        }

        reachBudget = REACH_BUDGET;
        return measure(key, book, graph, current, REACH_DEPTH, new HashSet<>());
    }

    private static int measure(StackKey key, RecipeBook book, ItemGraph graph, Map<StackKey, Long> stock,
                               int depth, Set<StackKey> visiting) {
        SimTask.checkpoint();
        if (stock.getOrDefault(key, 0L) > 0L) {
            return REACH_STOCK;
        }

        if (depth <= 0) {
            return REACH_FAR;
        }

        if (reachBudget <= 0 || overtime()) {
            reachCuts++;
            return REACH_FAR;
        }

        Integer cached = REACH_CACHE[depth].get(key);
        if (cached != null) {
            return cached;
        }

        if (!visiting.add(key)) {
            reachCuts++;
            return REACH_FAR;
        }

        int cutsBefore = reachCuts;
        try {
            int best = REACH_NONE;
            for (SccRecipe recipe : book.recipesFor(key)) {
                if (--reachBudget <= 0) {
                    reachCuts++;
                    return best;
                }

                if (!executable(recipe, book)) {
                    continue;
                }

                best = Math.min(best, REACH_FAR);
                int worst = 0;
                for (ItemGraph.Child child : graph.childrenOf(recipe)) {
                    int childReach = measureChild(child, book, graph, stock, depth - 1, visiting);
                    worst = Math.max(worst, childReach);
                    if (worst >= REACH_FAR) {
                        break;
                    }
                }

                if (worst < REACH_FAR) {
                    best = Math.min(best, worst + 1);
                }

                if (best <= 1) {
                    break;
                }
            }

            if (reachCuts == cutsBefore) {
                REACH_CACHE[depth].put(key, best);
            }
            return best;
        } finally {
            visiting.remove(key);
        }
    }

    private static int measureChild(ItemGraph.Child child, RecipeBook book, ItemGraph graph,
                                    Map<StackKey, Long> stock, int depth, Set<StackKey> visiting) {
        int best = measure(child.item(), book, graph, stock, depth, visiting);
        if (best == REACH_STOCK) {
            return best;
        }

        int scanned = 0;
        for (StackKey option : graph.baseOptionsOf(child.key())) {
            if (++scanned > OPTION_SCAN) {
                break;
            }

            if (reachBudget <= 0) {
                reachCuts++;
                break;
            }

            if (option != child.item()) {
                best = Math.min(best, measure(option, book, graph, stock, depth, visiting));
                if (best == REACH_STOCK) {
                    break;
                }
            }
        }
        return best;
    }

    private static boolean isVanilla(StackKey key) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(key.item());
        return id != null && "minecraft".equals(id.getNamespace());
    }

    public static long maxCraftable(StackKey target, Map<StackKey, Long> stock) {
        return maxCraftable(target, stock, 9999L);
    }

    public static long maxCraftable(StackKey target, Map<StackKey, Long> stock, long cap) {
        cap = Math.max(1L, cap);
        if (!fits(target, 1L, stock)) {
            return 0L;
        }

        long low = 1L;
        while (low < cap) {
            long next = Math.min(cap, low * 2L);
            if (!fits(target, next, stock)) {
                break;
            }
            low = next;
            if (low >= cap) {
                break;
            }
        }

        long high = Math.min(cap, low * 2L);
        while (low < high) {
            long middle = low + (high - low + 1L) / 2L;
            if (fits(target, middle, stock)) {
                low = middle;
            } else {
                high = middle - 1L;
            }
        }
        return low;
    }

    @Nullable
    private static Result checkWithin(StackKey target, long amount, Map<StackKey, Long> stock,
                                      int budget, int candidates, long millis) {
        long previous = checkDeadline;
        long deadline = clock() + millis * 1000000L;
        checkDeadline = deadline;
        try {
            Result result = check(target, amount, stock, budget, candidates);
            return result.truncated() && clock() > deadline ? null : result;
        } finally {
            checkDeadline = previous;
        }
    }

    @Nullable
    public static Boolean fitsWithin(StackKey target, long amount, Map<StackKey, Long> stock, long millis) {
        if (SimTask.parked()) {
            return null;
        }

        Result result = checkWithin(target, amount, stock, 15000, QUICK_CANDIDATES, millis);
        if (result == null) {
            return null;
        }
        return result.isOk() && !result.steps().isEmpty()
                ? verifyPlan(result.steps(), stock).isEmpty() : result.isOk();
    }

    @Nullable
    public static Result reviewWithin(StackKey target, long amount, Map<StackKey, Long> stock, long millis) {
        if (SimTask.parked()) {
            return null;
        }

        Result result = checkWithin(target, amount, stock, BUDGET, MAX_CANDIDATES, millis);
        if (result != null && result.isOk() && !result.steps().isEmpty()) {
            Map<StackKey, Long> missing = verifyPlan(result.steps(), stock);
            return missing.isEmpty() ? result : new Result(false, missing, List.of(), false, false);
        }
        return result;
    }

    private static boolean fits(StackKey target, long amount, Map<StackKey, Long> stock) {
        Result result = check(target, amount, stock, 15000, QUICK_CANDIDATES);
        return result.isOk() && !result.steps().isEmpty()
                ? verifyPlan(result.steps(), stock).isEmpty() : result.isOk();
    }

    public static void beginPass(@Nullable Map<StackKey, Long> snapshot) {
        if (SimTask.parked()) {
            return;
        }

        lastStock = snapshot;
        long stamp = stampOf(snapshot);
        if (stamp != passStamp) {
            passStamp = stamp;
            passStock = stockOf(snapshot);
        }

        if (passStamp == sweepStamp) {
            return;
        }

        long now = Util.getMillis();
        if (now - lastSweep < SWEEP_MILLIS) {
            if (now - lastSweep < NEW_TYPE_MILLIS || now - lastTypeProbe < NEW_TYPE_MILLIS) {
                return;
            }

            lastTypeProbe = now;
            if (!hasNewTypes()) {
                return;
            }
        }

        lastSweep = now;
        markStale(now);
    }

    private static boolean hasNewTypes() {
        for (Entry<StackKey, Long> entry : passStock.entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0L && !sweepStock.containsKey(entry.getKey())) {
                return true;
            }
        }
        return false;
    }

    public static void sweepSoon() {
        lastSweep = 0L;
        lastTypeProbe = 0L;
    }

    private static void markStale(long now) {
        HashSet<StackKey> gone = null;
        for (Entry<StackKey, Long> entry : sweepStock.entrySet()) {
            if (passStock.getOrDefault(entry.getKey(), 0L) < entry.getValue()) {
                if (gone == null) {
                    gone = new HashSet<>(8);
                }
                gone.add(entry.getKey());
            }
        }

        boolean brandNew = false;
        if (gone == null) {
            for (StackKey key : passStock.keySet()) {
                if (!sweepStock.containsKey(key)) {
                    brandNew = true;
                    break;
                }
            }
        }

        sweepStamp = passStamp;
        sweepStock = passStock;
        if (gone == null) {
            if (!brandNew && now - lastSlowSweep < SLOW_SWEEP_MILLIS) {
                return;
            }

            lastSlowSweep = now;
            for (Entry<StackKey, Boolean> entry : ONE_CACHE.entrySet()) {
                if (!entry.getValue()) {
                    STALE.add(entry.getKey());
                    RESUME.remove(entry.getKey());
                }
            }
            return;
        }

        for (Entry<StackKey, Boolean> entry : ONE_CACHE.entrySet()) {
            if (Boolean.TRUE.equals(entry.getValue())) {
                Set<StackKey> used = USED.get(entry.getKey());
                if (used == null || intersects(used, gone)) {
                    STALE.add(entry.getKey());
                    RESUME.remove(entry.getKey());
                }
            }
        }
        lastSlowSweep = now;
    }

    private static boolean intersects(Set<StackKey> left, Set<StackKey> right) {
        Set<StackKey> small = left.size() <= right.size() ? left : right;
        Set<StackKey> large = small == left ? right : left;
        for (StackKey key : small) {
            if (large.contains(key)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static Boolean ask(StackKey key) {
        if (key == null) {
            return null;
        }

        Boolean cached = ONE_CACHE.get(key);
        if (cached != null && !STALE.contains(key)) {
            return cached;
        }

        if (DEEP.contains(key) || waitingAfterGiveUp(key)) {
            return cached;
        }

        if (WANTED.size() < 8192) {
            WANTED.add(key);
        }
        return cached;
    }

    private static boolean waitingAfterGiveUp(StackKey key) {
        long[] gaveUp = GAVE_UP.get(key);
        return gaveUp != null && Util.getMillis() < gaveUp[0];
    }

    private static boolean holds(Result result) {
        if (!result.isOk()) {
            return false;
        }
        return result.steps().isEmpty() || verifyPlan(result.steps(), passStock).isEmpty();
    }

    public static void focus(@Nullable String text) {
        String value = text == null ? "" : text;
        if (!value.equals(focused)) {
            focused = value;
            WANTED.clear();
        }
    }

    @Nullable
    public static Map<StackKey, Long> known() {
        Map<StackKey, Long> stock = lastStock;
        if (stock == null) {
            return null;
        }

        try {
            return stock.isEmpty() ? null : stock;
        } catch (Throwable error) {
            return null;
        }
    }

    public static void step(@Nullable Map<StackKey, Long> snapshot, long nanos) {
        step(snapshot, nanos, true);
    }

    public static void step(@Nullable Map<StackKey, Long> snapshot, long nanos, boolean thorough) {
        if (snapshot == null || nanos <= 0L) {
            return;
        }

        if (deepTask != null) {
            if (thorough) {
                stepDeep();
            } else {
                cancelDeep();
            }
            return;
        }

        if (SimTask.parked()) {
            return;
        }

        RecipeBook book = AnalysisManager.get().book();
        if (book == null) {
            return;
        }

        beginPass(snapshot);
        long until = System.nanoTime() + nanos;
        while (!WANTED.isEmpty() && System.nanoTime() < until) {
            Iterator<StackKey> iterator = WANTED.iterator();
            StackKey key = iterator.next();
            iterator.remove();
            computeOne(key);
        }

        if (thorough && !DEEP.isEmpty() && System.nanoTime() < until && System.nanoTime() >= deepPauseUntil) {
            startDeep();
        } else {
            while (System.nanoTime() < until && backgroundOne(book)) {
            }
        }
    }

    private static void computeOne(StackKey key) {
        long start = System.nanoTime();
        if (surelyImpossible(key, passStock)) {
            note(start, key);
            statProof++;
            STALE.remove(key);
            DEEP.remove(key);
            DEEP_SEEN.remove(key);
            RESUME.remove(key);
            GAVE_UP.remove(key);
            answer(key, false);
            USED.remove(key);
            return;
        }

        QueryWatch.begin(key, start + 3000000L);
        Result result;
        try {
            result = checkTimed(key, 1L, passStock, QUICK_BUDGET, QUICK_CANDIDATES, QUICK_MILLIS);
        } finally {
            QueryWatch.end();
        }

        note(start, key);
        STALE.remove(key);
        if (!result.truncated() || result.isOk()) {
            GAVE_UP.remove(key);
        }

        if (holds(result)) {
            DEEP.remove(key);
            answer(key, true);
            noteUsed(key, result);
        } else if (result.isOk() || result.truncated()) {
            DEEP.add(key);
        } else {
            answer(key, false);
            USED.remove(key);
        }
    }

    private static void proofReset() {
        SURE_NOT.clear();
        MAYBE.clear();
        NO_PROOF.clear();
        proofKeys = Set.of();
        proofKinds = Set.of();
        proofStock = null;
    }

    private static List<SccRecipe> usableFor(StackKey key, RecipeBook book) {
        List<SccRecipe> cached = USABLE.get(key);
        if (cached != null) {
            return cached;
        }

        List<SccRecipe> recipes = book.recipesFor(key);
        ArrayList<SccRecipe> runnable = new ArrayList<>(recipes.size());
        for (SccRecipe recipe : recipes) {
            if (executable(recipe, book)) {
                runnable.add(recipe);
            }
        }

        cached = List.copyOf(runnable);
        USABLE.put(key, cached);
        return cached;
    }

    private static boolean otherSource(StackKey key, RecipeBook book, CraftingPlan plan) {
        if (routed(key) != null) {
            return true;
        }
        if (CalcSettings.get().recipeOverride(key) != null) {
            return true;
        }
        if (netRules.preferredRecipe(key) != null) {
            return true;
        }
        if (Ae2Book.canCraft(key)) {
            return true;
        }
        return !customFor(key, book).isEmpty() || book.recipesFor(key).isEmpty() && plan.bestRecipe(key) != null;
    }

    private static List<StackKey> proofOptions(ItemGraph.Child child, ItemGraph graph) {
        if (child.key() == null) {
            return List.of(child.item());
        }

        List<StackKey> base = graph.baseOptionsOf(child.key());
        List<StackKey> options = graph.optionsOf(child.key());
        ArrayList<StackKey> result = new ArrayList<>(1 + base.size() + options.size());
        result.add(child.item());
        result.addAll(base);
        result.addAll(options);
        return result;
    }

    private static boolean proofRuns(SccRecipe recipe, ItemGraph graph, RecipeBook book, Set<StackKey> proven) {
        if (CraftStep.isExternal(recipe.typeId())) {
            return true;
        }

        List<ItemGraph.Child> children = graph.childrenOf(recipe);
        if (children.isEmpty()) {
            return recipe.fluidOnly() && !fluidsOf(recipe).isEmpty() || book.chemOnly(recipe);
        }

        HashSet<StackKey> chemicals = null;
        for (RecipeBook.ChemicalInput input : book.chemicalInputsOf(recipe.id())) {
            if (chemicals == null) {
                chemicals = new HashSet<>();
            }
            chemicals.addAll(input.items());
        }

        for (ItemGraph.Child child : children) {
            if (chemicals != null && chemicals.contains(child.item())) {
                continue;
            }
            if (!child.consumed() && proofKinds.contains(child.item().item())) {
                continue;
            }
            if (child.consumed() && proofKinds.contains(child.item().item()) && carriesData(recipe)) {
                continue;
            }

            boolean found = false;
            for (StackKey option : proofOptions(child, graph)) {
                if (proven.contains(option)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private static boolean surelyImpossible(StackKey target, Map<StackKey, Long> stock) {
        if (target == null || stock == null) {
            return false;
        }

        AnalysisManager manager = AnalysisManager.get();
        RecipeBook book = manager.book();
        ItemGraph graph = manager.graph();
        CraftingPlan plan = manager.plan();
        if (book == null || graph == null || plan == null) {
            return false;
        }

        if (stock != proofStock) {
            HashSet<StackKey> keys = new HashSet<>(stock.size() * 2);
            for (Entry<StackKey, Long> entry : stock.entrySet()) {
                if (entry.getValue() != null && entry.getValue() > 0L) {
                    keys.add(entry.getKey());
                }
            }

            if (!keys.equals(proofKeys)) {
                SURE_NOT.clear();
                MAYBE.clear();
                NO_PROOF.clear();
                proofKeys = keys;
                HashSet<Item> kinds = new HashSet<>(keys.size() * 2);
                for (StackKey key : keys) {
                    kinds.add(key.item());
                }
                proofKinds = kinds;
            }
            proofStock = stock;
        }

        if (SURE_NOT.contains(target)) {
            return true;
        }

        if (MAYBE.contains(target) || NO_PROOF.contains(target) || proofKeys.contains(target)) {
            return false;
        }

        long deadline = System.nanoTime() + PROOF_NANOS;
        HashMap<StackKey, List<SccRecipe>> sources = new HashMap<>();
        HashSet<StackKey> proven = new HashSet<>();
        HashSet<StackKey> visited = new HashSet<>();
        ArrayDeque<StackKey> queue = new ArrayDeque<>();
        queue.add(target);
        visited.add(target);
        int edges = 0;
        while (!queue.isEmpty()) {
            StackKey key = queue.poll();
            if (proofKeys.contains(key) || MAYBE.contains(key) || otherSource(key, book, plan)) {
                proven.add(key);
            } else if (!SURE_NOT.contains(key)) {
                if (visited.size() > PROOF_ITEMS || edges > PROOF_EDGES || System.nanoTime() > deadline) {
                    NO_PROOF.add(target);
                    return false;
                }

                List<SccRecipe> recipes = usableFor(key, book);
                sources.put(key, recipes);
                for (SccRecipe recipe : recipes) {
                    for (ItemGraph.Child child : graph.childrenOf(recipe)) {
                        for (StackKey option : proofOptions(child, graph)) {
                            edges++;
                            if (option != null && visited.add(option)) {
                                queue.add(option);
                            }
                        }
                    }
                }
            }
        }

        boolean changed = true;
        while (changed) {
            changed = false;
            if (System.nanoTime() > deadline) {
                NO_PROOF.add(target);
                return false;
            }

            for (Entry<StackKey, List<SccRecipe>> entry : sources.entrySet()) {
                if (proven.contains(entry.getKey())) {
                    continue;
                }

                for (SccRecipe recipe : entry.getValue()) {
                    if (proofRuns(recipe, graph, book, proven)) {
                        proven.add(entry.getKey());
                        changed = true;
                        break;
                    }
                }
            }
        }

        for (StackKey key : sources.keySet()) {
            if (proven.contains(key)) {
                MAYBE.add(key);
            } else {
                SURE_NOT.add(key);
            }
        }
        return !proven.contains(target);
    }

    private static void noteUsed(StackKey key, Result result) {
        if (USED.size() > USED_MAX && !USED.containsKey(key)) {
            return;
        }

        HashSet<StackKey> used = new HashSet<>(4);
        used.add(key);
        for (CraftStep step : result.steps()) {
            for (CraftStep.Ing input : step.inputs()) {
                if (input.consumed()) {
                    used.add(input.item());
                }
            }

            for (CraftStep.Chem chemical : step.chemicals()) {
                StackKey chemicalKey = SubstanceItem.chemicalKey(chemical.id());
                if (chemicalKey != null) {
                    used.add(chemicalKey);
                }
            }
        }
        USED.put(key, used);
    }

    private static boolean backgroundOne(RecipeBook book) {
        int size = book.craftableItems().size();
        if (size != scanSize) {
            scanList = new ArrayList<>(book.craftableItems());
            scanSize = size;
            scanAt = 0;
            USABLE.clear();
            proofReset();
        }

        while (scanAt < scanList.size()) {
            StackKey key = scanList.get(scanAt++);
            if ((!ONE_CACHE.containsKey(key) || STALE.contains(key)) && !waitingAfterGiveUp(key)) {
                computeOne(key);
                return true;
            }
        }

        Iterator<StackKey> stale = STALE.iterator();
        while (devOldCatchUp == 0 && stale.hasNext()) {
            StackKey key = stale.next();
            stale.remove();
            if (!DEEP.contains(key) && !waitingAfterGiveUp(key)) {
                computeOne(key);
                return true;
            }
        }
        return false;
    }

    private static int resumeAt(StackKey key, int candidates) {
        int[] resume = RESUME.get(key);
        return resume != null && resume[0] == candidates ? Math.max(0, Math.min(resume[1], candidates)) : 0;
    }

    private static void noteResume(StackKey key, int candidates, int next) {
        if (next >= candidates) {
            RESUME.remove(key);
        } else {
            RESUME.put(key, new int[]{candidates, next});
        }
    }

    public static boolean deepOnly() {
        return deepTask != null && SimTask.parked();
    }

    private static void startDeep() {
        Iterator<StackKey> iterator = DEEP.iterator();
        if (!iterator.hasNext()) {
            return;
        }

        StackKey key = iterator.next();
        iterator.remove();
        int round = DEEP_SEEN.getOrDefault(key, 0);
        long cap = deepCapFor(round);
        Map<StackKey, Long> stock = passStock;
        deepItem = key;
        deepBusy = 0L;
        deepTask = new SimTask<>("craftable " + name(key), () -> {
            long begin = clock();
            try {
                return checkTimed(key, 1L, stock, DEEP_BUDGET << Math.min(round, 2), DEEP_CANDIDATES, cap);
            } finally {
                deepBusy = clock() - begin;
            }
        });
        stepDeep();
    }

    private static void stepDeep() {
        SimTask<Result> task = deepTask;
        if (task != null && task.step(DEEP_SLICE_NANOS)) {
            finishDeep(task);
        }
    }

    private static void cancelDeep() {
        SimTask<Result> task = deepTask;
        if (task != null) {
            task.cancel();
            finishDeep(task);
        }
    }

    private static void finishDeep(SimTask<Result> task) {
        StackKey key = deepItem;
        deepTask = null;
        deepItem = null;
        if (key == null) {
            return;
        }

        Result result = task.result();
        if (result == null) {
            if (task.error() != null) {
                SccLog.caught("craftable", "thorough check", task.error());
            } else {
                DEEP.add(key);
            }
            return;
        }

        statDeep++;
        long busy = deepBusy;
        deepPauseUntil = System.nanoTime() + ClientBudget.screenPause(Math.min(busy, DEEP_SLICE_NANOS));
        noteTook(busy, key);
        if (!result.isOk() && result.truncated()) {
            int round = DEEP_SEEN.merge(key, 1, Integer::sum);
            if (round < DEEP_TRIES) {
                DEEP.add(key);
                return;
            }

            DEEP_SEEN.remove(key);
            RESUME.remove(key);
            answer(key, null);
            USED.remove(key);
            STALE.remove(key);
            statGiveUps++;
            long[] gaveUp = GAVE_UP.get(key);
            int tries = gaveUp == null ? 1 : (int) gaveUp[1] + 1;
            long wait = Math.min(GAVE_UP_MAX_MILLIS, GAVE_UP_FIRST_MILLIS << Math.min(tries - 1, 8));
            GAVE_UP.put(key, new long[]{Util.getMillis() + wait, tries});
            if (tries == 1 && giveUpLogged < 50) {
                giveUpLogged++;
                SccLog.warn("craftable", name(key)
                        + ": check keeps aborting, not listed as craftable for now. the order window decides. next try in "
                        + wait / 1000L + " s at the earliest.");
            } else {
                SccLog.debug("craftable", name(key) + ": still aborting (round " + tries + "), next try in "
                        + wait / 1000L + " s");
            }
            return;
        }

        GAVE_UP.remove(key);
        DEEP_SEEN.remove(key);
        RESUME.remove(key);
        boolean held = holds(result);
        answer(key, held);
        if (held) {
            noteUsed(key, result);
        } else {
            USED.remove(key);
        }

        STALE.remove(key);
        if (result.isOk() && !held && deepLogged < 200) {
            deepLogged++;
            SccLog.info("craftable", name(key) + ": plan does not hold step by step (missing "
                    + verifyPlan(result.steps(), passStock).size() + " input(s)), not listed as craftable");
        }

        if (held && deepLogged < 200) {
            deepLogged++;
            SccLog.info("craftable", name(key) + ": quick check gave up, the thorough one works");
        }
    }

    private static void note(long start, StackKey key) {
        noteTook(System.nanoTime() - start, key);
    }

    private static void noteTook(long nanos, StackKey key) {
        ClientBudget.noteCraft(nanos);
        statQueries++;
        statNanos += nanos;
        if (nanos > statMax) {
            statMax = nanos;
        }

        if (nanos > 20000000L) {
            statOver20++;
        }

        if (nanos > 45000000L && slowLogged < 10) {
            slowLogged++;
            SccLog.warn("tick", "craftability query for " + name(key) + " took " + nanos / 1000000L
                    + " ms - that is too long, the time limit did not take hold.");
        }
    }

    public static String devStats(boolean reset) {
        long elapsed = Math.max(1L, System.nanoTime() - statSince);
        String text = String.format(Locale.ROOT,
                "%d queries (%d deep), %d ms total = %.1f %% of %d s wall time, longest %d ms, %d over 20 ms, %d given up, %d proven impossible; pending stale %d, deep %d, wanted %d, scan %d/%d; list builds %d (%.1f/s), answer generation %d",
                statQueries, statDeep, statNanos / 1000000L, 100.0 * statNanos / elapsed,
                elapsed / 1000000000L, statMax / 1000000L, statOver20, statGiveUps, statProof,
                STALE.size(), DEEP.size(), WANTED.size(), scanAt, scanList.size(),
                devListBuilds, devListBuilds * 1.0E9 / elapsed, answerGeneration)
                + String.format(Locale.ROOT, ", %.1f ms building", devListNanos / 1000000.0)
                + "; craftable yes " + ONE_CACHE.values().stream().filter(Boolean.TRUE::equals).count();
        if (reset) {
            statProof = 0L;
            statGiveUps = 0L;
            statDeep = 0L;
            statOver20 = 0L;
            statMax = 0L;
            statNanos = 0L;
            statQueries = 0L;
            devListBuilds = 0;
            devListNanos = 0L;
            statSince = System.nanoTime();
        }
        return text;
    }

    public static String devCompare(StackKey target, Map<StackKey, Long> stock) {
        Result quick = checkTimed(target, 1L, stock, QUICK_BUDGET, QUICK_CANDIDATES, 0L);
        Result deep = checkTimed(target, 1L, stock, 160000, DEEP_CANDIDATES, 0L);
        Result review = review(target, 1L, stock);
        return "ask=" + ask(target) + " gaveUp=" + GAVE_UP.containsKey(target)
                + " | quick ok=" + quick.isOk() + " trunc=" + quick.truncated()
                + " verify=" + (quick.isOk() ? verifyPlan(quick.steps(), stock) : "-")
                + " | deep ok=" + deep.isOk() + " trunc=" + deep.truncated()
                + " verify=" + (deep.isOk() ? verifyPlan(deep.steps(), stock) : "-")
                + " | tooltip ok=" + review.isOk() + " trunc=" + review.truncated()
                + " missing=" + review.missing();
    }

    public static boolean hasPending() {
        return !DEEP.isEmpty() || !WANTED.isEmpty() || deepTask != null;
    }

    public static boolean devOldPending() {
        return !STALE.isEmpty() || !DEEP.isEmpty() || !WANTED.isEmpty() || scanAt < scanList.size();
    }

    public static void invalidate() {
        exclusive("caches reset");
        cancelDeep();
        ONE_CACHE.clear();
        answerGeneration++;
        for (Map<StackKey, Integer> cache : REACH_CACHE) {
            cache.clear();
        }
        reachStock = null;
        USED.clear();
        DEEP_SEEN.clear();
        RESUME.clear();
        GAVE_UP.clear();
        USABLE.clear();
        proofReset();
        DETOUR.clear();
        LOOP.clear();
        STALE.clear();
        DEEP.clear();
        WANTED.clear();
        scanList = List.of();
        scanSize = -1;
        scanAt = 0;
        focused = "";
        deepLogged = 0;
        passStock = Map.of();
        passStamp = Long.MIN_VALUE;
        sweepStock = Map.of();
        sweepStamp = Long.MIN_VALUE;
        lastSweep = 0L;
        lastSlowSweep = 0L;
    }

    private static Map<StackKey, Long> one(StackKey key, long amount) {
        LinkedHashMap<StackKey, Long> map = new LinkedHashMap<>();
        map.put(key, amount);
        return map;
    }

    private static Map<StackKey, Long> one(StackKey key, long amount, Deque<StackKey> path) {
        if (!BLAME.containsKey(key) && !path.isEmpty() && BLAME.size() < 64) {
            ArrayList<StackKey> chain = new ArrayList<>(path);
            Collections.reverse(chain);
            BLAME.put(key, List.copyOf(chain));
        }
        return one(key, amount);
    }

    private static long total(Map<StackKey, Long> map) {
        long total = 0L;
        for (long value : map.values()) {
            total += value;
        }
        return total;
    }

    private static long mul(long left, long right) {
        if (left <= 0L || right <= 0L) {
            return 0L;
        }

        long product = left * right;
        return product / right != left ? 2305843009213693951L : product;
    }

    static {
        for (int index = 0; index <= REACH_DEPTH; index++) {
            REACH_CACHE[index] = new HashMap<>();
        }
        focused = "";
        WANTED = new LinkedHashSet<>();
        SURE_NOT = new HashSet<>();
        MAYBE = new HashSet<>();
        NO_PROOF = new HashSet<>();
        proofKeys = Set.of();
        proofKinds = Set.of();
        scanList = List.of();
        scanSize = -1;
        RESUME = new HashMap<>();
        DEEP = new LinkedHashSet<>();
        GAVE_UP = new HashMap<>();
        statSince = System.nanoTime();
    }

    private record Container(StackKey empty, List<StackKey> filled, int perRun) {
    }

    private record Loaded(StackKey first, long taken) {
    }

    public record Result(
            boolean ok,
            Map<StackKey, Long> missing,
            List<CraftStep> steps,
            boolean truncated,
            boolean needsMachine,
            Map<StackKey, String> machines,
            Map<StackKey, Long> reused
    ) {
        public Result {
            reused = reused == null ? Map.of() : reused;
        }

        public Result(boolean ok, Map<StackKey, Long> missing, List<CraftStep> steps, boolean truncated,
                      boolean needsMachine, Map<StackKey, String> machines) {
            this(ok, missing, steps, truncated, needsMachine, machines, Map.of());
        }

        public Result(boolean ok, Map<StackKey, Long> missing, List<CraftStep> steps) {
            this(ok, missing, steps, false, false, Map.of());
        }

        public Result(boolean ok, Map<StackKey, Long> missing, List<CraftStep> steps, boolean truncated) {
            this(ok, missing, steps, truncated, false, Map.of());
        }

        public Result(boolean ok, Map<StackKey, Long> missing, List<CraftStep> steps, boolean truncated,
                      boolean needsMachine) {
            this(ok, missing, steps, truncated, needsMachine, Map.of());
        }

        public boolean isOk() {
            return ok;
        }
    }

    public record Row(int indent, String text, Tone tone, @Nullable StackKey icon, List<StackKey> icons) {
        public Row(int indent, String text, Tone tone) {
            this(indent, text, tone, null, List.of());
        }

        public Row(int indent, String text, Tone tone, @Nullable StackKey icon) {
            this(indent, text, tone, icon, List.of());
        }
    }

    private static final class Sim {
        final Map<StackKey, Long> stock;
        final List<CraftStep> steps;
        final Map<String, Long> chemUsed;
        final Map<String, Long> fluidUsed = new HashMap<>();
        long taken;
        Map<StackKey, Long> saved = Map.of();

        Sim(Map<StackKey, Long> stock, List<CraftStep> steps) {
            this(stock, steps, new HashMap<>());
        }

        Sim(Map<StackKey, Long> stock, List<CraftStep> steps, Map<String, Long> chemUsed) {
            this.stock = stock;
            this.steps = steps;
            this.chemUsed = chemUsed;
        }

        Sim copy() {
            Sim copy = new Sim(stock instanceof StockLayer layer ? layer.copy() : new HashMap<>(stock),
                    new ArrayList<>(steps), new HashMap<>(chemUsed));
            copy.taken = taken;
            copy.fluidUsed.putAll(fluidUsed);
            copy.saved = saved.isEmpty() ? Map.of() : new LinkedHashMap<>(saved);
            return copy;
        }

        void adopt(Sim other) {
            if (!(stock instanceof StockLayer layer && layer.adopt(other.stock))) {
                stock.clear();
                stock.putAll(other.stock);
            }
            steps.clear();
            steps.addAll(other.steps);
            chemUsed.clear();
            chemUsed.putAll(other.chemUsed);
            taken = other.taken;
            fluidUsed.clear();
            fluidUsed.putAll(other.fluidUsed);
            saved = other.saved.isEmpty() ? Map.of() : new LinkedHashMap<>(other.saved);
        }
    }

    public enum Tone {
        TITLE,
        TEXT,
        MUTED,
        GOOD,
        BAD,
        WARN,
        ACCENT
    }
}
