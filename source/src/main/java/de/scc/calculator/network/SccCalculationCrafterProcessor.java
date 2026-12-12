package de.scc.calculator.network;

import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.SccMachineProcessor;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/**
 * Real, idempotent machine processor for crafting-table recipes.
 *
 * <p>The Calculation Crafter is virtual: the scheduler has already reserved
 * the exact input lots in SCC storage, so dispatch only records a durable
 * receipt and consumes that escrow. The output becomes available after the
 * tier's advertised operation time and is inserted by the scheduler through
 * the normal storage receipts. Recipe matching is performed against the live
 * server recipe manager, never against a client-provided grid.</p>
 */
public final class SccCalculationCrafterProcessor implements SccMachineProcessor {
    public static final SccCalculationCrafterProcessor INSTANCE = new SccCalculationCrafterProcessor();
    public static final long MAX_BATCH = 1_000_000L;

    private static final int MAX_MATCH_NODES = 4_096;

    public SccCalculationCrafterProcessor() { }

    @Override
    public Validation validate(Level level, BlockPos position, Operation operation) {
        String error = planError(level, position, operation, true);
        return error == null ? Validation.accept() : Validation.reject(error);
    }

    @Override
    public DispatchResult dispatch(Level level, BlockPos position, Operation operation) {
        if (level == null || position == null || operation == null) {
            return DispatchResult.rejected("invalid_crafter_target");
        }
        SccCalculationCrafterLedger ledger = SccCalculationCrafterLedger.get(level);
        if (ledger == null) return DispatchResult.unknown("crafter_ledger_unavailable");

        String digest = digest(operation);
        String machineKey = SccCalculationCrafterBlockEntity.machineKey(position);
        SccCalculationCrafterLedger.Entry existing = ledger.byOperationId(operation.operationId());
        if (existing != null) {
            if (!existing.digest().equals(digest) || !existing.machineKey().equals(machineKey)) {
                return DispatchResult.rejected("operation_payload_mismatch");
            }
            return switch (existing.phase()) {
                case ACKNOWLEDGED -> DispatchResult.accepted();
                case FAILED -> DispatchResult.unknown(existing.reason().isEmpty()
                        ? "crafter_operation_failed" : existing.reason());
                case PREPARING -> resume(level, position, operation, ledger, existing);
            };
        }

        String error = planError(level, position, operation, true);
        if (error != null) return DispatchResult.rejected(error);
        SccCalculationCrafterBlockEntity crafter = crafter(level, position);
        if (crafter == null) return DispatchResult.rejected("crafter_machine_missing");

        long readyAt;
        try {
            long ticks = Math.multiplyExact((long) crafter.speed(), operation.crafts());
            readyAt = Math.addExact(level.getGameTime(), ticks);
        } catch (ArithmeticException overflow) {
            return DispatchResult.rejected("crafter_duration_overflow");
        }
        Product product = operation.products().getFirst();
        if (!ledger.begin(operation.operationId(), digest, machineKey,
                product.itemKey(), product.amount(), readyAt)) {
            return DispatchResult.unknown("crafter_ledger_rejected_intent");
        }
        return resume(level, position, operation, ledger, ledger.byOperationId(operation.operationId()));
    }

    @Override
    public OperationState state(Level level, BlockPos position, String operationId) {
        SccCalculationCrafterLedger.Entry entry = entry(level, operationId);
        if (entry == null) return OperationState.UNKNOWN;
        if (entry.phase() == SccCalculationCrafterLedger.Phase.FAILED) return OperationState.FAILED;
        if (entry.phase() == SccCalculationCrafterLedger.Phase.ACKNOWLEDGED) return OperationState.OUTPUT_READY;
        return level != null && level.getGameTime() >= entry.readyAt()
                ? OperationState.OUTPUT_READY : OperationState.RUNNING;
    }

    @Override
    public OutputSnapshot outputs(Level level, BlockPos position, String operationId) {
        SccCalculationCrafterLedger.Entry entry = entry(level, operationId);
        if (entry == null || entry.phase() == SccCalculationCrafterLedger.Phase.FAILED
                || level == null || level.getGameTime() < entry.readyAt()) {
            return new OutputSnapshot(operationId == null ? "unknown" : operationId, List.of(), false);
        }
        return new OutputSnapshot(operationId,
                List.of(new Product(entry.productKey(), entry.productAmount())), true);
    }

    @Override
    public boolean acknowledgeOutputs(Level level, BlockPos position, String operationId) {
        SccCalculationCrafterLedger ledger = SccCalculationCrafterLedger.get(level);
        if (ledger == null) return false;
        SccCalculationCrafterLedger.Entry entry = ledger.byOperationId(operationId);
        if (entry == null) return false;
        if (entry.phase() == SccCalculationCrafterLedger.Phase.ACKNOWLEDGED) return true;
        if (entry.phase() != SccCalculationCrafterLedger.Phase.PREPARING
                || level == null || level.getGameTime() < entry.readyAt()) return false;
        return ledger.markAcknowledged(operationId);
    }

    private DispatchResult resume(Level level, BlockPos position, Operation operation,
                                  SccCalculationCrafterLedger ledger,
                                  SccCalculationCrafterLedger.Entry entry) {
        if (entry == null || entry.phase() != SccCalculationCrafterLedger.Phase.PREPARING) {
            return DispatchResult.unknown("crafter_ledger_state_changed");
        }
        String error = planError(level, position, operation, false);
        if (error != null) {
            ledger.markFailed(operation.operationId(), error);
            return DispatchResult.unknown(error);
        }
        if (!entry.escrowConsumed()) {
            SccNetworkView network = SccNetworkCache.view(level, position);
            List<SccItemStore> stores = network == null ? List.of() : network.itemStores();
            if (!SccDurableMaterialEscrow.consume(operation.operationId(), stores)) {
                ledger.markFailed(operation.operationId(), "crafter_escrow_consume_failed");
                return DispatchResult.unknown("crafter_escrow_consume_failed");
            }
            if (!ledger.markEscrowConsumed(operation.operationId())) {
                return DispatchResult.unknown("crafter_ledger_consume_not_persisted");
            }
        }
        return DispatchResult.accepted();
    }

    private static SccCalculationCrafterLedger.Entry entry(Level level, String operationId) {
        SccCalculationCrafterLedger ledger = SccCalculationCrafterLedger.peek(level);
        return ledger == null ? null : ledger.byOperationId(operationId);
    }

    private static SccCalculationCrafterBlockEntity crafter(Level level, BlockPos position) {
        BlockEntity entity = level == null || position == null ? null : level.getBlockEntity(position);
        return entity instanceof SccCalculationCrafterBlockEntity crafter ? crafter : null;
    }

    private static String planError(Level level, BlockPos position, Operation operation,
                                    boolean checkCapacity) {
        if (level == null || level.isClientSide || position == null || operation == null) {
            return "invalid_crafter_target";
        }
        if (!level.hasChunkAt(position)) return "crafter_unloaded";
        SccCalculationCrafterBlockEntity crafter = crafter(level, position);
        if (crafter == null) return "crafter_machine_missing";
        if (!"minecraft:crafting".equals(operation.recipeType())) return "unsupported_recipe_type";
        if (operation.crafts() < 1L || operation.crafts() > MAX_BATCH) return "crafter_batch_limit";
        if (operation.products().size() != 1) return "crafter_requires_single_output";

        Product product = operation.products().getFirst();
        if (product.amount() < 1L || product.amount() > MAX_AMOUNT) return "crafter_product_limit";
        StackKey productKey = StackKey.decode(product.itemKey());
        if (productKey == null) return "crafter_product_invalid";

        String baseId = baseId(operation.recipeId());
        ResourceLocation recipeId = baseId == null ? null : ResourceLocation.tryParse(baseId);
        if (recipeId == null) return "crafter_recipe_invalid";
        RecipeHolder<?> holder = level.getRecipeManager().byKey(recipeId).orElse(null);
        if (holder == null) return "crafter_recipe_unavailable";
        Recipe<?> recipe = holder.value();
        if (!(recipe instanceof CraftingRecipe crafting) || recipe.getType() != RecipeType.CRAFTING) {
            return "crafter_recipe_not_crafting";
        }

        List<GridSlot> slots = gridSlots(recipe);
        if (slots == null) return "crafter_recipe_grid_invalid";
        List<Lot> lots = perCraftLots(operation);
        if (lots == null) return "crafter_ingredient_plan_invalid";

        List<ItemStack> grid = assign(slots, lots);
        if (grid == null) return "crafter_ingredients_do_not_match_recipe";
        CraftingInput input = CraftingInput.of(3, 3, grid);
        if (!crafting.matches(input, level)) return "crafter_recipe_mismatch";

        ItemStack assembled = crafting.assemble(input, level.registryAccess());
        if (assembled.isEmpty()) return "crafter_result_empty";
        if (!productKey.matches(assembled)) return "crafter_result_mismatch";
        long expectedAmount;
        try {
            expectedAmount = Math.multiplyExact((long) assembled.getCount(), operation.crafts());
        } catch (ArithmeticException overflow) {
            return "crafter_product_limit";
        }
        if (expectedAmount != product.amount()) return "crafter_product_amount_mismatch";

        if (checkCapacity) {
            SccCalculationCrafterLedger ledger = SccCalculationCrafterLedger.get(level);
            if (ledger == null) return "crafter_ledger_unavailable";
            if (ledger.busyCount(SccCalculationCrafterBlockEntity.machineKey(position))
                    >= crafter.capacity()) return "crafter_capacity_full";
        }
        return null;
    }

    /**
     * Maps the recipe's non-empty ingredient slots to a 3x3 crafting grid.
     * Shaped recipes keep their original row layout; shapeless (and custom
     * pattern-based recipes whose ingredient list does not match the pattern)
     * are packed into the first slots, which vanilla's shapeless matcher
     * accepts regardless of position.
     */
    private static List<GridSlot> gridSlots(Recipe<?> recipe) {
        List<net.minecraft.world.item.crafting.Ingredient> ingredients = recipe.getIngredients();
        if (ingredients == null || ingredients.isEmpty() || ingredients.size() > 9) return null;
        ShapedRecipePattern pattern = RecipeUtil.shapedPattern(recipe);
        boolean placedByPattern = pattern != null
                && pattern.width() > 0 && pattern.height() > 0
                && pattern.width() <= 3 && pattern.height() <= 3
                && ingredients.size() == pattern.width() * pattern.height();
        if (placedByPattern) {
            List<GridSlot> slots = new ArrayList<>();
            for (int row = 0; row < pattern.height(); row++) {
                for (int column = 0; column < pattern.width(); column++) {
                    net.minecraft.world.item.crafting.Ingredient ingredient =
                            ingredients.get(row * pattern.width() + column);
                    if (ingredient != null && !ingredient.isEmpty()) {
                        slots.add(new GridSlot(row * 3 + column, ingredient));
                    }
                }
            }
            return slots;
        }
        List<GridSlot> slots = new ArrayList<>();
        for (int index = 0; index < ingredients.size(); index++) {
            net.minecraft.world.item.crafting.Ingredient ingredient = ingredients.get(index);
            if (ingredient != null && !ingredient.isEmpty()) slots.add(new GridSlot(index, ingredient));
        }
        return slots;
    }

    private static List<Lot> perCraftLots(Operation operation) {
        if (operation.ingredients().size() > 9) return null;
        List<Lot> lots = new ArrayList<>();
        for (Ingredient ingredient : operation.ingredients()) {
            long perCraft;
            if (ingredient.consumed()) {
                if (ingredient.amount() % operation.crafts() != 0L) return null;
                perCraft = ingredient.amount() / operation.crafts();
            } else {
                perCraft = ingredient.amount();
            }
            if (perCraft < 1L || perCraft > 9L) return null;
            StackKey key = StackKey.decode(ingredient.itemKey());
            if (key == null) return null;
            lots.add(new Lot(key, perCraft));
        }
        return lots;
    }

    private static List<ItemStack> assign(List<GridSlot> slots, List<Lot> source) {
        ItemStack[] grid = new ItemStack[9];
        for (int index = 0; index < grid.length; index++) grid[index] = ItemStack.EMPTY;
        long[] remaining = new long[source.size()];
        for (int index = 0; index < source.size(); index++) remaining[index] = source.get(index).count();
        int[] visited = {0};
        return fill(slots, source, remaining, grid, 0, visited) ? List.of(grid) : null;
    }

    private static boolean fill(List<GridSlot> slots, List<Lot> lots, long[] remaining,
                                ItemStack[] grid, int slotIndex, int[] visited) {
        if (++visited[0] > MAX_MATCH_NODES) return false;
        if (slotIndex >= slots.size()) {
            for (long left : remaining) if (left != 0L) return false;
            return true;
        }
        GridSlot slot = slots.get(slotIndex);
        for (int lotIndex = 0; lotIndex < lots.size(); lotIndex++) {
            if (remaining[lotIndex] <= 0L) continue;
            ItemStack stack = lots.get(lotIndex).key().stack(1);
            if (!slot.ingredient().test(stack)) continue;
            grid[slot.gridIndex()] = stack;
            remaining[lotIndex]--;
            if (fill(slots, lots, remaining, grid, slotIndex + 1, visited)) return true;
            remaining[lotIndex]++;
            grid[slot.gridIndex()] = ItemStack.EMPTY;
        }
        return false;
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

    private record GridSlot(int gridIndex, net.minecraft.world.item.crafting.Ingredient ingredient) { }

    private record Lot(StackKey key, long count) { }
}
