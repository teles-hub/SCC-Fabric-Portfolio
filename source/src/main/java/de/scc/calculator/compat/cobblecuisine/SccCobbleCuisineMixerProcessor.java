package de.scc.calculator.compat.cobblecuisine;

import de.scc.calculator.SccLog;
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
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Real, idempotent machine processor for the CobbleCuisine Mixer.
 *
 * <p>The Mixer's own {@code serverTick} is a continuous loop: it keeps crafting
 * while ingredients and result space exist, without any operation identity,
 * output lock or acknowledgement. This processor therefore never enables that
 * loop. It validates one exact operation, records a durable intent in
 * {@link SccCobbleCuisineMixerLedger}, places the reserved ingredients, calls
 * the Mixer's own {@code consumeIngredients} exactly once, writes the result
 * into slot 9 and keeps it there until {@link #acknowledgeOutputs}, which the
 * SCC scheduler calls only after journaling its storage receipts.</p>
 */
public final class SccCobbleCuisineMixerProcessor implements SccMachineProcessor {
    public static final SccCobbleCuisineMixerProcessor INSTANCE = new SccCobbleCuisineMixerProcessor();

    private static final int RESULT_SLOT = CobbleCuisineMixer.RESULT_SLOT;
    private static final int CRAFTING_SLOTS = CobbleCuisineMixer.CRAFTING_SLOTS;
    private static final int SEASONING_START = CobbleCuisineMixer.SEASONING_START;
    private static final int SEASONING_SLOTS = CobbleCuisineMixer.SEASONING_SLOTS;

    public SccCobbleCuisineMixerProcessor() { }

    @Override
    public Validation validate(Level level, BlockPos position, Operation operation) {
        String reason = planError(level, position, operation);
        return reason == null ? Validation.accept() : Validation.reject(reason);
    }

    @Override
    public DispatchResult dispatch(Level level, BlockPos position, Operation operation) {
        String reason = planError(level, position, operation);
        if (reason != null) return DispatchResult.rejected(reason);

        SccCobbleCuisineMixerLedger ledger = SccCobbleCuisineMixerLedger.get(level);
        if (ledger == null) return DispatchResult.unknown("mixer_ledger_unavailable");
        String digest = digest(operation);
        String machineKey = machineKey(position);
        SccCobbleCuisineMixerLedger.Entry existing = ledger.byOperationId(operation.operationId());
        if (existing != null) {
            if (!existing.digest().equals(digest) || !existing.machineKey().equals(machineKey)) {
                return DispatchResult.rejected("operation_payload_mismatch");
            }
            return switch (existing.phase()) {
                case ACKNOWLEDGED, OUTPUT_READY -> DispatchResult.accepted();
                case FAILED -> DispatchResult.unknown(existing.reason().isEmpty()
                        ? "mixer_operation_failed" : existing.reason());
                case PREPARING -> resume(level, position, operation, ledger);
            };
        }
        if (!ledger.begin(operation.operationId(), digest, machineKey)) {
            return DispatchResult.unknown("mixer_ledger_rejected_intent");
        }
        return resume(level, position, operation, ledger);
    }

    @Override
    public OperationState state(Level level, BlockPos position, String operationId) {
        SccCobbleCuisineMixerLedger.Entry entry = entry(level, operationId);
        if (entry == null) return OperationState.UNKNOWN;
        return switch (entry.phase()) {
            case PREPARING -> OperationState.QUEUED;
            case OUTPUT_READY, ACKNOWLEDGED -> OperationState.OUTPUT_READY;
            case FAILED -> OperationState.FAILED;
        };
    }

    @Override
    public OutputSnapshot outputs(Level level, BlockPos position, String operationId) {
        SccCobbleCuisineMixerLedger.Entry entry = entry(level, operationId);
        if (entry == null || entry.phase() == SccCobbleCuisineMixerLedger.Phase.ACKNOWLEDGED
                || entry.phase() == SccCobbleCuisineMixerLedger.Phase.FAILED
                || entry.products().isEmpty()) {
            return new OutputSnapshot(operationId == null ? "unknown" : operationId, List.of(), false);
        }
        List<Product> products = new ArrayList<>();
        for (SccCobbleCuisineMixerLedger.Product product : entry.products()) {
            products.add(new Product(product.itemKey(), product.amount()));
        }
        Container container = CobbleCuisineMixer.mixerContainer(level, position);
        boolean complete = entry.phase() == SccCobbleCuisineMixerLedger.Phase.OUTPUT_READY
                && container != null && resultMatches(container, products);
        return new OutputSnapshot(operationId, products, complete);
    }

    @Override
    public boolean acknowledgeOutputs(Level level, BlockPos position, String operationId) {
        SccCobbleCuisineMixerLedger ledger = SccCobbleCuisineMixerLedger.get(level);
        if (ledger == null) return false;
        SccCobbleCuisineMixerLedger.Entry entry = ledger.byOperationId(operationId);
        if (entry == null) return false;
        if (entry.phase() == SccCobbleCuisineMixerLedger.Phase.ACKNOWLEDGED) return true;
        if (entry.phase() != SccCobbleCuisineMixerLedger.Phase.OUTPUT_READY) return false;

        Container container = CobbleCuisineMixer.mixerContainer(level, position);
        if (container == null) return false;
        List<Product> products = new ArrayList<>();
        for (SccCobbleCuisineMixerLedger.Product product : entry.products()) {
            products.add(new Product(product.itemKey(), product.amount()));
        }
        if (!resultMatches(container, products)) return false;
        ItemStack result = container.getItem(RESULT_SLOT);
        container.removeItem(RESULT_SLOT, result.getCount());
        container.setChanged();
        return ledger.markAcknowledged(operationId);
    }

    private DispatchResult resume(Level level, BlockPos position, Operation operation,
                                  SccCobbleCuisineMixerLedger ledger) {
        String operationId = operation.operationId();
        SccCobbleCuisineMixerLedger.Entry current = ledger.byOperationId(operationId);
        if (current == null || current.phase() != SccCobbleCuisineMixerLedger.Phase.PREPARING) {
            return DispatchResult.unknown("mixer_ledger_state_changed");
        }

        StackKey outputKey = StackKey.decode(operation.products().get(0).itemKey());
        if (outputKey == null) return fail(ledger, operationId, "product_key_invalid");
        Map<String, StackKey> ingredientKeys = new LinkedHashMap<>();
        for (Ingredient ingredient : operation.ingredients()) {
            StackKey key = StackKey.decode(ingredient.itemKey());
            if (key == null) return fail(ledger, operationId, "ingredient_key_invalid");
            ingredientKeys.putIfAbsent(ingredient.itemKey(), key);
        }

        BlockEntity entity = CobbleCuisineMixer.mixerEntity(level, position);
        if (!(entity instanceof Container container)
                || container.getContainerSize() < CobbleCuisineMixer.SIZE) {
            return fail(ledger, operationId, "mixer_container_missing");
        }
        if (!container.getItem(RESULT_SLOT).isEmpty()) {
            return fail(ledger, operationId, "mixer_result_slot_occupied");
        }
        // Seasonings are optional Cobblemon modifiers. The audited Mixer only
        // consumes them when the recipe tag and a SeasoningProcessor agree, so
        // an SCC operation cannot yet account for them.
        // shortcut: seasoning support, upgrade when SCC operations carry seasoning lots.
        for (int slot = SEASONING_START; slot < SEASONING_START + SEASONING_SLOTS; slot++) {
            if (!container.getItem(slot).isEmpty()) {
                return fail(ledger, operationId, "mixer_seasoning_slot_occupied");
            }
        }

        Recipe<?> recipe = resolveRecipe(level, operation.recipeId());
        if (recipe == null || !CobbleCuisineMixer.isMixerRecipe(recipe.getClass())) {
            return fail(ledger, operationId, "mixer_recipe_unavailable");
        }

        // Preflight on the planned layout before touching the world: a wrong
        // ingredient set or an unexpected result never mutates the Mixer.
        CraftingInput planned = input(operation);
        if (!matches(recipe, planned, level)) {
            return fail(ledger, operationId, "mixer_recipe_mismatch");
        }
        ItemStack result = craft(recipe, planned, level);
        if (result == null || result.isEmpty()) return fail(ledger, operationId, "mixer_craft_failed");
        if (!applySeasoning(recipe, result)) {
            return fail(ledger, operationId, "mixer_seasoning_api_missing");
        }
        Product expected = operation.products().get(0);
        if (result.getCount() != expected.amount() || !outputKey.matches(result)) {
            return fail(ledger, operationId, "mixer_result_mismatch");
        }

        Map<Integer, SccCobbleCuisineMixerLedger.Placement> recorded = new HashMap<>();
        for (SccCobbleCuisineMixerLedger.Placement placement : current.placements()) {
            recorded.put(placement.slot(), placement);
        }
        for (int slot = 0; slot < CRAFTING_SLOTS; slot++) {
            ItemStack present = container.getItem(slot);
            SccCobbleCuisineMixerLedger.Placement placement = recorded.get(slot);
            if (placement == null) {
                if (!present.isEmpty()) return fail(ledger, operationId, "mixer_input_slot_occupied");
                continue;
            }
            StackKey key = StackKey.decode(placement.itemKey());
            if (present.isEmpty() || key == null || !key.matches(present)
                    || present.getCount() != placement.amount()) {
                return fail(ledger, operationId, "mixer_placement_mismatch");
            }
        }

        if (!powered(entity)) return fail(ledger, operationId, "mixer_requires_power");
        if (!stop(entity)) return fail(ledger, operationId, "mixer_running_control_unavailable");

        for (int index = 0; index < operation.ingredients().size(); index++) {
            if (recorded.containsKey(index)) continue;
            Ingredient ingredient = operation.ingredients().get(index);
            ItemStack stack = ingredientKeys.get(ingredient.itemKey()).stack((int) ingredient.amount());
            if (!container.getItem(index).isEmpty()) {
                return fail(ledger, operationId, "mixer_input_slot_occupied");
            }
            container.setItem(index, stack.copy());
            container.setChanged();
            if (!ledger.place(operationId, new SccCobbleCuisineMixerLedger.Placement(
                    index, ingredient.itemKey(), ingredient.amount()))) {
                return fail(ledger, operationId, "mixer_placement_not_persisted");
            }
        }

        current = ledger.byOperationId(operationId);
        if (!current.escrowConsumed()) {
            SccNetworkView network = SccNetworkCache.view(level, position);
            List<SccItemStore> stores = network == null ? List.of() : network.itemStores();
            if (!SccDurableMaterialEscrow.consume(operationId, stores)) {
                return DispatchResult.unknown("escrow_consume_failed");
            }
            if (!ledger.markEscrowConsumed(operationId)) {
                return DispatchResult.unknown("mixer_ledger_consume_not_persisted");
            }
        }

        if (!matches(recipe, input(container), level)) {
            return fail(ledger, operationId, "mixer_recipe_mismatch");
        }
        Method consume = findMethod(entity.getClass(), "consumeIngredients", 1);
        if (consume == null) return fail(ledger, operationId, "mixer_consume_api_missing");
        // shortcut: the alpha only has a private consumeIngredients; upgrade to a
        // public upstream API if CobbleCuisine exposes one. Missing API fails closed.
        try {
            consume.setAccessible(true);
            consume.invoke(entity, recipe);
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
            SccLog.warn("cobblecuisine", "Mixer ingredient consumption failed at "
                    + position.toShortString());
            return fail(ledger, operationId, "mixer_consume_failed");
        }

        for (SccCobbleCuisineMixerLedger.Placement placement
                : ledger.byOperationId(operationId).placements()) {
            if (!container.getItem(placement.slot()).isEmpty()) {
                return fail(ledger, operationId, "mixer_consumption_incomplete");
            }
        }

        container.setItem(RESULT_SLOT, result.copy());
        container.setChanged();
        List<SccCobbleCuisineMixerLedger.Product> persistedProducts = operation.products().stream()
                .map(product -> new SccCobbleCuisineMixerLedger.Product(product.itemKey(), product.amount()))
                .toList();
        if (!ledger.markReady(operationId, persistedProducts)) {
            return fail(ledger, operationId, "mixer_output_not_persisted");
        }
        return DispatchResult.accepted();
    }

    private DispatchResult fail(SccCobbleCuisineMixerLedger ledger, String operationId, String reason) {
        ledger.markFailed(operationId, reason);
        return DispatchResult.unknown(reason);
    }

    private static SccCobbleCuisineMixerLedger.Entry entry(Level level, String operationId) {
        SccCobbleCuisineMixerLedger ledger = SccCobbleCuisineMixerLedger.peek(level);
        return ledger == null ? null : ledger.byOperationId(operationId);
    }

    private static boolean resultMatches(Container container, List<Product> products) {
        if (products.size() != 1) return false;
        ItemStack result = container.getItem(RESULT_SLOT);
        StackKey key = StackKey.decode(products.get(0).itemKey());
        return key != null && key.matches(result) && result.getCount() == products.get(0).amount();
    }

    private static boolean powered(BlockEntity entity) {
        Method method = findMethod(entity.getClass(), "hasRequiredPower", 0);
        if (method == null) return false;
        try {
            method.setAccessible(true);
            return Boolean.TRUE.equals(method.invoke(entity));
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
            return false;
        }
    }

    private static boolean stop(BlockEntity entity) {
        Method method = findMethod(entity.getClass(), "setRunning", 1);
        if (method == null) return false;
        try {
            method.setAccessible(true);
            method.invoke(entity, false);
            return true;
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
            return false;
        }
    }

    private static Recipe<?> resolveRecipe(Level level, String recipeId) {
        if (level == null || recipeId == null) return null;
        String baseId = recipeId;
        int suffix = baseId.indexOf('#');
        if (suffix >= 0) baseId = baseId.substring(0, suffix);
        ResourceLocation parsed = ResourceLocation.tryParse(baseId);
        if (parsed == null) return null;
        return level.getRecipeManager().byKey(parsed).map(RecipeHolder::value).orElse(null);
    }

    private static boolean matches(Recipe<?> recipe, CraftingInput input, Level level) {
        Method method = findMethod(recipe.getClass(), "matches", 2);
        if (method == null) return false;
        try {
            method.setAccessible(true);
            return Boolean.TRUE.equals(method.invoke(recipe, input, level));
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
            return false;
        }
    }

    private static ItemStack craft(Recipe<?> recipe, CraftingInput input, Level level) {
        Method method = findMethod(recipe.getClass(), "craft", 2);
        if (method == null) return null;
        try {
            method.setAccessible(true);
            Object value = method.invoke(recipe, input, level.registryAccess());
            return value instanceof ItemStack stack ? stack : null;
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
            return null;
        }
    }

    private static boolean applySeasoning(Recipe<?> recipe, ItemStack result) {
        Method method = findMethod(recipe.getClass(), "applySeasoning", 2);
        if (method == null) return false;
        try {
            method.setAccessible(true);
            method.invoke(recipe, result, List.<ItemStack>of());
            return true;
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
            return false;
        }
    }

    private static Method findMethod(Class<?> type, String name, int parameters) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == parameters) return method;
            }
        }
        return null;
    }

    private static String planError(Level level, BlockPos position, Operation operation) {
        if (level == null || level.isClientSide || position == null || operation == null) {
            return "invalid_mixer_target";
        }
        if (operation.crafts() != 1L) return "mixer_requires_single_craft";
        ResourceLocation type = ResourceLocation.tryParse(operation.recipeType());
        if (!CobbleCuisineMixer.RECIPE_TYPE.equals(type)) return "unsupported_recipe_type";
        if (operation.ingredients().isEmpty()
                || operation.ingredients().size() > CRAFTING_SLOTS) {
            return "invalid_ingredient_count";
        }
        for (Ingredient ingredient : operation.ingredients()) {
            if (ingredient.amount() != 1L || !ingredient.consumed()) {
                return "mixer_requires_unit_consumed_inputs";
            }
        }
        if (operation.products().size() != 1 || operation.products().get(0).amount() < 1L) {
            return "invalid_product_plan";
        }
        return null;
    }

    private static String machineKey(BlockPos position) {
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
            for (byte value : hash) hex.append(Character.forDigit((value >> 4) & 0xF, 16))
                    .append(Character.forDigit(value & 0xF, 16));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    /** Read-only 2x3 input built exactly like the Mixer's own serverTick. */
    private static CraftingInput input(Container container) {
        List<ItemStack> stacks = new ArrayList<>(CRAFTING_SLOTS);
        for (int slot = 0; slot < CRAFTING_SLOTS; slot++) stacks.add(container.getItem(slot));
        return CraftingInput.of(2, 3, stacks);
    }

    private static CraftingInput input(Operation operation) {
        List<ItemStack> stacks = new ArrayList<>(CRAFTING_SLOTS);
        for (int slot = 0; slot < CRAFTING_SLOTS; slot++) {
            stacks.add(slot < operation.ingredients().size()
                    ? StackKey.decode(operation.ingredients().get(slot).itemKey())
                    .stack((int) operation.ingredients().get(slot).amount())
                    : ItemStack.EMPTY);
        }
        return CraftingInput.of(2, 3, stacks);
    }
}
