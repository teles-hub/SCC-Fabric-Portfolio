package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.SccMachineProcessor;
import de.scc.calculator.platform.storage.SccFluidStack;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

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
 *
 * <p>Custom recipes carry the full original model, so the plan also carries
 * their fluid demand (recipe fluids plus consumed substance fluids) and checks
 * it transactionally against the network fluid stores and the machine fluid
 * handler without committing anything.</p>
 */
public final class ProcessingCalculatorRecipes {
    private ProcessingCalculatorRecipes() { }

    /** One fluid demand of an operation, in mB. */
    public record FluidLot(String fluidId, long amountMb) {
        public FluidLot {
            if (fluidId == null || fluidId.isBlank() || amountMb < 1L) {
                throw new IllegalArgumentException("Invalid processing calculator fluid lot");
            }
        }
    }

    public record Plan(StackKey productKey, long productAmount, int baselineResult,
                       List<ItemStack> inputs, List<FluidLot> fluids, long estimateTicks) { }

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
        List<FluidLot> fluids = List.of();
        long estimateTicks = (long) calculator.tierFromBlock().ticksPerOperation * operation.crafts();
        if (baseId.startsWith("scc:custom/")) {
            if (!(calculator instanceof CustomProcessingCalculatorBlockEntity custom)) {
                return Outcome.failure("calculator_custom_recipe_missing");
            }
            CustomRecipe recipe = custom.byId(baseId);
            if (recipe == null) return Outcome.failure("calculator_custom_recipe_missing");
            CustomRecipe.Out main = recipe.main();
            if (main == null || !productKey.matches(main.item().stack(1))) {
                return Outcome.failure("calculator_custom_result_mismatch");
            }
            // The port's machine layer is item-based. Fluid or chemical outputs stay
            // representable in the book but cannot be acknowledged by the ledger.
            // shortcut: the ledger records one item product; accept fluid/chemical
            // outputs when it can persist a resource kind and amount.
            if (SubstanceItem.fluidOf(main.item()) != null) {
                return Outcome.failure("calculator_fluid_output_unavailable");
            }
            if (SubstanceItem.chemicalOf(main.item()) != null) {
                return Outcome.failure("calculator_chemical_output_unavailable");
            }
            long expected;
            try {
                expected = Math.multiplyExact((long) main.count(), operation.crafts());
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
            // The port has network chemical stores but no machine-side chemical capability
            // (Mekanism is absent), so a chemical input is rejected instead of being voided.
            // The book still stores it, exactly like the original stored the recipe.
            // shortcut: no chemical machine sink; feed network chemicals when a
            // chemical Transfer API or Mekanism bridge is ported.
            if (!recipe.chemicalNotes().isEmpty()) return Outcome.failure("calculator_chemical_input_unavailable");
            fluids = fluidLots(recipe, operation.crafts());
            if (fluids == null) return Outcome.failure("calculator_fluid_limit");
            if (!fluids.isEmpty()) {
                Storage<FluidVariant> target = calculator.machineFluidHandler();
                if (target == null) return Outcome.failure("calculator_machine_no_fluid_handler");
                if (!feedFluids(calculator.networkView(), target, fluids, true)) {
                    return Outcome.failure("calculator_fluid_unavailable");
                }
            }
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
                List.copyOf(inputs), fluids, Math.max(1L, estimateTicks)));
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
     * The custom recipe's per-run item multiset must match the operation's
     * per-run multiset, using the original {@code matches} rules: the main
     * output and substance inputs are not machine item inputs, consumed entries
     * are summed and kept entries take their maximum. Operation amounts of
     * consumed ingredients are scaled by {@link SccMachineProcessor.Operation#crafts()},
     * so they are normalised back to one run first.
     */
    private static boolean coversCustom(CustomRecipe recipe, SccMachineProcessor.Operation operation) {
        Map<StackKey, long[]> required = new LinkedHashMap<>();
        StackKey main = recipe.main() == null ? null : recipe.main().item();
        try {
            for (CustomRecipe.In entry : recipe.inputs()) {
                if (entry.item() == null) return false;
                if (entry.item().equals(main) || CustomRecipe.substanceInput(entry)) continue;
                long[] lot = required.computeIfAbsent(CustomRecipe.planKey(entry.item()), ignored -> new long[2]);
                if (entry.consumed()) lot[0] = Math.addExact(lot[0], entry.count());
                else lot[1] = Math.max(lot[1], entry.count());
            }
            int matched = 0;
            for (SccMachineProcessor.Ingredient ingredient : operation.ingredients()) {
                StackKey key = StackKey.decode(ingredient.itemKey());
                if (key == null) return false;
                long amount = ingredient.amount();
                if (ingredient.consumed()) {
                    if (amount % operation.crafts() != 0L) return false;
                    amount /= operation.crafts();
                }
                long[] lot = required.get(key);
                if (lot == null) return false;
                long wanted = Math.max(1L, Math.max(lot[0], lot[1]));
                if (amount != wanted || ingredient.consumed() != (lot[0] > 0L)) return false;
                matched++;
            }
            return matched == required.size();
        } catch (ArithmeticException overflow) {
            return false;
        }
    }

    /** Recipe fluids plus consumed substance fluids, scaled to the whole operation. */
    @Nullable private static List<FluidLot> fluidLots(CustomRecipe recipe, long crafts) {
        Map<String, Long> totals = new LinkedHashMap<>();
        try {
            for (CustomRecipe.FluidIn fluid : recipe.fluids()) {
                if (fluid.amount() <= 0) continue;
                totals.merge(fluid.fluid(), Math.multiplyExact((long) fluid.amount(), crafts), Math::addExact);
            }
            for (Map.Entry<String, Integer> fluid : recipe.substanceFluids().entrySet()) {
                if (fluid.getValue() <= 0) continue;
                totals.merge(fluid.getKey(), Math.multiplyExact((long) fluid.getValue(), crafts), Math::addExact);
            }
        } catch (ArithmeticException overflow) {
            return null;
        }
        List<FluidLot> lots = new ArrayList<>(totals.size());
        for (Map.Entry<String, Long> entry : totals.entrySet()) {
            if (entry.getValue() > 0L) lots.add(new FluidLot(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(lots);
    }

    /**
     * Moves the requested fluids from the network stores into the machine fluid
     * storage in one Transfer API transaction. The amount already present in the
     * machine is subtracted first, so a retried dispatch does not feed the same
     * fluid twice. Simulated calls never commit.
     */
    public static boolean feedFluids(@Nullable SccNetworkView network,
                                     @Nullable Storage<FluidVariant> target,
                                     List<FluidLot> lots, boolean simulate) {
        if (lots == null || lots.isEmpty()) return true;
        if (network == null || target == null) return false;
        Storage<FluidVariant> source = network.fluidTransferStorage();
        try (Transaction transaction = SccTransactions.open()) {
            for (FluidLot lot : lots) {
                ResourceLocation id = ResourceLocation.tryParse(lot.fluidId());
                Fluid fluid = id == null ? Fluids.EMPTY : BuiltInRegistries.FLUID.get(id);
                if (fluid == null || fluid == Fluids.EMPTY) return false;
                FluidVariant variant = FluidVariant.of(fluid);
                long droplets;
                try {
                    droplets = Math.multiplyExact(lot.amountMb(), SccFluidStack.DROPLETS_PER_MB);
                } catch (ArithmeticException overflow) {
                    return false;
                }
                long needed = droplets - contained(target, variant);
                if (needed <= 0L) continue;
                long extracted = source.extract(variant, needed, transaction);
                if (extracted < needed) return false;
                long inserted = target.insert(variant, extracted, transaction);
                if (inserted < extracted) return false;
            }
            if (!simulate) transaction.commit();
            return true;
        }
    }

    private static long contained(Storage<FluidVariant> storage, FluidVariant variant) {
        long total = 0L;
        for (StorageView<FluidVariant> view : storage) {
            if (view.isResourceBlank() || !view.getResource().equals(variant)) continue;
            long amount = view.getAmount();
            total = amount > 0L && total > Long.MAX_VALUE - amount ? Long.MAX_VALUE : total + amount;
        }
        return total;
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
