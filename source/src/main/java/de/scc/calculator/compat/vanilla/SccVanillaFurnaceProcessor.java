package de.scc.calculator.compat.vanilla;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SccDurableMaterialEscrow;
import de.scc.calculator.network.SccItemStore;
import de.scc.calculator.network.SccNetworkCache;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.platform.SccMachineProcessor;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/**
 * Real, idempotent processor for vanilla furnaces, blast furnaces and smokers.
 *
 * <p>The machine stays a vanilla block entity. SCC validates the cooking
 * recipe, inserts the reserved input (one item per craft), requires enough
 * pre-existing machine fuel, and records a durable receipt before touching the
 * world. The scheduler polls {@link #state} and inserts the observed output
 * into SCC storage before {@link #acknowledgeOutputs} removes it from the
 * result slot.</p>
 *
 * <p>Fuel is deliberately never taken from the network: the durable escrow
 * contract has no fuel lot, so silently withdrawing extra items would corrupt
 * material accounting. A furnace without enough fuel is rejected instead.</p>
 */
public final class SccVanillaFurnaceProcessor implements SccMachineProcessor {
    public static final SccVanillaFurnaceProcessor INSTANCE = new SccVanillaFurnaceProcessor();

    public static final int INPUT_SLOT = 0;
    public static final int FUEL_SLOT = 1;
    public static final int RESULT_SLOT = 2;
    public static final int MAX_BATCH = 64;

    private static final long DEADLINE_FACTOR = 3L;
    private static final long DEADLINE_SLACK_TICKS = 600L;

    public SccVanillaFurnaceProcessor() { }

    @Override
    public Validation validate(Level level, BlockPos position, Operation operation) {
        Prepared prepared = prepare(level, position, operation, false, true, false);
        return prepared.error() == null ? Validation.accept() : Validation.reject(prepared.error());
    }

    @Override
    public DispatchResult dispatch(Level level, BlockPos position, Operation operation) {
        if (level == null || position == null || operation == null) {
            return DispatchResult.rejected("invalid_furnace_target");
        }
        SccVanillaFurnaceLedger ledger = SccVanillaFurnaceLedger.get(level);
        if (ledger == null) return DispatchResult.unknown("furnace_ledger_unavailable");

        String digest = digest(operation);
        String machineKey = position.getX() + "," + position.getY() + "," + position.getZ();
        SccVanillaFurnaceLedger.Entry existing = ledger.byOperationId(operation.operationId());
        if (existing != null) {
            if (!existing.digest().equals(digest) || !existing.machineKey().equals(machineKey)) {
                return DispatchResult.rejected("operation_payload_mismatch");
            }
            return switch (existing.phase()) {
                case ACKNOWLEDGED -> DispatchResult.accepted();
                case FAILED -> DispatchResult.unknown(existing.reason().isEmpty()
                        ? "furnace_operation_failed" : existing.reason());
                case PREPARING -> resume(level, position, operation, ledger, existing);
            };
        }

        Prepared prepared = prepare(level, position, operation, false, true, false);
        if (prepared.error() != null) return DispatchResult.rejected(prepared.error());
        Plan plan = prepared.plan();
        long deadline;
        try {
            long cooking = Math.multiplyExact((long) plan.recipe().getCookingTime(), plan.crafts());
            deadline = Math.addExact(
                    Math.addExact(level.getGameTime(),
                            Math.multiplyExact(cooking, DEADLINE_FACTOR)),
                    DEADLINE_SLACK_TICKS);
        } catch (ArithmeticException overflow) {
            return DispatchResult.rejected("furnace_deadline_overflow");
        }
        if (!ledger.begin(operation.operationId(), digest, machineKey,
                plan.productKey().encode(), plan.productAmount(), plan.baselineResult(), deadline)) {
            return DispatchResult.unknown("furnace_ledger_rejected_intent");
        }
        return resume(level, position, operation, ledger, ledger.byOperationId(operation.operationId()));
    }

    @Override
    public OperationState state(Level level, BlockPos position, String operationId) {
        SccVanillaFurnaceLedger.Entry entry = entry(level, operationId);
        if (entry == null) return OperationState.UNKNOWN;
        if (entry.phase() == SccVanillaFurnaceLedger.Phase.ACKNOWLEDGED) {
            return OperationState.OUTPUT_READY;
        }
        if (entry.phase() == SccVanillaFurnaceLedger.Phase.FAILED) {
            return OperationState.FAILED;
        }
        BlockEntity entity = level == null || position == null ? null : level.getBlockEntity(position);
        if (!(entity instanceof Container container)) return OperationState.UNKNOWN;
        ItemStack result = container.getItem(RESULT_SLOT);
        if (outputReady(entry, result)) return OperationState.OUTPUT_READY;
        if (!result.isEmpty() && !productMatches(entry, result)) return OperationState.FAILED;
        if (level.getGameTime() > entry.deadline()) return OperationState.FAILED;
        return OperationState.RUNNING;
    }

    @Override
    public OutputSnapshot outputs(Level level, BlockPos position, String operationId) {
        SccVanillaFurnaceLedger.Entry entry = entry(level, operationId);
        if (entry == null) {
            return new OutputSnapshot(operationId == null ? "unknown" : operationId, List.of(), false);
        }
        if (entry.phase() == SccVanillaFurnaceLedger.Phase.ACKNOWLEDGED) {
            return new OutputSnapshot(operationId,
                    List.of(new Product(entry.productKey(), entry.productAmount())), true);
        }
        if (entry.phase() != SccVanillaFurnaceLedger.Phase.PREPARING) {
            return new OutputSnapshot(operationId, List.of(), false);
        }
        BlockEntity entity = level == null || position == null ? null : level.getBlockEntity(position);
        if (!(entity instanceof Container container)) {
            return new OutputSnapshot(operationId, List.of(), false);
        }
        ItemStack result = container.getItem(RESULT_SLOT);
        if (!outputReady(entry, result)) {
            return new OutputSnapshot(operationId, List.of(), false);
        }
        return new OutputSnapshot(operationId,
                List.of(new Product(entry.productKey(), entry.productAmount())), true);
    }

    @Override
    public boolean acknowledgeOutputs(Level level, BlockPos position, String operationId) {
        SccVanillaFurnaceLedger ledger = SccVanillaFurnaceLedger.get(level);
        if (ledger == null) return false;
        SccVanillaFurnaceLedger.Entry entry = ledger.byOperationId(operationId);
        if (entry == null) return false;
        if (entry.phase() == SccVanillaFurnaceLedger.Phase.ACKNOWLEDGED) return true;
        if (entry.phase() != SccVanillaFurnaceLedger.Phase.PREPARING) return false;

        BlockEntity entity = level == null || position == null ? null : level.getBlockEntity(position);
        if (!(entity instanceof Container container)) return false;
        ItemStack result = container.getItem(RESULT_SLOT);
        if (!outputReady(entry, result)) return false;
        container.removeItem(RESULT_SLOT,
                (int) Math.min(entry.productAmount(), Integer.MAX_VALUE));
        container.setChanged();
        return ledger.markAcknowledged(operationId);
    }

    private DispatchResult resume(Level level, BlockPos position, Operation operation,
                                  SccVanillaFurnaceLedger ledger,
                                  SccVanillaFurnaceLedger.Entry entry) {
        if (entry == null || entry.phase() != SccVanillaFurnaceLedger.Phase.PREPARING) {
            return DispatchResult.unknown("furnace_ledger_state_changed");
        }
        if (state(level, position, operation.operationId()) == OperationState.FAILED) {
            ledger.markFailed(operation.operationId(), "furnace_deadline_expired");
            return DispatchResult.unknown("furnace_deadline_expired");
        }
        boolean escrowConsumed = entry.escrowConsumed();
        Prepared prepared = prepare(level, position, operation, true, !escrowConsumed, escrowConsumed);
        if (prepared.error() != null) {
            ledger.markFailed(operation.operationId(), prepared.error());
            // Before escrow consumption the scheduler may still roll the
            // reservation back. Afterwards the operation needs reconciliation.
            return escrowConsumed
                    ? DispatchResult.unknown(prepared.error())
                    : DispatchResult.rejected(prepared.error());
        }
        Plan plan = prepared.plan();
        if (!escrowConsumed) {
            Container container = plan.container();
            if (container.getItem(INPUT_SLOT).isEmpty()) {
                container.setItem(INPUT_SLOT, plan.inputKey().stack((int) plan.crafts()));
                container.setChanged();
            }
            SccNetworkView network = SccNetworkCache.view(level, position);
            List<SccItemStore> stores = network == null ? List.of() : network.itemStores();
            if (!SccDurableMaterialEscrow.consume(operation.operationId(), stores)) {
                return DispatchResult.unknown("escrow_consume_failed");
            }
            if (!ledger.markEscrowConsumed(operation.operationId())) {
                return DispatchResult.unknown("furnace_ledger_consume_not_persisted");
            }
        }
        return DispatchResult.accepted();
    }

    private static boolean outputReady(SccVanillaFurnaceLedger.Entry entry, ItemStack result) {
        if (!productMatches(entry, result)) return false;
        long required;
        try {
            required = Math.addExact(entry.baselineResult(), entry.productAmount());
        } catch (ArithmeticException overflow) {
            return false;
        }
        return result.getCount() >= required;
    }

    private static boolean productMatches(SccVanillaFurnaceLedger.Entry entry, ItemStack result) {
        StackKey key = StackKey.decode(entry.productKey());
        return key != null && key.matches(result);
    }

    private static SccVanillaFurnaceLedger.Entry entry(Level level, String operationId) {
        SccVanillaFurnaceLedger ledger = SccVanillaFurnaceLedger.peek(level);
        return ledger == null ? null : ledger.byOperationId(operationId);
    }

    private static Prepared prepare(Level level, BlockPos position, Operation operation,
                                    boolean allowExistingInput, boolean requireFuel,
                                    boolean escrowConsumed) {
        if (level == null || level.isClientSide || position == null || operation == null) {
            return Prepared.failure("invalid_furnace_target");
        }
        if (!level.hasChunkAt(position)) return Prepared.failure("furnace_unloaded");
        BlockEntity entity = level.getBlockEntity(position);
        if (!(entity instanceof AbstractFurnaceBlockEntity furnace)) {
            return Prepared.failure("furnace_machine_missing");
        }
        SccVanillaFurnaceKind kind = SccVanillaFurnaceKind.of(entity);
        if (kind == null) return Prepared.failure("unsupported_furnace");
        if (!kind.matchesType(operation.recipeType())) {
            return Prepared.failure("unsupported_recipe_type");
        }
        if (operation.crafts() < 1L || operation.crafts() > MAX_BATCH) {
            return Prepared.failure("furnace_batch_limit");
        }
        if (operation.ingredients().size() != 1) {
            return Prepared.failure("furnace_requires_single_input");
        }
        Ingredient ingredient = operation.ingredients().get(0);
        if (!ingredient.consumed() || ingredient.amount() != operation.crafts()) {
            return Prepared.failure("furnace_requires_unit_consumed_input");
        }
        if (operation.products().size() != 1) {
            return Prepared.failure("furnace_requires_single_output");
        }
        Product product = operation.products().get(0);
        if (product.amount() < 1L || product.amount() > MAX_BATCH) {
            return Prepared.failure("furnace_product_limit");
        }
        StackKey inputKey = StackKey.decode(ingredient.itemKey());
        StackKey productKey = StackKey.decode(product.itemKey());
        if (inputKey == null || productKey == null) return Prepared.failure("furnace_key_invalid");

        String baseId = baseId(operation.recipeId());
        ResourceLocation recipeId = baseId == null ? null : ResourceLocation.tryParse(baseId);
        if (recipeId == null) return Prepared.failure("furnace_recipe_invalid");
        RecipeHolder<? extends AbstractCookingRecipe> holder =
                findRecipe(level, kind, recipeId, inputKey.stack(1));
        if (holder == null) return Prepared.failure("furnace_recipe_unavailable");
        AbstractCookingRecipe recipe = holder.value();
        ItemStack recipeResult = recipe.getResultItem(level.registryAccess());
        if (recipeResult.isEmpty() || !productKey.matches(recipeResult)) {
            return Prepared.failure("furnace_recipe_result_mismatch");
        }
        long expectedOutput;
        try {
            expectedOutput = Math.multiplyExact((long) recipeResult.getCount(), operation.crafts());
        } catch (ArithmeticException overflow) {
            return Prepared.failure("furnace_product_limit");
        }
        if (expectedOutput != product.amount()) {
            return Prepared.failure("furnace_product_amount_mismatch");
        }
        if (recipe.getCookingTime() < 1) return Prepared.failure("furnace_recipe_invalid");

        Container container = furnace;
        ItemStack result = container.getItem(RESULT_SLOT);
        if (!result.isEmpty() && !productKey.matches(result)) {
            return Prepared.failure("furnace_result_slot_occupied");
        }
        ItemStack input = container.getItem(INPUT_SLOT);
        boolean mayInsert = !escrowConsumed && input.isEmpty();
        if (mayInsert) {
            if (!result.isEmpty() && result.getCount() + product.amount() > result.getMaxStackSize()) {
                return Prepared.failure("furnace_result_slot_full");
            }
            if (product.amount() > result.getMaxStackSize()) {
                return Prepared.failure("furnace_result_slot_full");
            }
        }

        if (!input.isEmpty()) {
            if (!allowExistingInput) return Prepared.failure("furnace_input_slot_occupied");
            if (!inputKey.matches(input)) return Prepared.failure("furnace_input_slot_occupied");
            if (input.getCount() > operation.crafts()) return Prepared.failure("furnace_input_excess");
        } else if (requireFuel) {
            ItemStack fuel = container.getItem(FUEL_SLOT);
            if (fuel.isEmpty() || !AbstractFurnaceBlockEntity.isFuel(fuel)) {
                return Prepared.failure("furnace_fuel_missing");
            }
            int unit = AbstractFurnaceBlockEntity.getFuel().getOrDefault(fuel.getItem(), 0);
            long available;
            long required;
            try {
                available = Math.multiplyExact((long) unit, fuel.getCount());
                required = Math.multiplyExact(
                        Math.multiplyExact((long) recipe.getCookingTime(), operation.crafts()),
                        kind.fuelMultiplier());
            } catch (ArithmeticException overflow) {
                return Prepared.failure("furnace_fuel_overflow");
            }
            if (unit <= 0 || available < required) {
                return Prepared.failure("furnace_fuel_insufficient");
            }
        }
        return Prepared.ok(new Plan(kind, container, recipe, inputKey, productKey,
                product.amount(), operation.crafts(), result.getCount()));
    }

    @SuppressWarnings("unchecked")
    private static RecipeHolder<? extends AbstractCookingRecipe> findRecipe(
            Level level, SccVanillaFurnaceKind kind, ResourceLocation recipeId, ItemStack input) {
        RecipeType<AbstractCookingRecipe> type =
                (RecipeType<AbstractCookingRecipe>) (RecipeType<?>) kind.recipeType();
        return level.getRecipeManager()
                .getRecipeFor(type, new SingleRecipeInput(input), level, recipeId)
                .orElse(null);
    }

    private static String baseId(String recipeId) {
        if (recipeId == null || recipeId.isBlank()) return null;
        int suffix = recipeId.indexOf('#');
        return suffix < 0 ? recipeId : recipeId.substring(0, suffix);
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

    private record Plan(SccVanillaFurnaceKind kind, Container container,
                        AbstractCookingRecipe recipe, StackKey inputKey, StackKey productKey,
                        long productAmount, long crafts, int baselineResult) { }

    private record Prepared(Plan plan, String error) {
        private static Prepared ok(Plan plan) { return new Prepared(plan, null); }
        private static Prepared failure(String reason) { return new Prepared(null, reason); }
    }
}
