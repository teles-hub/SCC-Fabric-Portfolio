package de.scc.calculator.network;

import de.scc.calculator.platform.SccMachineProcessor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/**
 * Real, idempotent machine processor backed by the Processing Calculator.
 *
 * <p>The calculator in front of a machine is the network endpoint. This
 * processor validates the recipe against the live recipe manager (or the
 * calculator's custom book), inserts the reserved inputs into the machine,
 * consumes the durable escrow and records a write-ahead receipt before the
 * scheduler can observe an output. Outputs are read from the machine and only
 * removed after the scheduler durably stored them.</p>
 *
 * <p>Custom book recipes can also require fluids. They are moved from the
 * network fluid stores into the machine fluid storage in one Transfer API
 * transaction before the push is marked; the machine content is subtracted
 * first so a retried dispatch does not feed the same fluid twice. Chemical
 * inputs are stored in the book but rejected while the port has no machine-side
 * chemical capability. A crash between the fluid commit and the ledger save can
 * still re-feed fluid the machine already consumed, the same durability window
 * the item escrow has.</p>
 */
public final class ProcessingCalculatorProcessor implements SccMachineProcessor {
    public static final ProcessingCalculatorProcessor INSTANCE = new ProcessingCalculatorProcessor();
    private static final long DEADLINE_FACTOR = 3L;
    private static final long DEADLINE_SLACK_TICKS = 600L;

    public ProcessingCalculatorProcessor() { }

    @Override public Validation validate(Level level, BlockPos position, Operation operation) {
        ProcessingCalculatorMachineBlockEntity calculator = calculator(level, position);
        if (calculator == null) return Validation.reject("calculator_missing");
        ProcessingCalculatorMachine machine = calculator.machineHandler();
        ProcessingCalculatorRecipes.Outcome outcome =
                ProcessingCalculatorRecipes.plan(level, calculator, operation, machine);
        return outcome.accepted() ? Validation.accept() : Validation.reject(outcome.error());
    }

    @Override public DispatchResult dispatch(Level level, BlockPos position, Operation operation) {
        ProcessingCalculatorMachineBlockEntity calculator = calculator(level, position);
        if (calculator == null || operation == null) return DispatchResult.rejected("invalid_calculator_target");
        ProcessingCalculatorLedger ledger = ProcessingCalculatorLedger.get(level);
        if (ledger == null) return DispatchResult.unknown("calculator_ledger_unavailable");

        String digest = digest(operation);
        String machineKey = key(position);
        ProcessingCalculatorLedger.Entry existing = ledger.byOperationId(operation.operationId());
        if (existing != null) {
            if (!existing.digest().equals(digest) || !existing.machineKey().equals(machineKey)) {
                return DispatchResult.rejected("operation_payload_mismatch");
            }
            return switch (existing.phase()) {
                case ACKNOWLEDGED -> DispatchResult.accepted();
                case FAILED -> DispatchResult.unknown(existing.reason().isEmpty()
                        ? "calculator_operation_failed" : existing.reason());
                case PREPARING -> resume(level, calculator, operation, ledger, existing);
            };
        }

        ProcessingCalculatorMachine machine = calculator.machineHandler();
        ProcessingCalculatorRecipes.Outcome outcome =
                ProcessingCalculatorRecipes.plan(level, calculator, operation, machine);
        if (!outcome.accepted()) return DispatchResult.rejected(outcome.error());
        ProcessingCalculatorRecipes.Plan plan = outcome.plan();

        long deadline;
        try {
            deadline = Math.addExact(Math.addExact(level.getGameTime(),
                    Math.multiplyExact(plan.estimateTicks(), DEADLINE_FACTOR)), DEADLINE_SLACK_TICKS);
        } catch (ArithmeticException overflow) {
            return DispatchResult.rejected("calculator_deadline_overflow");
        }
        if (!ledger.begin(operation.operationId(), digest, machineKey,
                plan.productKey().encode(), plan.productAmount(), plan.baselineResult(), deadline)) {
            return DispatchResult.unknown("calculator_ledger_rejected_intent");
        }
        return resume(level, calculator, operation, ledger, ledger.byOperationId(operation.operationId()));
    }

    @Override public OperationState state(Level level, BlockPos position, String operationId) {
        ProcessingCalculatorLedger.Entry entry = entry(level, operationId);
        if (entry == null) return OperationState.UNKNOWN;
        if (entry.phase() == ProcessingCalculatorLedger.Phase.ACKNOWLEDGED) return OperationState.OUTPUT_READY;
        if (entry.phase() == ProcessingCalculatorLedger.Phase.FAILED) return OperationState.FAILED;
        ProcessingCalculatorMachineBlockEntity calculator = calculator(level, position);
        if (calculator == null) return OperationState.UNKNOWN;
        ProcessingCalculatorMachine machine = calculator.machineHandler();
        if (machine == null) return OperationState.UNKNOWN;
        if (outputReady(entry, machine)) return OperationState.OUTPUT_READY;
        if (level != null && level.getGameTime() > entry.deadline()) return OperationState.FAILED;
        return OperationState.RUNNING;
    }

    @Override public OutputSnapshot outputs(Level level, BlockPos position, String operationId) {
        ProcessingCalculatorLedger.Entry entry = entry(level, operationId);
        if (entry == null) {
            return new OutputSnapshot(operationId == null ? "unknown" : operationId, List.of(), false);
        }
        if (entry.phase() == ProcessingCalculatorLedger.Phase.ACKNOWLEDGED) {
            return new OutputSnapshot(operationId,
                    List.of(new Product(entry.productKey(), entry.productAmount())), true);
        }
        if (entry.phase() != ProcessingCalculatorLedger.Phase.PREPARING) {
            return new OutputSnapshot(operationId, List.of(), false);
        }
        ProcessingCalculatorMachineBlockEntity calculator = calculator(level, position);
        ProcessingCalculatorMachine machine = calculator == null ? null : calculator.machineHandler();
        if (machine == null || !outputReady(entry, machine)) {
            return new OutputSnapshot(operationId, List.of(), false);
        }
        return new OutputSnapshot(operationId,
                List.of(new Product(entry.productKey(), entry.productAmount())), true);
    }

    @Override public boolean acknowledgeOutputs(Level level, BlockPos position, String operationId) {
        ProcessingCalculatorLedger ledger = ProcessingCalculatorLedger.get(level);
        if (ledger == null) return false;
        ProcessingCalculatorLedger.Entry entry = ledger.byOperationId(operationId);
        if (entry == null) return false;
        if (entry.phase() == ProcessingCalculatorLedger.Phase.ACKNOWLEDGED) return true;
        if (entry.phase() != ProcessingCalculatorLedger.Phase.PREPARING) return false;
        ProcessingCalculatorMachineBlockEntity calculator = calculator(level, position);
        ProcessingCalculatorMachine machine = calculator == null ? null : calculator.machineHandler();
        if (machine == null || !outputReady(entry, machine)) return false;
        de.scc.calculator.calc.StackKey key = de.scc.calculator.calc.StackKey.decode(entry.productKey());
        if (key == null) return false;
        ItemStack taken = machine.extractMatching(key::matches,
                (int) Math.min(entry.productAmount(), Integer.MAX_VALUE));
        if (taken.isEmpty()) return false;
        if (!ledger.markAcknowledged(operationId)) {
            // Never lose the product when the durable acknowledgement cannot be written.
            ProcessingCalculatorRecipes.insertAll(machine, taken, false);
            return false;
        }
        calculator.releaseLock();
        return true;
    }

    private DispatchResult resume(Level level, ProcessingCalculatorMachineBlockEntity calculator,
                                  Operation operation, ProcessingCalculatorLedger ledger,
                                  ProcessingCalculatorLedger.Entry entry) {
        if (entry == null || entry.phase() != ProcessingCalculatorLedger.Phase.PREPARING) {
            return DispatchResult.unknown("calculator_ledger_state_changed");
        }
        ProcessingCalculatorMachine machine = calculator.machineHandler();
        ProcessingCalculatorRecipes.Outcome outcome =
                ProcessingCalculatorRecipes.plan(level, calculator, operation, machine);
        if (!outcome.accepted()) {
            ledger.markFailed(operation.operationId(), outcome.error());
            return entry.escrowConsumed()
                    ? DispatchResult.unknown(outcome.error())
                    : DispatchResult.rejected(outcome.error());
        }
        if (!entry.pushed()) {
            calculator.noteStepRecipe(operation.recipeId(), null);
            beginJob(calculator, operation, outcome.plan());
            for (ItemStack input : outcome.plan().inputs()) {
                ItemStack remaining = ProcessingCalculatorRecipes.insertAll(machine, input, false);
                if (!remaining.isEmpty()) {
                    ledger.markFailed(operation.operationId(), "calculator_machine_full");
                    return DispatchResult.unknown("calculator_machine_full");
                }
            }
            if (!ProcessingCalculatorRecipes.feedFluids(calculator.networkView(),
                    calculator.machineFluidHandler(), outcome.plan().fluids(), false)) {
                ledger.markFailed(operation.operationId(), "calculator_fluid_rejected");
                return DispatchResult.unknown("calculator_fluid_rejected");
            }
            if (!ledger.markPushed(operation.operationId())) {
                return DispatchResult.unknown("calculator_push_not_persisted");
            }
        }
        if (!entry.escrowConsumed()) {
            List<SccItemStore> stores = calculator.networkView().itemStores();
            if (!SccDurableMaterialEscrow.consume(operation.operationId(), stores)) {
                ledger.markFailed(operation.operationId(), "calculator_escrow_consume_failed");
                return DispatchResult.unknown("calculator_escrow_consume_failed");
            }
            if (!ledger.markEscrowConsumed(operation.operationId())) {
                return DispatchResult.unknown("calculator_ledger_consume_not_persisted");
            }
        }
        return DispatchResult.accepted();
    }

    private static void beginJob(ProcessingCalculatorMachineBlockEntity calculator,
                                 Operation operation, ProcessingCalculatorRecipes.Plan plan) {
        java.util.LinkedHashSet<de.scc.calculator.calc.StackKey> inputs = new java.util.LinkedHashSet<>();
        java.util.LinkedHashSet<de.scc.calculator.calc.StackKey> consumed = new java.util.LinkedHashSet<>();
        for (Ingredient ingredient : operation.ingredients()) {
            de.scc.calculator.calc.StackKey key = de.scc.calculator.calc.StackKey.decode(ingredient.itemKey());
            if (key == null) continue;
            inputs.add(key);
            if (ingredient.consumed()) consumed.add(key);
        }
        calculator.beginJob(inputs, consumed, plan.productKey(), plan.productAmount());
    }

    private static boolean outputReady(ProcessingCalculatorLedger.Entry entry, ProcessingCalculatorMachine machine) {
        de.scc.calculator.calc.StackKey key = de.scc.calculator.calc.StackKey.decode(entry.productKey());
        if (key == null) return false;
        long required;
        try {
            required = Math.addExact(entry.baselineResult(), entry.productAmount());
        } catch (ArithmeticException overflow) {
            return false;
        }
        return machine.countMatching(key::matches) >= required;
    }

    private static ProcessingCalculatorLedger.Entry entry(Level level, String operationId) {
        ProcessingCalculatorLedger ledger = ProcessingCalculatorLedger.peek(level);
        return ledger == null ? null : ledger.byOperationId(operationId);
    }

    private static ProcessingCalculatorMachineBlockEntity calculator(Level level, BlockPos position) {
        if (level == null || position == null || !level.hasChunkAt(position)) return null;
        // The world BlockEntity at a Cable Bus position is the bus; findAt is the
        // shared resolver that also walks the hosted parts.
        return ProcessingCalculatorBlockEntity.findAt(level, position)
                instanceof ProcessingCalculatorMachineBlockEntity calculator ? calculator : null;
    }

    private static String key(BlockPos position) {
        return position.getX() + "," + position.getY() + "," + position.getZ();
    }

    private static String digest(Operation operation) {
        StringBuilder source = new StringBuilder();
        source.append(operation.operationId()).append('\u001f')
                .append(operation.recipeId()).append('\u001f')
                .append(operation.recipeType()).append('\u001f')
                .append(operation.crafts());
        for (Ingredient ingredient : operation.ingredients()) {
            source.append('\u001e').append(ingredient.itemKey()).append('\u001d')
                    .append(ingredient.amount()).append('\u001d').append(ingredient.consumed());
        }
        for (Product product : operation.products()) {
            source.append('\u001c').append(product.itemKey()).append('\u001d').append(product.amount());
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(source.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte value : hash) {
                hex.append(Character.forDigit((value >> 4) & 0xF, 16))
                        .append(Character.forDigit(value & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
