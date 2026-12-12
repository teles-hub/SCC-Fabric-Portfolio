package de.scc.calculator.compat.chisel;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.platform.PlatformUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Compatibility with Chipped.
 *
 * <p>Chipped exposes its workbench conversions as ordinary recipes of the
 * {@code chipped:workbench} type, so no Chipped class is referenced: the mod is
 * detected through {@code FabricLoader} and its recipes are read from the live
 * recipe manager. Recipe subclasses may hide their ingredients behind a
 * non-standard accessor, which is reached reflectively with a vanilla
 * {@code getIngredients()} fallback.</p>
 */
public final class ChippedChisel implements ChiselSource {
    public static final ChippedChisel INSTANCE = new ChippedChisel();
    public static final String MODID = "chipped";
    public static final String CATEGORY = "chipped:workbench";
    public static final ResourceLocation CATEGORY_ID = ResourceLocation.fromNamespaceAndPath("chipped", "workbench");
    private volatile Boolean loaded;
    @Nullable private static volatile Method ingredients;

    private ChippedChisel() {
    }

    @Override public String modId() { return MODID; }
    @Override public String category() { return CATEGORY; }

    @Override
    public Set<String> groupPages() {
        return Set.of(CATEGORY);
    }

    @Override
    public boolean loaded() {
        Boolean cached = loaded;
        if (cached != null) return cached;
        boolean present;
        try {
            present = PlatformUtils.isModLoaded(MODID);
        } catch (Throwable absent) {
            present = false;
        }
        loaded = present;
        return present;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static List<Recipe<?>> recipes(@Nullable Level level) {
        if (level == null) return List.of();
        RecipeType type = BuiltInRegistries.RECIPE_TYPE.get(CATEGORY_ID);
        if (type == null) return List.of();
        ArrayList<Recipe<?>> result = new ArrayList<>();
        for (Object entry : level.getRecipeManager().getAllRecipesFor(type)) {
            if (entry instanceof RecipeHolder<?> holder) result.add(holder.value());
        }
        return result;
    }

    private static List<Ingredient> ingredientsOf(Recipe<?> recipe) throws ReflectiveOperationException {
        Method cached = ingredients;
        if (cached == null || cached.getDeclaringClass() != recipe.getClass()) {
            try {
                cached = recipe.getClass().getMethod("ingredients");
            } catch (NoSuchMethodException vanillaAccessor) {
                return new ArrayList<>(recipe.getIngredients());
            }
            ingredients = cached;
        }
        @SuppressWarnings("unchecked")
        List<Ingredient> result = (List<Ingredient>) cached.invoke(recipe);
        return result;
    }

    @Override
    public void addRecipes(RecipeBook book, @Nullable Level level) {
        if (!loaded()) return;
        ChiselGroups.Count count = new ChiselGroups.Count(0, 0);
        try {
            List<List<Item>> groups = new ArrayList<>();
            for (Recipe<?> recipe : recipes(level)) {
                for (Ingredient ingredient : ingredientsOf(recipe)) {
                    List<Item> options = new ArrayList<>();
                    for (ItemStack stack : ingredient.getItems()) {
                        if (!stack.isEmpty() && !options.contains(stack.getItem())) options.add(stack.getItem());
                    }
                    groups.add(options);
                }
            }
            count = ChiselGroups.add(book, "chipped", CATEGORY_ID, "Chiseling (Chipped)", groups);
            if (count.recipes() > 0) book.addCatalyst(CATEGORY, Chisels.MACHINE.toString());
        } catch (Throwable error) {
            SccLog.caught("chipped", "chipped groups", error);
        }
        SccLog.info("chipped", "Chipped detected: " + count.recipes() + " chiseling recipes in "
                + count.groups() + " groups");
    }

    @Nullable
    @Override
    public int[] conversion(Level level, Item from, Item to) {
        if (!loaded() || level == null || from == to) return null;
        try {
            ItemStack source = new ItemStack(from);
            ItemStack target = new ItemStack(to);
            for (Recipe<?> recipe : recipes(level)) {
                for (Ingredient ingredient : ingredientsOf(recipe)) {
                    if (ingredient.test(source) && ingredient.test(target)) return new int[]{1, 1};
                }
            }
        } catch (Throwable error) {
            SccLog.caught("chipped", "chipping " + BuiltInRegistries.ITEM.getKey(from) + " to "
                    + BuiltInRegistries.ITEM.getKey(to), error);
        }
        return null;
    }
}
