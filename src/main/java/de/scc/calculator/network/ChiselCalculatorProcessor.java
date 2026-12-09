package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.compat.chisel.Chisels;
import de.scc.calculator.platform.SccMachineProcessor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Machine processor for the Chisel Calculator.
 *
 * <p>The shared {@link ProcessingCalculatorProcessor} resolves recipes from
 * the vanilla recipe manager. Chisel conversions are not vanilla recipes (they
 * live in the chisel mods' own registries), so this processor validates the
 * operation directly against {@link Chisels#conversion}: the consumed input and
 * the product must match the station's actual in/out ratio for the requested
 * number of crafts.</p>
 *
 * <p>The durable contract is identical to the shared processor: a
 * write-ahead {@link ProcessingCalculatorLedger} entry keyed by operation ID,
 * idempotent resume after a crash, escrow consumption only after the inputs
 * were pushed, and non-destructive output snapshots until
 * {@link #acknowledgeOutputs} succeeds.</p>
 */
public final class ChiselCalculatorProcessor implements SccMachineProcessor {
    public static final ChiselCalculatorProcessor INSTANCE = new ChiselCalculatorProcessor();
    private static final long DEADLINE_FACTOR = 3L;
    private static final long DEADLINE_SLACK_TICKS = 600L;
    private static final int OUTPUT_SLOTS = 6;

    public ChiselCalculatorProcessor() { }

    @Override
    public Validation validate(Level level, BlockPos position, Operation operation) {
        ChiselCalculatorBlockEntity calculator = calculator(level, position);
        if (calculator == null) return Validation.reject("chisel_calculator_missing");
        Outcome outcome = plan(level, calculator, operation, true);
        return outcome.accepted() ? Validation.accept() : Validation.reject(outcome.error());
    }

    @Override
    public DispatchResult dispatch(Level level, BlockPos position, Operation operation) {
        ChiselCalculatorBlockEntity calculator = calculator(level, position);
        if (calculator == null || operation == null) return DispatchResult.rejected("invalid_chisel_target");
        ProcessingCalculatorLedger ledger = ProcessingCalculatorLedger.get(level);
        if (ledger == null) return DispatchResult.unknown("chisel_ledger_unavailable");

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
                        ? "chisel_operation_failed" : existing.reason());
                case PREPARING -> resume(level, calculator, operation, ledger, existing);
            };
        }

        Outcome outcome = plan(level, calculator, operation, true);
        if (!outcome.accepted()) return DispatchResult.rejected(outcome.error());
        Plan plan = outcome.plan();

        long deadline;
        try {
            deadline = Math.addExact(Math.addExact(level.getGameTime(),
                    Math.multiplyExact(plan.estimateTicks(), DEADLINE_FACTOR)), DEADLINE_SLACK_TICKS);
        } catch (ArithmeticException overflow) {
            return DispatchResult.rejected("chisel_deadline_overflow");
        }
        if (!ledger.begin(operation.operationId(), digest, machineKey,
                plan.productKey().encode(), plan.productAmount(), plan.baselineResult(), deadline)) {
            return DispatchResult.unknown("chisel_ledger_rejected_intent");
        }
        return resume(level, calculator, operation, ledger, ledger.byOperationId(operation.operationId()));
    }

    @Override
    public OperationState state(Level level, BlockPos position, String operationId) {
        ProcessingCalculatorLedger.Entry entry = entry(level, operationId);
        if (entry == null) return OperationState.UNKNOWN;
        if (entry.phase() == ProcessingCalculatorLedger.Phase.ACKNOWLEDGED) return OperationState.OUTPUT_READY;
        if (entry.phase() == ProcessingCalculatorLedger.Phase.FAILED) return OperationState.FAILED;
        ChiselCalculatorBlockEntity calculator = calculator(level, position);
        if (calculator == null) return OperationState.UNKNOWN;
        ProcessingCalculatorMachine machine = calculator.machineHandler();
        if (machine == null) return OperationState.UNKNOWN;
        if (outputReady(entry, machine)) return OperationState.OUTPUT_READY;
        if (level != null && level.getGameTime() > entry.deadline()) return OperationState.FAILED;
        return OperationState.RUNNING;
    }

    @Override
    public OutputSnapshot outputs(Level level, BlockPos position, String operationId) {
        ProcessingCalculatorLedger.Entry entry = entry(level, operationId);
        String id = operationId == null ? "unknown" : operationId;
        if (entry == null) return new OutputSnapshot(id, List.of(), false);
        if (entry.phase() == ProcessingCalculatorLedger.Phase.ACKNOWLEDGED) {
            return new OutputSnapshot(id, List.of(new Product(entry.productKey(), entry.productAmount())), true);
        }
        if (entry.phase() != ProcessingCalculatorLedger.Phase.PREPARING) {
            return new OutputSnapshot(id, List.of(), false);
        }
        ChiselCalculatorBlockEntity calculator = calculator(level, position);
        ProcessingCalculatorMachine machine = calculator == null ? null : calculator.machineHandler();
        if (machine == null || !outputReady(entry, machine)) return new OutputSnapshot(id, List.of(), false);
        return new OutputSnapshot(id, List.of(new Product(entry.productKey(), entry.productAmount())), true);
    }

    @Override
    public boolean acknowledgeOutputs(Level level, BlockPos position, String operationId) {
        ProcessingCalculatorLedger ledger = ProcessingCalculatorLedger.get(level);
        if (ledger == null) return false;
        ProcessingCalculatorLedger.Entry entry = ledger.byOperationId(operationId);
        if (entry == null) return false;
        if (entry.phase() == ProcessingCalculatorLedger.Phase.ACKNOWLEDGED) {
            ChiselCalculatorBlockEntity calculator = calculator(level, position);
            if (calculator != null) calculator.finishChiselJob();
            return true;
        }
        if (entry.phase() != ProcessingCalculatorLedger.Phase.PREPARING) return false;
        ChiselCalculatorBlockEntity calculator = calculator(level, position);
        ProcessingCalculatorMachine machine = calculator == null ? null : calculator.machineHandler();
        if (machine == null || !outputReady(entry, machine)) return false;
        StackKey key = StackKey.decode(entry.productKey());
        if (key == null) return false;
        ItemStack taken = machine.extractMatching(key::matches,
                (int) Math.min(entry.productAmount(), Integer.MAX_VALUE));
        if (taken.isEmpty()) return false;
        if (!ledger.markAcknowledged(operationId)) return false;
        calculator.finishChiselJob();
        return true;
    }

    private DispatchResult resume(Level level, ChiselCalculatorBlockEntity calculator,
                                  Operation operation, ProcessingCalculatorLedger ledger,
                                  ProcessingCalculatorLedger.Entry entry) {
        if (entry == null || entry.phase() != ProcessingCalculatorLedger.Phase.PREPARING) {
            return DispatchResult.unknown("chisel_ledger_state_changed");
        }
        Outcome outcome = plan(level, calculator, operation, !entry.pushed());
        if (!outcome.accepted()) {
            ledger.markFailed(operation.operationId(), outcome.error());
            return entry.escrowConsumed()
                    ? DispatchResult.unknown(outcome.error())
                    : DispatchResult.rejected(outcome.error());
        }
        Plan plan = outcome.plan();
        if (!entry.pushed()) {
            calculator.noteStepRecipe(operation.recipeId(), null);
            beginJob(calculator, operation, plan);
            ProcessingCalculatorMachine machine = calculator.machineHandler();
            if (machine == null) {
                ledger.markFailed(operation.operationId(), "chisel_station_missing");
                return DispatchResult.unknown("chisel_station_missing");
            }
            ItemStack remaining = ProcessingCalculatorRecipes.insertAll(machine, plan.input(), false);
            if (!remaining.isEmpty()) {
                ledger.markFailed(operation.operationId(), "chisel_machine_full");
                return DispatchResult.unknown("chisel_machine_full");
            }
            if (!ledger.markPushed(operation.operationId())) {
                return DispatchResult.unknown("chisel_push_not_persisted");
            }
        }
        if (!entry.escrowConsumed()) {
            List<SccItemStore> stores = calculator.networkView().itemStores();
            if (!SccDurableMaterialEscrow.consume(operation.operationId(), stores)) {
                ledger.markFailed(operation.operationId(), "chisel_escrow_consume_failed");
                return DispatchResult.unknown("chisel_escrow_consume_failed");
            }
            if (!ledger.markEscrowConsumed(operation.operationId())) {
                return DispatchResult.unknown("chisel_ledger_consume_not_persisted");
            }
        }
        return DispatchResult.accepted();
    }

    private static void beginJob(ChiselCalculatorBlockEntity calculator,
                                 Operation operation, Plan plan) {
        LinkedHashSet<StackKey> inputs = new LinkedHashSet<>();
        LinkedHashSet<StackKey> consumed = new LinkedHashSet<>();
        for (Ingredient ingredient : operation.ingredients()) {
            StackKey key = StackKey.decode(ingredient.itemKey());
            if (key == null) continue;
            inputs.add(key);
            if (ingredient.consumed()) consumed.add(key);
        }
        calculator.beginJob(inputs, consumed, plan.productKey(), plan.productAmount());
    }

    private static Outcome plan(Level level, ChiselCalculatorBlockEntity calculator,
                                Operation operation, boolean requireRoom) {
        if (level == null || level.isClientSide || calculator == null || operation == null) {
            return Outcome.failure("invalid_chisel_target");
        }
        ProcessingCalculatorMachine machine = calculator.machineHandler();
        if (machine == null) return Outcome.failure("chisel_station_missing");
        if (operation.crafts() < 1L) return Outcome.failure("chisel_batch_limit");
        if (operation.products().size() != 1) return Outcome.failure("chisel_requires_single_output");
        Product product = operation.products().getFirst();
        StackKey productKey = StackKey.decode(product.itemKey());
        if (productKey == null || product.amount() < 1L) return Outcome.failure("chisel_product_invalid");
        ItemStack productExemplar = productKey.stack(1);
        if (productExemplar.isEmpty()) return Outcome.failure("chisel_product_invalid");
        long outputCapacity = (long) productExemplar.getMaxStackSize() * OUTPUT_SLOTS;
        if (product.amount() > outputCapacity) return Outcome.failure("chisel_output_limit");
        if (!Chisels.isChiselCategory(operation.recipeType())) {
            return Outcome.failure("chisel_recipe_type_mismatch");
        }

        StackKey inputKey = null;
        long inputAmount = 0L;
        for (Ingredient ingredient : operation.ingredients()) {
            if (!ingredient.consumed()) continue;
            StackKey key = StackKey.decode(ingredient.itemKey());
            if (key == null) return Outcome.failure("chisel_ingredient_invalid");
            if (inputKey == null) inputKey = key;
            else if (!inputKey.equals(key)) return Outcome.failure("chisel_multiple_inputs");
            try {
                inputAmount = Math.addExact(inputAmount, ingredient.amount());
            } catch (ArithmeticException overflow) {
                return Outcome.failure("chisel_input_limit");
            }
        }
        if (inputKey == null || inputAmount < 1L) return Outcome.failure("chisel_no_input");

        int[] ratio = Chisels.conversion(level, inputKey.item(), productKey.item());
        if (ratio == null) return Outcome.failure("chisel_conversion_missing");
        long expectedInput;
        long expectedOutput;
        try {
            expectedInput = Math.multiplyExact((long) ratio[0], operation.crafts());
            expectedOutput = Math.multiplyExact((long) ratio[1], operation.crafts());
        } catch (ArithmeticException overflow) {
            return Outcome.failure("chisel_amount_overflow");
        }
        if (inputAmount != expectedInput) return Outcome.failure("chisel_input_mismatch");
        if (product.amount() != expectedOutput) return Outcome.failure("chisel_output_mismatch");

        ItemStack toInsert = inputKey.stack((int) inputAmount);
        if (toInsert.isEmpty()) return Outcome.failure("chisel_ingredient_invalid");
        if (inputAmount > Math.min(64, toInsert.getMaxStackSize())) {
            return Outcome.failure("chisel_input_limit");
        }
        if (requireRoom && !ProcessingCalculatorRecipes.insertAll(machine, toInsert, true).isEmpty()) {
            return Outcome.failure("chisel_machine_full");
        }
        int baseline = (int) Math.min(Integer.MAX_VALUE, machine.countMatching(productKey::matches));
        return Outcome.ok(new Plan(productKey, product.amount(), baseline, toInsert,
                Math.max(1L, operation.crafts() * 2L)));
    }

    private static boolean outputReady(ProcessingCalculatorLedger.Entry entry,
                                       ProcessingCalculatorMachine machine) {
        StackKey key = StackKey.decode(entry.productKey());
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

    private static ChiselCalculatorBlockEntity calculator(Level level, BlockPos position) {
        if (level == null || position == null || !level.hasChunkAt(position)) return null;
        return ProcessingCalculatorBlockEntity.findAt(level, position)
                instanceof ChiselCalculatorBlockEntity chisel ? chisel : null;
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

    private record Plan(StackKey productKey, long productAmount, int baselineResult,
                        ItemStack input, long estimateTicks) { }

    private record Outcome(Plan plan, String error) {
        static Outcome ok(Plan plan) { return new Outcome(plan, null); }
        static Outcome failure(String error) { return new Outcome(null, error); }
        boolean accepted() { return error == null && plan != null; }
    }
}
