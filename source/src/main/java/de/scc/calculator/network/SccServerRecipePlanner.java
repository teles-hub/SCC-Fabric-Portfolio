package de.scc.calculator.network;

import de.scc.calculator.api.SccNetwork;
import de.scc.calculator.api.SccRecipeProviders;
import de.scc.calculator.calc.CalcResult;
import de.scc.calculator.calc.CalcSettings;
import de.scc.calculator.calc.CalculationEngine;
import de.scc.calculator.calc.CraftingPlan;
import de.scc.calculator.calc.ItemGraph;
import de.scc.calculator.calc.LevelRecipeSource;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Builds bounded, server-authoritative craft plans using the connected network's stock snapshot. */
public final class SccServerRecipePlanner {
    public static final int MAX_RECIPES_PER_REQUEST = 8_192;
    public static final int MAX_ORDER_LIST_TARGETS = 16;
    private static final int SCAN_CHUNK = 256;
    private static final int MAX_SCAN_CHUNKS = MAX_RECIPES_PER_REQUEST / SCAN_CHUNK;
    private static final long RESERVE_NANOS = 250_000_000L;
    private static final long MAX_COOLDOWN_NANOS = 1_000_000_000L;

    /**
     * Server-thread gate for synchronous planning: one plan at a time, and the
     * next one only starts after a cooldown proportional to the last run, so
     * planning stays at or below ~50% of the server thread. Nested work (one
     * batch line inside a plan) shares the outer reservation and stops once it
     * is spent. Moving the planning off the server thread entirely is deferred.
     */
    private static long nextAllowedNanos;
    private static long planningDeadlineNanos;
    private static int planningDepth;

    private SccServerRecipePlanner() { }

    /** Claims one planning slot; false means the previous plan is still cooling down. */
    private static boolean claimBudget() {
        long now = System.nanoTime();
        if (planningDepth > 0) {
            if (now >= planningDeadlineNanos) return false;
            planningDepth++;
            return true;
        }
        if (now < nextAllowedNanos) return false;
        planningDepth = 1;
        planningDeadlineNanos = now + RESERVE_NANOS;
        nextAllowedNanos = planningDeadlineNanos;
        return true;
    }

    /** Ends one claim; the outermost one sets the cooldown from the elapsed time. */
    private static void releaseBudget(long startedNanos) {
        if (planningDepth == 0 || --planningDepth > 0) return;
        long now = System.nanoTime();
        long elapsed = now - startedNanos;
        planningDeadlineNanos = 0L;
        nextAllowedNanos = now + Math.min(MAX_COOLDOWN_NANOS, Math.max(RESERVE_NANOS, elapsed));
    }

    public static Outcome plan(ServerLevel level, BlockPos terminalPos, String encodedTarget,
                               long amount, UUID owner) {
        if (level == null || terminalPos == null || owner == null) return Outcome.failure("job_invalid");
        if (level.isClientSide || amount < 1L || amount > SccCraftJobQueue.MAX_AMOUNT) {
            return Outcome.failure("job_invalid");
        }
        StackKey target = StackKey.decode(encodedTarget);
        if (target == null) return Outcome.failure("job_invalid");
        long started = System.nanoTime();
        if (!claimBudget()) return Outcome.failure("job_providers_busy");
        try {
            Prepared prepared = prepare(level, terminalPos);
            if (prepared.failure() != null) return Outcome.failure(prepared.failure());
            return planPrepared(prepared, target, amount, owner);
        } finally {
            releaseBudget(started);
        }
    }

    /**
     * Plans a bounded saved order list after scanning the recipe book only once.
     * Jobs remain plans, not reservations: the future scheduler must revalidate
     * and transactionally acquire inputs before dispatching any machine step.
     */
    public static BatchOutcome planOrderList(ServerLevel level, BlockPos terminalPos,
                                             String listId, UUID owner) {
        if (level == null || terminalPos == null || owner == null || listId == null || listId.isBlank()) {
            return BatchOutcome.failure("order_plan_invalid");
        }
        if (level.isClientSide || !level.hasChunkAt(terminalPos)
                || !(level.getBlockEntity(terminalPos) instanceof SccTerminalBlockEntity terminal)) {
            return BatchOutcome.failure("order_plan_unavailable");
        }
        OrderBook.OrderList order = terminal.orderBook().byId(listId);
        if (order == null || order.lines().isEmpty()) return BatchOutcome.failure("order_plan_not_found");
        if (order.lines().size() > MAX_ORDER_LIST_TARGETS) {
            return BatchOutcome.failure("order_plan_limit");
        }

        long started = System.nanoTime();
        if (!claimBudget()) return BatchOutcome.failure("job_providers_busy");
        try {
            Prepared prepared = prepare(level, terminalPos);
            if (prepared.failure() != null) return BatchOutcome.failure(prepared.failure());
            return planLinesPrepared(prepared, order.lines(), owner);
        } finally {
            releaseBudget(started);
        }
    }

    /**
     * Plans several target lines after scanning the recipe book once. The
     * order-book plan batch uses this instead of preparing per line; the
     * saved-list path shares the same bounded loop.
     */
    public static BatchOutcome planLines(ServerLevel level, BlockPos terminalPos,
                                         List<OrderBook.Line> lines, UUID owner) {
        if (level == null || terminalPos == null || owner == null || lines == null || lines.isEmpty()) {
            return BatchOutcome.failure("order_plan_invalid");
        }
        if (level.isClientSide || !level.hasChunkAt(terminalPos)
                || !(level.getBlockEntity(terminalPos) instanceof SccTerminalBlockEntity)) {
            return BatchOutcome.failure("order_plan_unavailable");
        }
        if (lines.size() > OrderBook.MAX_BATCH) {
            return BatchOutcome.failure("order_plan_limit");
        }
        long started = System.nanoTime();
        if (!claimBudget()) return BatchOutcome.failure("job_providers_busy");
        try {
            Prepared prepared = prepare(level, terminalPos);
            if (prepared.failure() != null) return BatchOutcome.failure(prepared.failure());
            return planLinesPrepared(prepared, lines, owner);
        } finally {
            releaseBudget(started);
        }
    }

    /** Shared bounded loop: one recipe-book snapshot, one job per validated target. */
    private static BatchOutcome planLinesPrepared(Prepared prepared, List<OrderBook.Line> lines, UUID owner) {
        SccTerminalBlockEntity terminal = prepared.terminal();
        int created = 0;
        int skipped = 0;
        int failed = 0;
        for (OrderBook.Line line : lines) {
            if (terminal.craftJobs().hasActiveTarget(line.key())) {
                skipped++;
                continue;
            }
            StackKey target = StackKey.decode(line.key());
            if (target == null) {
                failed++;
                continue;
            }
            Outcome outcome = planPrepared(prepared, target, line.amount(), owner);
            if (outcome.successful()) created++;
            else {
                failed++;
                // Budget spent: stop here instead of failing every remaining line.
                if ("job_providers_busy".equals(outcome.status())) break;
            }
        }
        if (created > 0) terminal.setChanged();
        String status = created > 0 && failed == 0 ? "order_plan_created"
                : created > 0 ? "order_plan_partial"
                : skipped > 0 && failed == 0 ? "order_plan_already_active" : "order_plan_failed";
        return new BatchOutcome(status, created, skipped, failed);
    }

    /**
     * Plans only the deficit of a top-up reserve list. The planner already seeds
     * calculations with live network stock, so the full target amount is passed
     * on purpose: existing stock covers part of the demand before any craft step
     * is emitted. Never load chunks or bypass the normal job queue here.
     */
    public static BatchOutcome planReserve(ServerLevel level, BlockPos terminalPos,
                                           OrderBook.OrderList order, UUID owner) {
        if (level == null || terminalPos == null || order == null || owner == null
                || !order.topUp() || order.lines().isEmpty()) {
            return BatchOutcome.failure("reserve_invalid");
        }
        if (level.isClientSide || !level.hasChunkAt(terminalPos)
                || !(level.getBlockEntity(terminalPos) instanceof SccTerminalBlockEntity terminal)) {
            return BatchOutcome.failure("reserve_unavailable");
        }
        if (order.lines().size() > MAX_ORDER_LIST_TARGETS) {
            return BatchOutcome.failure("reserve_limit");
        }
        long started = System.nanoTime();
        if (!claimBudget()) return BatchOutcome.failure("job_providers_busy");
        try {
            Prepared prepared = prepare(level, terminalPos);
            if (prepared.failure() != null) return BatchOutcome.failure(prepared.failure());

            int created = 0;
            int skipped = 0;
            int failed = 0;
            for (OrderBook.Line line : order.lines()) {
                StackKey target = StackKey.decode(line.key());
                if (target == null) {
                    failed++;
                    continue;
                }
                if (SccNetwork.count(prepared.view(), target) >= line.amount()
                        || terminal.craftJobs().hasActiveTarget(line.key())) {
                    skipped++;
                    continue;
                }
                Outcome outcome = planPrepared(prepared, target, line.amount(), owner);
                if (outcome.successful()) created++;
                else if ("job_already_active".equals(outcome.status())) skipped++;
                else failed++;
            }
            if (created > 0) terminal.setChanged();
            String status = created > 0 && failed == 0 ? "reserve_created"
                    : created > 0 ? "reserve_partial"
                    : skipped > 0 && failed == 0 ? "reserve_already_stock" : "reserve_failed";
            return new BatchOutcome(status, created, skipped, failed);
        } finally {
            releaseBudget(started);
        }
    }

    /**
     * Starts a bounded reserve pass. Unlike the synchronous {@link #planReserve}
     * entry point used by requester devices, this overload converts at most
     * {@code recipeBudget} recipes and returns a resumable session that
     * {@link #advanceReserve} drives from the server ticker.
     */
    public static ReservePlan planReserve(ServerLevel level, BlockPos terminalPos,
                                          OrderBook.OrderList order, UUID owner, int recipeBudget) {
        if (level == null || terminalPos == null || order == null || owner == null
                || !order.topUp() || order.lines().isEmpty()) return null;
        if (level.isClientSide || !level.hasChunkAt(terminalPos)
                || !(level.getBlockEntity(terminalPos) instanceof SccTerminalBlockEntity)) return null;
        if (order.lines().size() > MAX_ORDER_LIST_TARGETS) return null;
        SccNetworkView view = SccNetworkCache.view(level, terminalPos);
        if (view.truncated() || !view.online() || !view.terminals().contains(terminalPos)
                || view.storageCount() == 0 || view.itemStorageCount() == 0) return null;
        if (!SccRecipeProviders.allReady()) return null;
        LevelRecipeSource.Scan scan = new LevelRecipeSource.Scan(level);
        if (scan.total() > MAX_RECIPES_PER_REQUEST) return null;
        ReservePlan plan = new ReservePlan(terminalPos, order.id(), owner,
                List.copyOf(order.lines()), scan, view.nodeCount(), view.storageCount());
        advanceReserve(level, plan, recipeBudget);
        return plan;
    }

    /**
     * Advances one bounded reserve phase: recipe conversion, graph preparation,
     * or a single order line. Returns the final outcome once finished, else null.
     */
    public static BatchOutcome advanceReserve(ServerLevel level, ReservePlan plan, int recipeBudget) {
        if (plan == null) return null;
        if (plan.finished()) return plan.outcome();
        if (level == null) return plan.finish("reserve_unavailable");
        if (!level.hasChunkAt(plan.terminalPos)
                || !(level.getBlockEntity(plan.terminalPos) instanceof SccTerminalBlockEntity terminal)) {
            return plan.finish("reserve_unavailable");
        }
        OrderBook.OrderList current = terminal.orderBook().byId(plan.orderId);
        if (current == null || !current.topUp()) return plan.finish("reserve_cancelled");
        if (!current.lines().equals(plan.lines)) return plan.finish("reserve_changed");

        if (!plan.scan.done()) {
            plan.scan.advance(level, Math.max(1, recipeBudget));
            return null;
        }
        if (plan.graph == null) {
            RecipeBook book = plan.scan.book();
            addCustomRecipes(level, SccNetworkCache.view(level, plan.terminalPos), book);
            de.scc.calculator.compat.ironfurnaces.IronFurnaceCatalysts.add(book);
            de.scc.calculator.compat.chisel.Chisels.add(book, level);
            book.sort();
            if (book.isEmpty()) return plan.finish("reserve_failed");
            ItemGraph graph = new ItemGraph(book);
            graph.refreshPreferred();
            plan.graph = graph;
            plan.selected = new CraftingPlan(preferredRecipes(book), Set.of(),
                    "network:" + plan.nodeCount + ":" + plan.storageCount
                            + ":recipes:" + book.recipeCount(),
                    "Minecraft", book.allItems().size(), book.recipeCount(), 0L);
            return null;
        }
        SccNetworkView view = SccNetworkCache.view(level, plan.terminalPos);
        if (view.truncated() || !view.online() || !view.terminals().contains(plan.terminalPos)) {
            return plan.finish("reserve_unavailable");
        }

        OrderBook.Line line = plan.lines.get(plan.lineIndex++);
        StackKey target = StackKey.decode(line.key());
        if (target == null) {
            plan.failed++;
        } else if (SccNetwork.count(view, target) >= line.amount()
                || terminal.craftJobs().hasActiveTarget(line.key())) {
            plan.skipped++;
        } else {
            Outcome outcome = planTarget(new PlanContext(level, terminal, view, plan.scan.book(),
                    plan.graph, plan.selected), target, line.amount(), plan.owner);
            if (outcome.successful()) plan.created++;
            else if ("job_already_active".equals(outcome.status())) plan.skipped++;
            else plan.failed++;
        }
        if (plan.lineIndex < plan.lines.size()) return null;
        if (plan.created > 0) terminal.setChanged();
        String status = plan.created > 0 && plan.failed == 0 ? "reserve_created"
                : plan.created > 0 ? "reserve_partial"
                : plan.skipped > 0 && plan.failed == 0 ? "reserve_already_stock" : "reserve_failed";
        return plan.finish(status);
    }

    /** In-memory, level-free state of one bounded reserve pass. */
    public static final class ReservePlan {
        private final BlockPos terminalPos;
        private final String orderId;
        private final UUID owner;
        private final List<OrderBook.Line> lines;
        private final LevelRecipeSource.Scan scan;
        private final int nodeCount;
        private final int storageCount;
        private ItemGraph graph;
        private CraftingPlan selected;
        private int lineIndex;
        private int created;
        private int skipped;
        private int failed;
        private BatchOutcome outcome;

        private ReservePlan(BlockPos terminalPos, String orderId, UUID owner,
                            List<OrderBook.Line> lines, LevelRecipeSource.Scan scan,
                            int nodeCount, int storageCount) {
            this.terminalPos = terminalPos;
            this.orderId = orderId;
            this.owner = owner;
            this.lines = lines;
            this.scan = scan;
            this.nodeCount = nodeCount;
            this.storageCount = storageCount;
        }

        public boolean finished() {
            return outcome != null;
        }

        public BatchOutcome outcome() {
            return outcome;
        }

        private BatchOutcome finish(String status) {
            outcome = new BatchOutcome(status, created, skipped, failed);
            return outcome;
        }
    }

    private static Prepared prepare(ServerLevel level, BlockPos terminalPos) {
        if (!level.hasChunkAt(terminalPos)
                || !(level.getBlockEntity(terminalPos) instanceof SccTerminalBlockEntity terminal)) {
            return Prepared.failure("job_unavailable");
        }
        SccNetworkView view = SccNetworkCache.view(level, terminalPos);
        if (view.truncated() || !view.online() || !view.terminals().contains(terminalPos)
                || view.storageCount() == 0 || view.itemStorageCount() == 0) {
            return Prepared.failure("job_network_unavailable");
        }
        if (!SccRecipeProviders.allReady()) return Prepared.failure("job_providers_busy");

        RecipeBook book = new RecipeBook();
        LevelRecipeSource source = new LevelRecipeSource(level);
        source.begin();
        if (source.total() > MAX_RECIPES_PER_REQUEST) return Prepared.failure("job_recipe_limit");
        int chunks = 0;
        while (source.scanChunk(book, SCAN_CHUNK)) {
            if (++chunks >= MAX_SCAN_CHUNKS) return Prepared.failure("job_recipe_limit");
        }
        addCustomRecipes(level, view, book);
        de.scc.calculator.compat.ironfurnaces.IronFurnaceCatalysts.add(book);
        de.scc.calculator.compat.chisel.Chisels.add(book, level);
        book.sort();
        if (book.isEmpty()) return Prepared.failure("job_no_recipes");

        ItemGraph graph = new ItemGraph(book);
        graph.refreshPreferred();
        Map<StackKey, SccRecipe> preferred = preferredRecipes(book);
        String fingerprint = "network:" + view.nodeCount() + ":" + view.storageCount()
                + ":recipes:" + book.recipeCount();
        CraftingPlan selected = new CraftingPlan(preferred, Set.of(), fingerprint,
                source.name(), book.allItems().size(), book.recipeCount(), 0L);
        return new Prepared(level, terminal, view, book, graph, selected, null);
    }

    private static Outcome planPrepared(Prepared prepared, StackKey target, long amount, UUID owner) {
        if (target == null || amount < 1L || amount > SccCraftJobQueue.MAX_AMOUNT) {
            return Outcome.failure("job_invalid");
        }
        if (prepared.terminal().craftJobs().hasActiveTarget(target.encode())) {
            return Outcome.failure("job_already_active");
        }
        return planTarget(new PlanContext(prepared.level(), prepared.terminal(), prepared.view(),
                prepared.book(), prepared.graph(), prepared.selected()), target, amount, owner);
    }

    /** Immutable inputs of one target calculation; shared by both planning paths. */
    private record PlanContext(ServerLevel level, SccTerminalBlockEntity terminal,
                               SccNetworkView view, RecipeBook book, ItemGraph graph,
                               CraftingPlan selected) { }

    /** Shared calculation/enqueue path for the synchronous and the bounded reserve passes. */
    private static Outcome planTarget(PlanContext context, StackKey target, long amount, UUID owner) {
        long started = System.nanoTime();
        if (!claimBudget()) return Outcome.failure("job_providers_busy");
        CalcResult result;
        try {
            CalculationEngine engine = SccNetwork.calculationEngine(context.view(), context.book(),
                    context.graph(), context.selected(), CalcSettings.get());
            result = engine.calculate(target, amount);
        } catch (RuntimeException calculationFailure) {
            return Outcome.failure("job_calculation_failed");
        } finally {
            releaseBudget(started);
        }
        if (result == null || result.truncated()) return Outcome.failure("job_calculation_limited");
        if (!result.isPossible()) return Outcome.failure("job_no_plan");

        List<SccCraftJobQueue.Requirement> missing = new ArrayList<>();
        for (CalcResult.Entry entry : result.baseResources()) {
            if (entry.item() != null && entry.amount() > 0L) {
                if (entry.amount() > SccCraftJobQueue.MAX_AMOUNT) {
                    return Outcome.failure("job_requirement_limit");
                }
                missing.add(new SccCraftJobQueue.Requirement(entry.item().encode(), entry.amount()));
            }
        }
        if (result.steps().size() > SccCraftJobQueue.MAX_STEPS) {
            return Outcome.failure("job_step_limit");
        }
        List<SccCraftJobQueue.PlannedStep> plannedSteps = new ArrayList<>(result.steps().size());
        long crafts = 0L;
        for (CalcResult.Step step : result.steps()) {
            if (step == null || step.item() == null || step.recipe() == null
                    || step.recipe().output() == null || !step.item().equals(step.recipe().output())
                    || step.recipe().typeId() == null || step.recipe().id() == null) {
                return Outcome.failure("job_step_invalid");
            }
            List<SccCraftJobQueue.PlannedInput> plannedInputs = new ArrayList<>();
            for (de.scc.calculator.calc.ItemGraph.Child child : context.graph().childrenOf(step.recipe())) {
                if (child == null || child.item() == null || child.count() <= 0
                        || child.key() == null || child.key().length() > SccCraftJobQueue.MAX_INGREDIENT_KEY_LENGTH) {
                    return Outcome.failure("job_step_inputs_invalid");
                }
                plannedInputs.add(new SccCraftJobQueue.PlannedInput(child.item().encode(), child.count(),
                        child.consumed(), child.key()));
            }
            if (plannedInputs.isEmpty() || plannedInputs.size() > SccCraftJobQueue.MAX_INPUTS_PER_STEP) {
                return Outcome.failure("job_step_inputs_invalid");
            }
            plannedSteps.add(new SccCraftJobQueue.PlannedStep(step.item().encode(),
                    step.recipe().id(), step.recipe().typeId().toString(), step.recipe().typeName(),
                    step.produced(), step.needed(), step.crafts(), step.depth(), plannedInputs));
            if (step.crafts() < 0L || crafts > SccCraftJobQueue.MAX_CRAFTS - step.crafts()) {
                return Outcome.failure("job_craft_limit");
            }
            crafts += step.crafts();
        }
        SccCraftJobQueue.Job job = context.terminal().craftJobs().enqueuePlanned(target.encode(), amount,
                owner, missing, plannedSteps, crafts, result.truncated(), context.level().getGameTime());
        if (job == null) return Outcome.failure("job_plan_invalid_or_queue_full");
        context.terminal().setChanged();
        return Outcome.success(job);
    }

    /**
     * Adds the custom pattern book of every pattern-module Custom Processing
     * Calculator on this network to the planner snapshot.
     *
     * <p>The original terminal forwarded those recipes to the planner as
     * {@code customCategory \t recipeId \t encoded}. Without them a custom
     * pattern can never become a craft step, so the pattern module would have
     * no effect on the port. The book is only visible while the pattern module
     * is installed, matching the original {@code appendPlannerLines} gate.</p>
     */
    private static void addCustomRecipes(ServerLevel level, SccNetworkView view, RecipeBook book) {
        if (level == null || view == null || book == null) return;
        Set<CustomProcessingCalculatorBlockEntity> seen = new HashSet<>();
        for (BlockPos pos : view.devices()) {
            if (pos == null || !level.hasChunkAt(pos)) continue;
            for (CustomProcessingCalculatorBlockEntity calculator : customCalculatorsAt(level, pos)) {
                if (!seen.add(calculator)) continue;
                if (!calculator.patternModule() || !calculator.hasInventory()) continue;
                for (int slot = 0; slot < calculator.slots(); slot++) {
                    CustomRecipe recipe = calculator.recipe(slot);
                    if (recipe == null || !recipe.usable()) continue;
                    SccRecipe converted = customSccRecipe(calculator, slot, recipe);
                    book.add(converted);
                    for (Map.Entry<String, Long> note : recipe.chemicalNotes().entrySet()) {
                        book.addChemicalInput(converted.id(), note.getKey(), note.getValue(), List.of());
                    }
                }
            }
        }
    }

    /** Direct calculators plus parts hosted inside a Cable Bus at this position. */
    private static List<CustomProcessingCalculatorBlockEntity> customCalculatorsAt(
            ServerLevel level, BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof CustomProcessingCalculatorBlockEntity calculator) return List.of(calculator);
        if (!(entity instanceof SccCableBusBlockEntity bus)) return List.of();
        List<CustomProcessingCalculatorBlockEntity> calculators = new ArrayList<>();
        for (BlockEntity part : bus.parts()) {
            if (part instanceof CustomProcessingCalculatorBlockEntity calculator) calculators.add(calculator);
        }
        return calculators;
    }

    /**
     * The original {@code CustomRecipe.toSccRecipe}: the calculator's own
     * category is the recipe type and its revision-bearing id identifies the
     * owner, so dispatch can resolve it back to this book. Fluids and consumed
     * substance fluids become recipe fluids; chemical inputs are registered
     * separately as chemical notes.
     */
    private static SccRecipe customSccRecipe(CustomProcessingCalculatorBlockEntity calculator, int slot,
                                             CustomRecipe recipe) {
        return recipe.toSccRecipe(calculator.customCategory(), calculator.recipeId(slot));
    }

    /**
     * Preferred recipe per output. A custom pattern wins over a game recipe for
     * the same output, like the original {@code CraftSim} cost bonus; otherwise
     * a custom-only calculator could never be picked for an item that also has
     * a vanilla recipe.
     */
    private static Map<StackKey, SccRecipe> preferredRecipes(RecipeBook book) {
        Map<StackKey, SccRecipe> preferred = new HashMap<>();
        for (StackKey output : book.craftableItems()) {
            List<SccRecipe> options = book.recipesFor(output);
            if (options.isEmpty()) continue;
            SccRecipe chosen = options.getFirst();
            for (SccRecipe option : options) {
                if (isCustomCategory(option.typeId())) { chosen = option; break; }
            }
            preferred.put(output, chosen);
        }
        return preferred;
    }

    private static boolean isCustomCategory(ResourceLocation id) {
        return id != null && "scc".equals(id.getNamespace())
                && id.getPath().startsWith(CustomProcessingCalculatorBlockEntity.CATEGORY_PREFIX);
    }

    private record Prepared(ServerLevel level, SccTerminalBlockEntity terminal, SccNetworkView view,
                             RecipeBook book, ItemGraph graph, CraftingPlan selected, String failure) {
        private static Prepared failure(String failure) {
            return new Prepared(null, null, null, null, null, null, failure);
        }
    }

    public record Outcome(String status, SccCraftJobQueue.Job job) {
        public static Outcome success(SccCraftJobQueue.Job job) {
            return new Outcome("job_created", job);
        }
        public static Outcome failure(String status) {
            return new Outcome(status, null);
        }
        public boolean successful() { return job != null; }
    }

    public record BatchOutcome(String status, int created, int skipped, int failed) {
        public static BatchOutcome failure(String status) {
            return new BatchOutcome(status, 0, 0, 0);
        }
    }
}
