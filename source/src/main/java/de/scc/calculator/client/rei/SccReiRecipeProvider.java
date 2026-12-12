package de.scc.calculator.client.rei;

import de.scc.calculator.SccLog;
import de.scc.calculator.api.SccRecipeProviders;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import me.shedaniel.rei.api.client.registry.display.DisplayRegistry;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.display.Display;
import me.shedaniel.rei.api.common.entry.EntryIngredient;
import me.shedaniel.rei.api.common.entry.EntryStack;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reads REI displays as a recipe source for SCC's analysis snapshot.
 *
 * <p>REI displays that still point at a Minecraft recipe are converted from the
 * recipe itself, which preserves ingredient counts, alternatives, containers
 * and ids. Displays that only expose flattened entries are used as a fallback;
 * those lose container/remainder information and are deliberately marked in the
 * diagnostic log.</p>
 *
 * <p>This class is only loaded by the REI entrypoint. SCC does not link REI at
 * runtime when the viewer is absent.</p>
 */
final class SccReiRecipeProvider implements SccRecipeProviders.Provider {
    private static final Set<String> BUILT_IN_NAMESPACES =
            Set.of("minecraft", "rei", "jei", "emi", "scc");
    private static final AtomicLong REVISION = new AtomicLong();

    private volatile long revision;

    void markReloaded() {
        revision = REVISION.incrementAndGet();
    }

    int displayCount() {
        DisplayRegistry registry = registry();
        if (registry == null) return 0;
        try {
            return registry.displaySize();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    @Override
    public boolean ready() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.level == null) return false;
        return displayCount() > 0;
    }

    @Override
    public float progress() {
        return ready() ? 1.0f : 0.0f;
    }

    @Override
    public String stamp() {
        return "rei=" + displayCount() + ";rev=" + revision;
    }

    @Override
    public void addRecipes(SccRecipeProviders.Output output) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.level == null) return;
        DisplayRegistry registry = registry();
        if (registry == null) return;

        HolderLookup.Provider registries = client.level.registryAccess();
        Map<CategoryIdentifier<?>, List<Display>> all;
        try {
            all = registry.getAll();
        } catch (Throwable error) {
            SccLog.caught("analysis", "REI display registry could not be read", error);
            return;
        }

        int fromRecipe = 0;
        int fromEntries = 0;
        int skipped = 0;
        int failed = 0;

        for (Map.Entry<CategoryIdentifier<?>, List<Display>> categoryEntry : all.entrySet()) {
            CategoryIdentifier<?> category = categoryEntry.getKey();
            ResourceLocation categoryId = category == null ? null : category.getIdentifier();
            if (categoryId == null || BUILT_IN_NAMESPACES.contains(categoryId.getNamespace())) {
                continue;
            }
            List<Display> displays = categoryEntry.getValue();
            if (displays == null || displays.isEmpty()) continue;

            int index = 0;
            for (Display display : displays) {
                index++;
                if (display == null) {
                    skipped++;
                    continue;
                }
                try {
                    Converted converted = convert(display, categoryId, registry, registries, index);
                    if (converted == null) {
                        skipped++;
                        continue;
                    }
                    output.add(converted.recipe());
                    if (converted.fromRecipe()) fromRecipe++;
                    else fromEntries++;
                } catch (Throwable error) {
                    failed++;
                    if (failed <= 3) {
                        SccLog.caught("analysis", "REI display " + categoryId + "#" + index + " failed", error);
                    }
                }
            }
        }

        SccLog.info("analysis", "REI viewer: " + fromRecipe + " recipe-backed, "
                + fromEntries + " entry-backed, " + skipped + " skipped, " + failed + " failed");
    }

    @Nullable
    private static Converted convert(Display display, ResourceLocation categoryId,
                                     DisplayRegistry registry, HolderLookup.Provider registries,
                                     int index) {
        RecipeHolder<?> holder = recipeOf(display, registry);
        if (holder != null && usable(holder.value())) {
            SccRecipe recipe = fromRecipe(holder, categoryId, registries);
            if (recipe != null) return new Converted(recipe, true);
        }
        SccRecipe flattened = fromEntries(display, categoryId, index);
        return flattened == null ? null : new Converted(flattened, false);
    }

    @Nullable
    private static RecipeHolder<?> recipeOf(Display display, DisplayRegistry registry) {
        Optional<ResourceLocation> location;
        try {
            location = display.getDisplayLocation();
        } catch (Throwable ignored) {
            return null;
        }
        if (location == null || location.isEmpty()) return null;
        try {
            return registry.byId(location.get());
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    private static SccRecipe fromRecipe(RecipeHolder<?> holder, ResourceLocation categoryId,
                                        HolderLookup.Provider registries) {
        Recipe<?> recipe = holder.value();
        if (recipe == null) return null;

        ItemStack result;
        try {
            result = RecipeUtil.result(holder, registries);
        } catch (Throwable ignored) {
            return null;
        }
        if (result == null || result.isEmpty()) return null;

        List<RecipeUtil.SizedEntry> sizedEntries;
        try {
            sizedEntries = RecipeUtil.ingredients(recipe);
        } catch (Throwable ignored) {
            return null;
        }
        if (sizedEntries.isEmpty()) return null;

        Set<Item> keptBy;
        try {
            keptBy = RecipeUtil.keptBy(recipe);
        } catch (Throwable ignored) {
            keptBy = Set.of();
        }

        List<SccRecipe.Input> inputs = new ArrayList<>();
        for (RecipeUtil.SizedEntry entry : sizedEntries) {
            List<StackKey> options = RecipeUtil.options(entry.ingredient());
            if (!options.isEmpty()) {
                inputs.add(RecipeUtil.input(options, entry.count(), keptBy));
            }
        }
        if (inputs.isEmpty()) return null;

        ResourceLocation actualType = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
        if (actualType == null) actualType = categoryId;
        return new SccRecipe(
                holder.id().toString(),
                actualType,
                typeName(actualType),
                StackKey.of(result),
                Math.max(1, result.getCount()),
                RecipeUtil.mergeInputs(inputs)
        );
    }

    @Nullable
    private static SccRecipe fromEntries(Display display, ResourceLocation categoryId, int index) {
        List<EntryIngredient> inputEntries;
        List<EntryIngredient> outputEntries;
        try {
            inputEntries = display.getInputEntries();
            outputEntries = display.getOutputEntries();
        } catch (Throwable ignored) {
            return null;
        }
        if (inputEntries == null || outputEntries == null) return null;

        List<SccRecipe.Input> inputs = new ArrayList<>();
        for (EntryIngredient ingredient : inputEntries) {
            if (ingredient == null || ingredient.isEmpty()) continue;
            List<StackKey> options = itemOptions(ingredient);
            if (options.isEmpty()) continue;
            inputs.add(RecipeUtil.input(options, inputCount(ingredient)));
        }
        if (inputs.isEmpty()) return null;

        ItemStack output = firstItem(outputEntries);
        if (output == null || output.isEmpty()) return null;

        String id = displayId(display, categoryId, index);
        return new SccRecipe(
                id,
                categoryId,
                typeName(categoryId),
                StackKey.of(output),
                Math.max(1, output.getCount()),
                RecipeUtil.mergeInputs(inputs)
        );
    }

    private static List<StackKey> itemOptions(EntryIngredient ingredient) {
        Set<StackKey> keys = new LinkedHashSet<>();
        for (EntryStack<?> stack : ingredient) {
            if (stack == null) continue;
            try {
                Object value = stack.getValue();
                if (value instanceof ItemStack item && !item.isEmpty()) {
                    StackKey key = StackKey.of(item);
                    if (key != null) keys.add(key);
                }
            } catch (Throwable ignored) {
                // A broken entry type must not discard the remaining alternatives.
            }
        }
        return RecipeUtil.capOptions(new ArrayList<>(keys));
    }

    private static int inputCount(EntryIngredient ingredient) {
        for (EntryStack<?> stack : ingredient) {
            if (stack == null) continue;
            try {
                Object value = stack.getValue();
                if (value instanceof ItemStack item && !item.isEmpty()) {
                    return Math.max(1, item.getCount());
                }
            } catch (Throwable ignored) {
                // Fall through to the default count.
            }
        }
        return 1;
    }

    @Nullable
    private static ItemStack firstItem(List<EntryIngredient> entries) {
        for (EntryIngredient ingredient : entries) {
            if (ingredient == null) continue;
            for (EntryStack<?> stack : ingredient) {
                if (stack == null) continue;
                try {
                    Object value = stack.getValue();
                    if (value instanceof ItemStack item && !item.isEmpty()) return item;
                } catch (Throwable ignored) {
                    // Try the next output entry.
                }
            }
        }
        return null;
    }

    private static String displayId(Display display, ResourceLocation categoryId, int index) {
        try {
            Optional<ResourceLocation> location = display.getDisplayLocation();
            if (location != null && location.isPresent()) return location.get().toString();
        } catch (Throwable ignored) {
            // Fall back to a category-scoped synthetic id.
        }
        return categoryId + "/rei/" + index;
    }

    private static String typeName(ResourceLocation typeId) {
        if (typeId == null) return "recipe";
        return typeId.getPath().replace('_', ' ');
    }

    private static boolean usable(Recipe<?> recipe) {
        if (recipe == null) return false;
        if (!recipe.isSpecial()) return true;
        if (recipe instanceof ShapedRecipe || recipe instanceof ShapelessRecipe) return true;
        ResourceLocation type = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
        if (type != null && "cobblemon".equals(type.getNamespace())
                && ("campfire_pot".equals(type.getPath())
                || "cooking_pot".equals(type.getPath())
                || "cooking_pot_shapeless".equals(type.getPath()))) {
            return true;
        }
        return RecipeUtil.shapedPattern(recipe) != null;
    }

    @Nullable
    private static DisplayRegistry registry() {
        try {
            return DisplayRegistry.getInstance();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private record Converted(SccRecipe recipe, boolean fromRecipe) { }
}
