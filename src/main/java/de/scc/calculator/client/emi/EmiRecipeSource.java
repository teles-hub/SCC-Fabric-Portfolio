package de.scc.calculator.client.emi;

import de.scc.calculator.SccLog;
import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.api.SccRecipeProviders;
import de.scc.calculator.calc.AnalysisDelta;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeSource;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.RecipeViewers;
import de.scc.calculator.compat.chisel.Chisels;
import de.scc.calculator.compat.custommachinery.CmMachines;
import de.scc.calculator.network.SubstanceItem;
import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * EMI recipe source, ported from SCC 1.7.1 {@code compat.emi.EmiRecipeSource}.
 *
 * <p>The original extends {@code ViewerRecipeSource}, a deadline-only hook in
 * this port, so this class keeps the {@link RecipeSource} contract itself and
 * also implements {@link SccRecipeProviders.Provider} like the JEI/REI
 * providers. Category filtering, workstation catalysts, {@link AnalysisDelta}
 * restriction and item/fluid conversion keep the original logic.</p>
 *
 * <p><b>Degradações documentadas</b>: chemical conversion and enriched
 * variants ({@code ViewerRecipeSource}; absent {@code MekChemicals},
 * {@code NeoVitae} and {@code RecipeBook.addChemicalInput}), {@code ChanceReader}
 * and {@code JustDireRecipes.readsItself}. Viewer priority is enforced here
 * because the port's {@code AnalysisManager} always runs the vanilla source
 * plus every provider: EMI contributes only when
 * {@link RecipeViewers#useEmiSource()} is true (original JEI-before-EMI).</p>
 */
public final class EmiRecipeSource implements RecipeSource, SccRecipeProviders.Provider {
    // The provider adapter marks catalyst categories claimed; remember ours so skip() keeps them.
    private static final Set<String> OWN_CATEGORIES = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private List<EmiRecipeCategory> categories = List.of();
    private int catIndex;
    @Nullable
    private List<EmiRecipe> currentRecipes;
    private int recIndex;
    @Nullable
    private EmiRecipeCategory currentCategory;
    @Nullable
    private AnalysisDelta delta;
    private int scanned;
    private int converted;
    private int failed;
    private int skipped;

    @Override
    public String name() {
        return "EMI";
    }

    @Override
    public boolean ready() {
        return EmiIntegration.isReady();
    }

    @Override
    public float progress() {
        return ready() ? 1.0F : 0.0F;
    }

    @Override
    public String stamp() {
        try {
            return "emi=" + EmiApi.getRecipeManager().getCategories().size();
        } catch (Throwable error) {
            return "emi=unavailable";
        }
    }

    @Override
    public void begin() {
        try {
            List<EmiRecipeCategory> all = EmiApi.getRecipeManager().getCategories();
            List<EmiRecipeCategory> usable = new ArrayList<>(all.size());
            List<String> skippedIds = new ArrayList<>();
            for (EmiRecipeCategory category : all) {
                if (category != null && category.getId() != null) {
                    if (skip(category.getId())) {
                        skippedIds.add(category.getId().toString());
                    } else {
                        usable.add(category);
                    }
                }
            }
            this.categories = usable;
            SuperCoolCalculator.LOGGER.info("[SCC] EMI provides {} recipe categories ({} skipped: {}).",
                    usable.size(), skippedIds.size(), skippedIds);
        } catch (Throwable error) {
            SccLog.error("scan", "EMI categories not readable", error);
            this.categories = List.of();
        }
        this.catIndex = 0;
        this.recIndex = 0;
        this.currentRecipes = null;
        this.currentCategory = null;
        this.scanned = 0;
        this.converted = 0;
        this.failed = 0;
        this.skipped = 0;
    }

    private static boolean skip(ResourceLocation id) {
        String namespace = id.getNamespace();
        if ("emi".equals(namespace)) {
            return true;
        }
        if (id.getPath().startsWith("tag_recipes") || "jei:information".equals(id.toString())) {
            return true;
        }
        if (Chisels.isGroupPage(id.toString())) {
            return true;
        }
        if (SccRecipeProviders.claimed(id.toString()) && !OWN_CATEGORIES.contains(id.toString())) {
            return true;
        }
        return namespace.startsWith("emi_")
                || (namespace.startsWith("emi") && !namespace.equals("emi")
                && (namespace.contains("loot") || namespace.contains("ores")
                || namespace.contains("effect") || namespace.contains("trade")
                || namespace.contains("profession") || namespace.contains("enchant")));
    }

    @Override
    public Set<String> scannedTypes() {
        Set<String> types = new HashSet<>();
        for (EmiRecipeCategory category : categories) {
            types.add(String.valueOf(category.getId()));
        }
        return types;
    }

    @Override
    public int total() {
        return Math.max(1, categories.size());
    }

    @Override
    public int done() {
        return catIndex;
    }

    @Nullable
    public String currentCategoryName() {
        EmiRecipeCategory category = currentCategory;
        if (category == null) {
            return null;
        }
        try {
            return category.getName().getString();
        } catch (Throwable error) {
            return String.valueOf(category.getId());
        }
    }

    @Override
    public boolean restrict(AnalysisDelta delta) {
        this.delta = delta;
        return true;
    }

    @Override
    public boolean scanChunk(RecipeBook book, int budget) {
        return scan(of(book), Math.max(1, budget));
    }

    @Override
    public void addRecipes(SccRecipeProviders.Output output) {
        if (!RecipeViewers.useEmiSource()) {
            return;
        }
        begin();
        scan(of(output), Integer.MAX_VALUE);
        SccLog.info("analysis", "EMI viewer: " + this.converted + " converted, " + this.skipped
                + " skipped, " + this.failed + " failed of " + this.scanned + " recipes");
    }

    private boolean scan(Sink sink, int budget) {
        int remaining = budget;
        while (remaining > 0) {
            if (this.currentRecipes == null) {
                if (this.catIndex >= this.categories.size()) {
                    return false;
                }
                EmiRecipeCategory category = this.categories.get(this.catIndex);
                this.currentCategory = category;
                String categoryId = String.valueOf(category.getId());
                if (this.delta != null && !this.delta.walkNeeded()) {
                    this.catIndex++;
                    continue;
                }
                if (this.delta == null || this.delta.fullCategory(categoryId)) {
                    readWorkstations(sink, category);
                }
                try {
                    this.currentRecipes = new ArrayList<>(EmiApi.getRecipeManager().getRecipes(category));
                } catch (Throwable error) {
                    SccLog.caught("scan", "category " + categoryId + " not readable", error);
                    this.currentRecipes = List.of();
                }
                this.recIndex = 0;
            }

            if (this.recIndex >= this.currentRecipes.size()) {
                this.catIndex++;
                this.currentRecipes = null;
                this.recIndex = 0;
                continue;
            }

            EmiRecipe recipe = this.currentRecipes.get(this.recIndex++);
            String categoryId = String.valueOf(this.currentCategory.getId());
            String recipeId = recipeId(recipe);
            if (this.delta != null && !this.delta.wants(categoryId, recipeId)) {
                this.skipped++;
                if (this.skipped % 1000 == 0) {
                    remaining--;
                }
                continue;
            }

            this.scanned++;
            remaining--;
            try {
                if (convertInto(sink, this.currentCategory, recipe, this.recIndex - 1)) {
                    this.converted++;
                } else {
                    this.skipped++;
                }
            } catch (Throwable error) {
                this.failed++;
                if (this.failed <= 10) {
                    SccLog.caught("scan", "recipe in " + currentCategoryName() + " (" + (this.recIndex - 1) + ")", error);
                }
            }
        }
        return this.catIndex < this.categories.size();
    }

    private static void readWorkstations(Sink sink, EmiRecipeCategory category) {
        try {
            for (EmiIngredient workstation : EmiApi.getRecipeManager().getWorkstations(category)) {
                if (workstation == null) {
                    continue;
                }
                for (EmiStack stack : workstation.getEmiStacks()) {
                    if (stack != null && !stack.isEmpty() && stack.getKey() instanceof Item item) {
                        String itemId = RecipeUtil.itemId(item);
                        if (itemId != null) {
                            OWN_CATEGORIES.add(category.getId().toString());
                            sink.catalyst().accept(category.getId(), itemId);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @Nullable
    private static String recipeId(EmiRecipe recipe) {
        try {
            ResourceLocation id = recipe.getId();
            return id != null ? id.toString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String categoryName(EmiRecipeCategory category) {
        try {
            return category.getName().getString();
        } catch (Throwable error) {
            return String.valueOf(category.getId());
        }
    }

    private boolean convertInto(Sink sink, EmiRecipeCategory category, EmiRecipe recipe, int index) {
        ResourceLocation categoryId = category.getId();
        RecipeHolder<?> holder = null;
        try {
            holder = recipe.getBackingRecipe();
        } catch (Throwable ignored) {
        }

        Set<Item> keptBy = RecipeUtil.keptBy(holder);
        List<SccRecipe.Input> inputs = new ArrayList<>();
        List<SccRecipe.Fluid> fluids = new ArrayList<>();

        for (EmiIngredient ingredient : safe(recipe.getInputs())) {
            if (ingredient == null || ingredient.isEmpty()) {
                continue;
            }
            Read read = read(ingredient);
            if (read.fluid() != null) {
                fluids.add(read.fluid());
                continue;
            }
            List<StackKey> options = keysOf(read.items());
            if (options.isEmpty()) {
                continue;
            }
            if (read.remains() && keptBy == null) {
                inputs.add(new SccRecipe.Input(RecipeUtil.capOptions(options), read.count(), false));
            } else {
                inputs.add(RecipeUtil.input(options, read.count(), keptBy));
            }
        }

        for (EmiIngredient catalyst : safe(recipe.getCatalysts())) {
            if (catalyst == null || catalyst.isEmpty()) {
                continue;
            }
            Read read = read(catalyst);
            if (read.fluid() != null) {
                fluids.add(read.fluid());
                continue;
            }
            List<StackKey> options = keysOf(read.items());
            if (!options.isEmpty()) {
                inputs.add(new SccRecipe.Input(RecipeUtil.capOptions(options), read.count(), false));
            }
        }

        StackKey mainKey = null;
        int mainCount = 1;
        StackKey chanceKey = null;
        int chanceCount = 1;
        float chance = 1.0F;
        @Nullable SccRecipe.Fluid fluidOut = null;
        Boolean firstIsItem = null;
        Set<String> seen = new HashSet<>();

        for (EmiStack stack : safe(recipe.getOutputs())) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            if (firstIsItem == null) {
                firstIsItem = stack.getKey() instanceof Item;
            }
            if (stack.getKey() instanceof Item) {
                ItemStack item = stack.getItemStack();
                if (item.isEmpty()) {
                    continue;
                }
                StackKey key = StackKey.of(item);
                if (key == null || !seen.add(key.encode())) {
                    continue;
                }
                int count = (int) Math.max(1L, Math.min(4096L, Math.max(stack.getAmount(), item.getCount())));
                float stackChance = stack.getChance();
                if (!(stackChance >= 1.0F) && !(stackChance <= 0.0F)) {
                    // The EMI stack states its chance.
                } else {
                    // Original fallback: mod recipes expose the chance through
                    // different methods; the reflective reader covers them.
                    float recipeChance = de.scc.calculator.calc.ChanceReader.chanceOf(holder, key);
                    if (recipeChance > 0.0F && recipeChance < 1.0F) stackChance = recipeChance;
                }
                if (!(stackChance >= 1.0F) && !(stackChance <= 0.0F)) {
                    if (chanceKey == null) {
                        chanceKey = key;
                        chanceCount = count;
                        chance = stackChance;
                    }
                } else if (mainKey == null) {
                    mainKey = key;
                    mainCount = count;
                }
            } else {
                ResourceLocation id = stack.getId();
                if (id != null && stack.getAmount() > 0L && fluidOut == null) {
                    fluidOut = new SccRecipe.Fluid(id.toString(),
                            (int) Math.max(1L, Math.min(1000000L, stack.getAmount())), false, List.of());
                }
            }
        }

        if (mainKey == null && fluidOut == null && chanceKey != null) {
            mainKey = chanceKey;
            mainCount = chanceCount;
        }
        if (mainKey != null && fluidOut != null && !Boolean.TRUE.equals(firstIsItem)) {
            mainKey = null;
        }

        StackKey result = mainKey;
        int resultCount = mainCount;
        if (result == null && fluidOut != null) {
            result = SubstanceItem.fluidKey(fluidOut.id());
            resultCount = Math.max(1, Math.min(1000000, fluidOut.amount()));
        }
        if (result == null) {
            return false;
        }

        String id = recipeId(recipe);
        if (id == null) {
            id = holder != null ? holder.id().toString() : categoryId + "#" + index;
        }
        sink.recipe().accept(new SccRecipe(id, categoryId, categoryName(category), result, resultCount,
                RecipeUtil.mergeInputs(inputs), fluids, chance));
        return true;
    }

    private static Read read(EmiIngredient ingredient) {
        List<ItemStack> items = new ArrayList<>();
        @Nullable SccRecipe.Fluid fluid = null;
        List<String> fluidAlts = new ArrayList<>();
        long amount = Math.max(0L, ingredient.getAmount());
        boolean remains = true;

        for (EmiStack stack : ingredient.getEmiStacks()) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            Object key = stack.getKey();
            if (key instanceof Item) {
                ItemStack item = stack.getItemStack();
                if (!item.isEmpty()) {
                    items.add(item);
                    EmiStack remainder = stack.getRemainder();
                    if (remainder == null || remainder.isEmpty() || remainder.getKey() != key) {
                        remains = false;
                    }
                }
            } else if (key instanceof Fluid) {
                ResourceLocation id = stack.getId();
                if (id == null || CmMachines.notAnIngredient(id.toString())) {
                    continue;
                }
                long stackAmount = stack.getAmount() > 0L ? stack.getAmount() : amount;
                if (!(ingredient instanceof EmiStack) && amount > stackAmount) {
                    stackAmount = amount;
                }
                if (stackAmount <= 0L) {
                    continue;
                }
                if (fluid == null) {
                    fluid = new SccRecipe.Fluid(id.toString(),
                            (int) Math.max(1L, Math.min(1000000L, stackAmount)), false, List.of());
                } else if (!fluid.id().equals(id.toString()) && !fluidAlts.contains(id.toString())) {
                    fluidAlts.add(id.toString());
                }
            }
        }

        int count = (int) Math.max(1L, Math.min(4096L, amount));
        if (fluid != null && !fluidAlts.isEmpty()) {
            fluid = new SccRecipe.Fluid(fluid.id(), fluid.amount(), fluid.optional(), fluidAlts);
        }
        return new Read(items, count, fluid, !items.isEmpty() && remains);
    }

    private static List<StackKey> keysOf(List<ItemStack> items) {
        Set<StackKey> unique = new LinkedHashSet<>();
        for (ItemStack item : items) {
            StackKey key = StackKey.of(item);
            if (key != null) {
                unique.add(key);
            }
        }
        List<StackKey> keys = new ArrayList<>(unique);
        keys.sort(RecipeUtil::compareKeys);
        return keys;
    }

    private static <T> List<T> safe(@Nullable List<T> list) {
        return list == null ? List.of() : list;
    }

    private static Sink of(SccRecipeProviders.Output output) {
        return new Sink(output::add, output::catalyst);
    }

    private static Sink of(RecipeBook book) {
        return new Sink(book::add, (machine, itemId) -> book.addCatalyst(machine.toString(), itemId));
    }

    private record Sink(java.util.function.Consumer<SccRecipe> recipe,
                        java.util.function.BiConsumer<ResourceLocation, String> catalyst) {
    }

    private record Read(List<ItemStack> items, int count, @Nullable SccRecipe.Fluid fluid, boolean remains) {
    }
}
