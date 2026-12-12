package de.scc.calculator.network;

import de.scc.calculator.platform.SccMachineAdapters;
import de.scc.calculator.platform.SccMachineProcessor;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Resumable, per-terminal preparation of one autocrafting machine step.
 *
 * <p>Preparing a step means validating the persisted recipe plan, building the
 * immutable processor operation and probing machine endpoints. That work used
 * to happen entirely inside one server tick. This state machine keeps it
 * between ticks so the scheduler can enforce a fixed per-tick budget.</p>
 *
 * <p>Sessions are keyed by terminal position and hold only immutable snapshots
 * (job record, operation, endpoint list). They never keep a {@code Level},
 * {@code BlockEntity} or mutable world state alive, and are discarded as soon
 * as the job snapshot they were built from is replaced.</p>
 */
final class SccAutocraftingPlanner {
    /** Machine endpoints probed per scheduler tick while preparing one step. */
    static final int MACHINE_CHECKS_PER_TICK = 8;
    private static final Map<SccTerminalBlockEntity, Step> STEPS = new WeakHashMap<>();

    private SccAutocraftingPlanner() { }

    /** Returns the resumable step for this exact job snapshot, or null when it cannot be planned. */
    static Step step(ServerLevel level, SccTerminalBlockEntity terminal,
                     SccCraftJobQueue.Job job, SccNetworkView network) {
        if (level == null || terminal == null || job == null || network == null) return null;
        synchronized (STEPS) {
            Step existing = STEPS.get(terminal);
            if (existing != null && existing.job == job) return existing;
            Step created = create(level, terminal.getBlockPos(), job, network);
            if (created == null) STEPS.remove(terminal);
            else STEPS.put(terminal, created);
            return created;
        }
    }

    private static Step create(ServerLevel level, BlockPos terminalPos,
                               SccCraftJobQueue.Job job, SccNetworkView network) {
        int stepIndex = job.completedSteps();
        String operationId = SccAutocraftingScheduler.operationId(level, terminalPos, job.id(), stepIndex);
        SccMachineProcessor.Operation preflight =
                SccMachineOperationFactory.forPlannedStep(job, stepIndex, operationId);
        if (preflight == null) return null;
        List<SccOperationJournal.ReservationLot> journalInputs = preflight.ingredients().stream()
                .map(ingredient -> new SccOperationJournal.ReservationLot(
                        ingredient.itemKey(), ingredient.amount(), ingredient.consumed()))
                .toList();
        List<SccOperationJournal.OutputLot> expectedOutputs = preflight.products().stream()
                .map(product -> new SccOperationJournal.OutputLot(product.itemKey(), product.amount()))
                .toList();
        return new Step(job, stepIndex, operationId, preflight, journalInputs, expectedOutputs,
                endpoints(level, preflight, network));
    }

    /**
     * Endpoints that may execute this operation.
     *
     * <p>Processing calculators are network devices in this port's topology, so
     * they are resolved through the machine adapter registry in addition to the
     * machine nodes. A custom pattern step may only run on a pattern-module
     * calculator that owns the recipe; a calculator in custom-only mode never
     * runs a normal recipe, mirroring the original {@code runsStep} override.</p>
     */
    private static List<SccNetworkView.MachineEndpoint> endpoints(
            ServerLevel level, SccMachineProcessor.Operation operation, SccNetworkView network) {
        List<SccNetworkView.MachineEndpoint> endpoints = new ArrayList<>();
        for (SccNetworkView.MachineEndpoint machine : network.machines()) {
            if (accepts(level, operation, machine.position())) endpoints.add(machine);
        }
        Set<BlockPos> seen = new HashSet<>();
        for (BlockPos pos : network.devices()) {
            if (pos == null || !level.hasChunkAt(pos) || !seen.add(pos)) continue;
            ResourceLocation alias = SccMachineAdapters.machineAlias(level, pos);
            if (alias != null && accepts(level, operation, pos)) {
                endpoints.add(new SccNetworkView.MachineEndpoint(pos, alias));
            }
        }
        return List.copyOf(endpoints);
    }

    private static boolean accepts(ServerLevel level, SccMachineProcessor.Operation operation,
                                   BlockPos pos) {
        boolean custom = isCustomCategory(operation.recipeType())
                || isCustomCategory(ProcessingCalculatorRecipes.baseId(operation.recipeId()));
        BlockEntity entity = level.getBlockEntity(pos);
        if (!(entity instanceof CustomProcessingCalculatorBlockEntity calculator)) return !custom;
        if (!calculator.patternModule()) return !custom;
        if (!custom) return !calculator.customOnly();
        return calculator.byId(ProcessingCalculatorRecipes.baseId(operation.recipeId())) != null;
    }

    private static boolean isCustomCategory(String id) {
        if (id == null || id.isBlank()) return false;
        ResourceLocation location = ResourceLocation.tryParse(id);
        return location != null && "scc".equals(location.getNamespace())
                && location.getPath().startsWith(CustomProcessingCalculatorBlockEntity.CATEGORY_PREFIX);
    }

    /** Drops the session for one terminal; safe to call when no session exists. */
    static void clear(SccTerminalBlockEntity terminal) {
        if (terminal == null) return;
        synchronized (STEPS) {
            STEPS.remove(terminal);
        }
    }

    /** One resumable step attempt; all fields are immutable except the scan cursor and choice. */
    static final class Step {
        final SccCraftJobQueue.Job job;
        final int stepIndex;
        final String operationId;
        final SccMachineProcessor.Operation preflight;
        final List<SccOperationJournal.ReservationLot> journalInputs;
        final List<SccOperationJournal.OutputLot> expectedOutputs;
        private final List<SccNetworkView.MachineEndpoint> endpoints;
        private int cursor;
        private SccAutocraftingScheduler.MachineChoice choice;

        private Step(SccCraftJobQueue.Job job, int stepIndex, String operationId,
                     SccMachineProcessor.Operation preflight,
                     List<SccOperationJournal.ReservationLot> journalInputs,
                     List<SccOperationJournal.OutputLot> expectedOutputs,
                     List<SccNetworkView.MachineEndpoint> endpoints) {
            this.job = job;
            this.stepIndex = stepIndex;
            this.operationId = operationId;
            this.preflight = preflight;
            this.journalInputs = journalInputs;
            this.expectedOutputs = expectedOutputs;
            this.endpoints = endpoints;
        }

        /** Consumes one endpoint from the scan budget, or null when the snapshot is exhausted. */
        SccNetworkView.MachineEndpoint nextEndpoint() {
            return cursor < endpoints.size() ? endpoints.get(cursor++) : null;
        }

        boolean exhausted() {
            return cursor >= endpoints.size();
        }

        SccAutocraftingScheduler.MachineChoice choice() {
            return choice;
        }

        void choose(SccAutocraftingScheduler.MachineChoice next) {
            this.choice = next;
        }
    }
}
