package de.scc.calculator.compat.rechiseled;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.compat.chisel.ChiselGroups;
import de.scc.calculator.platform.PlatformUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Compatibility with Rechiseled.
 *
 * <p>Rechiseled keeps its chiseling groups in {@code ChiselingRecipeManager}.
 * The classes are optional, so everything below is reflective and every
 * failure disables just this source. Worth ratios are turned into whole
 * {@code [input, output]} counts; a group contributes recipes only when it has
 * at least two variants and at least one usable source block.</p>
 */
public final class RechiseledChisel {
    public static final String MODID = "rechiseled";
    public static final String CATEGORY = "rechiseled:chiseling";
    public static final ResourceLocation CATEGORY_ID = ResourceLocation.fromNamespaceAndPath("rechiseled", "chiseling");
    public static final ResourceLocation MACHINE = ResourceLocation.fromNamespaceAndPath("scc", "chisel_calculator");
    private static final int MAX_BATCH = 8;
    private static volatile Boolean loaded;
    @Nullable private static volatile Api api;
    private static volatile boolean apiFailed;

    private RechiseledChisel() {
    }

    public static boolean loaded() {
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

    @Nullable
    private static Api api() {
        if (!loaded() || apiFailed) return null;
        Api cached = api;
        if (cached != null) return cached;
        try {
            cached = new Api();
            api = cached;
            return cached;
        } catch (Throwable error) {
            apiFailed = true;
            SccLog.caught("rechiseled", "chiseling API", error);
            return null;
        }
    }

    private static List<Variant> variants(Api api, Object recipe) throws ReflectiveOperationException {
        LinkedHashMap<Item, Variant> variants = new LinkedHashMap<>();
        for (Object entry : (List<?>) api.entries.invoke(recipe)) {
            for (Object shape : api.shapes) {
                boolean block = "BLOCK".equals(((Enum<?>) shape).name());
                for (Method accessor : new Method[]{api.regular, api.connecting}) {
                    Object itemWithWorth = accessor.invoke(entry, shape);
                    if (itemWithWorth == null) continue;
                    Item item = (Item) api.item.invoke(itemWithWorth);
                    float worth = (Float) api.worth.invoke(itemWithWorth);
                    if (item != null && worth > 0.0F) {
                        variants.putIfAbsent(item, new Variant(item, worth, block));
                    }
                }
            }
        }
        return new ArrayList<>(variants.values());
    }

    /** Smallest whole ratio {@code [in, out]} matching two worth values, or null. */
    @Nullable
    public static int[] ratio(float input, float output) {
        if (input <= 0.0F || output <= 0.0F) return null;
        for (int amount = 1; amount <= MAX_BATCH; amount++) {
            double exact = (double) amount * input / output;
            long rounded = Math.round(exact);
            if (rounded >= 1L && Math.abs(exact - rounded) < 0.001) {
                return new int[]{amount, (int) rounded};
            }
        }
        return null;
    }

    public static void add(RecipeBook book) {
        add(book, true);
    }

    /** {@code clientSide} selects the Rechiseled recipe manager instance to read. */
    public static void add(RecipeBook book, boolean clientSide) {
        Api api = api();
        if (api == null) return;
        int recipes = 0;
        int groups = 0;
        try {
            Object manager = api.get.invoke(null, clientSide);
            for (Object recipe : manager == null ? List.of() : (List<?>) api.all.invoke(manager)) {
                List<Variant> variants = variants(api, recipe);
                if (variants.size() < 2) continue;
                List<Variant> bases = new ArrayList<>();
                List<Variant> others = new ArrayList<>();
                for (Variant variant : variants) {
                    if (isBase(book, variant.item())) bases.add(variant);
                    else others.add(variant);
                }
                List<StackKey> sourceKeys = sources(bases);
                boolean fallback = sourceKeys.isEmpty();
                if (fallback) sourceKeys = sources(variants);
                else sourceKeys = ChiselGroups.rawFirst(book, sourceKeys);

                if (sourceKeys.isEmpty() || others.isEmpty()) continue;
                groups++;
                for (Variant variant : others) {
                    StackKey output = StackKey.of(variant.item());
                    if (output == null) continue;
                    List<StackKey> options = sourceKeys;
                    if (fallback) {
                        options = new ArrayList<>(sourceKeys);
                        options.remove(output);
                        if (options.isEmpty()) continue;
                    }
                    int[] amounts = ratio(1.0F, variant.worth());
                    if (amounts == null) continue;
                    ResourceLocation id = BuiltInRegistries.ITEM.getKey(variant.item());
                    book.add(new SccRecipe(
                            "scc:chiseling/" + id.getNamespace() + "/" + id.getPath(),
                            CATEGORY_ID,
                            "Chiseling",
                            output,
                            amounts[1],
                            List.of(new SccRecipe.Input(options, amounts[0], true))));
                    recipes++;
                }
            }
        } catch (Throwable error) {
            SccLog.caught("rechiseled", "chiseling recipes", error);
        }

        if (recipes > 0) book.addCatalyst(CATEGORY, MACHINE.toString());
        SccLog.info("rechiseled", "Rechiseled detected: " + recipes + " chiseling recipes in "
                + groups + " groups");
    }

    private static boolean isBase(RecipeBook book, Item item) {
        return ChiselGroups.isBase(book, item);
    }

    private static List<StackKey> sources(List<Variant> variants) {
        ArrayList<StackKey> sources = new ArrayList<>();
        for (Variant variant : variants) {
            if (!variant.block() || Math.abs(variant.worth() - 1.0F) > 0.001F) continue;
            StackKey key = StackKey.of(variant.item());
            if (key != null && !sources.contains(key)) sources.add(key);
        }
        return List.copyOf(sources);
    }

    @Nullable
    public static int[] conversion(@Nullable Level level, Item from, Item to) {
        Api api = api();
        if (api == null || level == null || from == to) return null;
        try {
            Object manager = api.get.invoke(null, level.isClientSide());
            if (manager == null) return null;
            Object recipe = api.forItem.invoke(manager, from);
            if (recipe == null || !Boolean.TRUE.equals(api.contains.invoke(recipe, to))) return null;
            Object fromWorth = api.worthOf.invoke(recipe, from);
            Object toWorth = api.worthOf.invoke(recipe, to);
            return fromWorth == null || toWorth == null
                    ? null
                    : ratio((Float) api.worth.invoke(fromWorth), (Float) api.worth.invoke(toWorth));
        } catch (Throwable error) {
            SccLog.caught("rechiseled", "chiseling " + from + " to " + to, error);
            return null;
        }
    }

    /** Reflective handle of the Rechiseled chiseling API. */
    private static final class Api {
        final Method get;
        final Method all;
        final Method forItem;
        final Method entries;
        final Method contains;
        final Method worthOf;
        final Method regular;
        final Method connecting;
        final Method item;
        final Method worth;
        final Object[] shapes;

        Api() throws ReflectiveOperationException {
            ClassLoader loader = RechiseledChisel.class.getClassLoader();
            String prefix = "com.supermartijn642.rechiseled.api.chiseling.";
            Class<?> manager = Class.forName(prefix + "ChiselingRecipeManager", false, loader);
            Class<?> recipe = Class.forName(prefix + "ChiselingRecipe", false, loader);
            Class<?> entry = Class.forName(prefix + "ChiselingEntry", false, loader);
            Class<?> shape = Class.forName(prefix + "ChiselingBlockShape", false, loader);
            Class<?> itemWithWorth = Class.forName(prefix + "ItemWithWorth", false, loader);
            get = manager.getMethod("get", boolean.class);
            all = manager.getMethod("getAllRecipes");
            forItem = manager.getMethod("getRecipeForItem", ItemLike.class);
            entries = recipe.getMethod("entries");
            contains = recipe.getMethod("contains", ItemLike.class);
            worthOf = recipe.getMethod("getWorth", ItemLike.class);
            regular = entry.getMethod("getRegularItem", shape);
            connecting = entry.getMethod("getConnectingItem", shape);
            item = itemWithWorth.getMethod("item");
            worth = itemWithWorth.getMethod("worth");
            shapes = shape.getEnumConstants();
        }
    }

    public record Variant(Item item, float worth, boolean block) {
    }
}
