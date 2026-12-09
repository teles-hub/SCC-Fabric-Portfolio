package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.SccMachineProcessor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Recipe matching for the Processing Calculator.
 *
 * <p>Custom book recipes are resolved against the calculator that owns them;
 * every other operation is checked against the live server recipe manager, so
 * a client can never invent an ingredient list or a result. The plan also
 * proves that the machine inventory can accept every input before anything is
 * dispatched.</p>
 */
public final class ProcessingCalculatorRecipes {
    private ProcessingCalculatorRecipes() { }

    public record Plan(StackKey productKey, long productAmount, int baselineResult,
                       List<ItemStack> inputs, long estimateTicks) { }

    public record Outcome(Plan plan, String error) {
        public static Outcome ok(Plan plan) { return new Outcome(plan, null); }
        public static Outcome failure(String error) { return new Outcome(null, error); }
        public boolean accepted() { return error == null && plan != null; }
    }

    public static Outcome plan(Level level, ProcessingCalculatorMachineBlockEntity calculator,
                               SccMachineProcessor.Operation operation,
                               ProcessingCalculatorMachine machine) {
        if (level == null || level.isClientSide || calculator == null || operation == null) {
            return Outcome.failure("invalid_calculator_target");
        }
        if (machine == null) return Outcome.failure("calculator_machine_missing");
        if (operation.crafts() < 1L) return Outcome.failure("calculator_batch_limit");
        if (operation.products().size() != 1) return Outcome.failure("calculator_requires_single_output");
        SccMachineProcessor.Product product = operation.products().getFirst();
        StackKey productKey = StackKey.decode(product.itemKey());
        if (productKey == null || product.amount() < 1L) return Outcome.failure("calculator_product_invalid");

        String baseId = baseId(operation.recipeId());
        if (baseId == null) return Outcome.failure("calculator_recipe_invalid");

        List<ItemStack> inputs = new ArrayList<>();
        long estimateTicks = (long) calculator.tierFromBlock().ticksPerOperation * operation.crafts();
        if (baseId.startsWith("scc:custom/")) {
            if (!(calculator instanceof CustomProcessingCalculatorBlockEntity custom)) {
                return Outcome.failure("calculator_custom_recipe_missing");
            }
            CustomProcessingCalculatorBlockEntity.CustomRecipe recipe = custom.byId(baseId);
            if (recipe == null) return Outcome.failure("calculator_custom_recipe_missing");
            if (!productKey.matches(recipe.output().stack(1))) {
                return Outcome.failure("calculator_custom_result_mismatch");
            }
            long expected;
            try {
                expected = Math.multiplyExact((long) recipe.outputCount(), operation.crafts());
            } catch (ArithmeticException overflow) {
                return Outcome.failure("calculator_product_limit");
            }
            if (expected != product.amount()) return Outcome.failure("calculator_custom_amount_mismatch");
            for (SccMachineProcessor.Ingredient ingredient : operation.ingredients()) {
                StackKey key = StackKey.decode(ingredient.itemKey());
                if (key == null) return Outcome.failure("calculator_ingredient_invalid");
                inputs.add(key.stack((int) Math.min(Integer.MAX_VALUE, ingredient.amount())));
            }
            if (!coversCustom(recipe, operation)) return Outcome.failure("calculator_custom_ingredients_mismatch");
        } else {
            ResourceLocation recipeId = ResourceLocation.tryParse(baseId);
            if (recipeId == null) return Outcome.failure("calculator_recipe_invalid");
            RecipeHolder<?> holder = level.getRecipeManager().byKey(recipeId).orElse(null);
            if (holder == null) return Outcome.failure("calculator_recipe_unavailable");
            Recipe<?> recipe = holder.value();
            ResourceLocation typeId = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
            if (typeId != null && !operation.recipeType().isBlank() && !typeId.toString().equals(operation.recipeType())) {
                return Outcome.failure("calculator_recipe_type_mismatch");
            }
            ItemStack result = recipe.getResultItem(level.registryAccess());
            if (result.isEmpty() || !productKey.matches(result)) {
                return Outcome.failure("calculator_recipe_result_mismatch");
            }
            if (recipe instanceof net.minecraft.world.item.crafting.AbstractCookingRecipe cooking) {
                estimateTicks = (long) cooking.getCookingTime() * operation.crafts();
            }
            long expected;
            try {
                expected = Math.multiplyExact((long) result.getCount(), operation.crafts());
            } catch (ArithmeticException overflow) {
                return Outcome.failure("calculator_product_limit");
            }
            if (expected != product.amount()) return Outcome.failure("calculator_product_amount_mismatch");
            if (!coversIngredients(recipe, operation)) return Outcome.failure("calculator_ingredients_do_not_match_recipe");
            for (SccMachineProcessor.Ingredient ingredient : operation.ingredients()) {
                StackKey key = StackKey.decode(ingredient.itemKey());
                if (key == null) return Outcome.failure("calculator_ingredient_invalid");
                inputs.add(key.stack((int) Math.min(Integer.MAX_VALUE, ingredient.amount())));
            }
        }

        if (product.amount() > 64L) return Outcome.failure("calculator_output_limit");
        for (ItemStack input : inputs) {
            ItemStack remaining = insertAll(machine, input, true);
            if (!remaining.isEmpty()) return Outcome.failure("calculator_machine_full");
        }
        int baseline = (int) Math.min(Integer.MAX_VALUE, machine.countMatching(productKey::matches));
        return Outcome.ok(new Plan(productKey, product.amount(), baseline,
                List.copyOf(inputs), Math.max(1L, estimateTicks)));
    }

    /** Each non-empty recipe ingredient must be satisfied by a distinct operation lot. */
    private static boolean coversIngredients(Recipe<?> recipe, SccMachineProcessor.Operation operation) {
        List<ItemStack> available = new ArrayList<>();
        for (SccMachineProcessor.Ingredient ingredient : operation.ingredients()) {
            StackKey key = StackKey.decode(ingredient.itemKey());
            if (key == null) return false;
            available.add(key.stack(1));
        }
        for (Ingredient ingredient : recipe.getIngredients()) {
            if (ingredient == null || ingredient.isEmpty()) continue;
            int found = -1;
            for (int index = 0; index < available.size(); index++) {
                if (ingredient.test(available.get(index))) { found = index; break; }
            }
            if (found < 0) return false;
            available.remove(found);
        }
        return true;
    }

    /**
     * The custom recipe's per-run multiset must equal the operation's per-run
     * multiset. Operation amounts of consumed ingredients are scaled by
     * {@link SccMachineProcessor.Operation#crafts()}, so they are normalised
     * back to one run and then summed by {@link StackKey} before comparing the
     * totals. Comparing lot by lot rejected recipes whose ingredient count is
     * greater than one.
     */
    private static boolean coversCustom(CustomProcessingCalculatorBlockEntity.CustomRecipe recipe,
                                        SccMachineProcessor.Operation operation) {
        Map<StackKey, Long> required = new LinkedHashMap<>();
        try {
            for (CustomProcessingCalculatorBlockEntity.CustomRecipe.Entry entry : recipe.inputs()) {
                required.merge(entry.key(), (long) entry.count(), Math::addExact);
            }
            Map<StackKey, Long> available = new LinkedHashMap<>();
            for (SccMachineProcessor.Ingredient ingredient : operation.ingredients()) {
                StackKey key = StackKey.decode(ingredient.itemKey());
                if (key == null) return false;
                long amount = ingredient.amount();
                if (ingredient.consumed()) {
                    if (amount % operation.crafts() != 0L) return false;
                    amount /= operation.crafts();
                }
                if (amount < 1L) return false;
                available.merge(key, amount, Math::addExact);
            }
            return required.equals(available);
        } catch (ArithmeticException overflow) {
            return false;
        }
    }

    public static ItemStack insertAll(ProcessingCalculatorMachine machine, ItemStack stack, boolean simulate) {
        if (machine == null || stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack remaining = stack.copy();
        for (int slot = 0; slot < machine.getSlots() && !remaining.isEmpty(); slot++) {
            remaining = machine.insertItem(slot, remaining, simulate);
        }
        return remaining;
    }

    public static String baseId(String recipeId) {
        if (recipeId == null || recipeId.isBlank()) return null;
        int suffix = recipeId.indexOf('#');
        return suffix < 0 ? recipeId : recipeId.substring(0, suffix);
    }
}
