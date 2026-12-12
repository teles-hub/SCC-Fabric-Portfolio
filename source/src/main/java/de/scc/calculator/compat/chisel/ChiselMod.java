package de.scc.calculator.compat.chisel;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.platform.PlatformUtils;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Compatibility with the Chisel mod.
 *
 * <p>The mod is never linked at compile time. Presence is checked through
 * {@code FabricLoader}, then the public API
 * ({@code ChiselAPI}/{@code VariantFamily}) or, on older builds, the
 * {@code ChiselGroupLookup} helper is reached reflectively. Any failure leaves
 * the integration inert and logged once.</p>
 */
public final class ChiselMod implements ChiselSource {
    public static final ChiselMod INSTANCE = new ChiselMod();
    public static final String MODID = "chisel";
    public static final String CATEGORY = "chisel:carving";
    public static final ResourceLocation CATEGORY_ID = ResourceLocation.fromNamespaceAndPath("chisel", "carving");
    private volatile Boolean loaded;
    private volatile boolean apiSearched;
    @Nullable private volatile Families families;
    @Nullable private volatile Lookup lookup;

    private ChiselMod() {
    }

    @Override public String modId() { return MODID; }
    @Override public String category() { return CATEGORY; }

    @Override
    public Set<String> groupPages() {
        return Set.of("chisel:carving", "chisel:chisel_recipes_category");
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

    private void findApi() {
        if (apiSearched) return;
        synchronized (this) {
            if (apiSearched) return;
            ClassLoader loader = ChiselMod.class.getClassLoader();
            Throwable familiesError = null;
            try {
                families = new Families(loader);
            } catch (Throwable error) {
                familiesError = error;
            }
            if (families == null) {
                try {
                    lookup = new Lookup(loader);
                } catch (Throwable error) {
                    SccLog.caught("chisel", "chisel API (neither ChiselAPI nor ChiselGroupLookup)",
                            familiesError != null ? familiesError : error);
                }
            }
            apiSearched = true;
        }
    }

    @Nullable
    private static Item itemOf(Object value) {
        if (value instanceof Block block && block != Blocks.AIR) {
            Item item = block.asItem();
            return item == Items.AIR ? null : item;
        }
        return null;
    }

    private List<List<Item>> groups(@Nullable RegistryAccess registries) throws ReflectiveOperationException {
        findApi();
        List<List<Item>> groups = new ArrayList<>();
        Families api = families;
        if (api != null) {
            for (Object family : (Collection<?>) api.getFamilies.invoke(null, registries)) {
                List<Item> items = new ArrayList<>();
                for (Object variant : (List<?>) api.allVariants.invoke(family)) {
                    Item item = itemOf(api.block.invoke(variant));
                    if (item != null && !items.contains(item)) items.add(item);
                }
                groups.add(items);
            }
            return groups;
        }
        Lookup legacy = lookup;
        if (legacy != null) {
            Iterator<?> names = (Iterator<?>) legacy.names.invoke(null);
            List<String> sorted = new ArrayList<>();
            while (names.hasNext()) sorted.add(String.valueOf(names.next()));
            sorted.sort(null);
            for (String name : sorted) {
                List<Item> items = new ArrayList<>();
                for (Object value : (List<?>) legacy.byName.invoke(null, name)) {
                    if (value instanceof Item item && item != Items.AIR && !items.contains(item)) {
                        items.add(item);
                    }
                }
                groups.add(items);
            }
        }
        return groups;
    }

    @Override
    public void addRecipes(RecipeBook book, @Nullable Level level) {
        if (!loaded()) return;
        ChiselGroups.Count count = new ChiselGroups.Count(0, 0);
        try {
            RegistryAccess registries = level == null ? null : level.registryAccess();
            count = ChiselGroups.add(book, "chisel", CATEGORY_ID, "Chiseling (Chisel)", groups(registries));
            if (count.recipes() > 0) book.addCatalyst(CATEGORY, Chisels.MACHINE.toString());
        } catch (Throwable error) {
            SccLog.caught("chisel", "chisel groups", error);
        }
        SccLog.info("chisel", "Chisel detected: " + count.recipes() + " chiseling recipes in "
                + count.groups() + " groups");
    }

    @Nullable
    @Override
    public int[] conversion(Level level, Item from, Item to) {
        if (!loaded() || level == null || from == to) return null;
        findApi();
        try {
            Families api = families;
            if (api != null) {
                Block fromBlock = Block.byItem(from);
                Block toBlock = Block.byItem(to);
                if (fromBlock == Blocks.AIR || toBlock == Blocks.AIR) return null;
                Object family = ((Optional<?>) api.getFamily.invoke(null, fromBlock, level.registryAccess()))
                        .orElse(null);
                return family != null && Boolean.TRUE.equals(api.inFamily.invoke(family, toBlock))
                        ? new int[]{1, 1} : null;
            }
            Lookup legacy = lookup;
            if (legacy != null) {
                List<?> family = (List<?>) legacy.byItem.invoke(null, from);
                return family != null && family.contains(to) ? new int[]{1, 1} : null;
            }
        } catch (Throwable error) {
            SccLog.caught("chisel", "chiseling " + BuiltInRegistries.ITEM.getKey(from) + " to "
                    + BuiltInRegistries.ITEM.getKey(to), error);
        }
        return null;
    }

    /** New API: block families exposed by {@code ChiselAPI}. */
    private static final class Families {
        final Method getFamilies;
        final Method getFamily;
        final Method allVariants;
        final Method inFamily;
        final Method block;

        Families(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> api = Class.forName("io.github.chiselteam.chisel.api.ChiselAPI", false, loader);
            Class<?> family = Class.forName("io.github.chiselteam.chisel.api.family.VariantFamily", false, loader);
            Class<?> variant = Class.forName("io.github.chiselteam.chisel.api.family.Variant", false, loader);
            getFamilies = api.getMethod("getFamilies", RegistryAccess.class);
            getFamily = api.getMethod("getFamily", Block.class, RegistryAccess.class);
            allVariants = family.getMethod("getAllVariants");
            inFamily = family.getMethod("isBlockInFamily", Block.class);
            block = variant.getMethod("getBlock");
        }
    }

    /** Legacy API: flat group names exposed by the Fabric Chisel port. */
    private static final class Lookup {
        final Method names;
        final Method byName;
        final Method byItem;

        Lookup(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> lookup = Class.forName("com.periut.chisel.block.ChiselGroupLookup", false, loader);
            names = lookup.getMethod("getGroupNameIterator");
            byName = lookup.getMethod("getBlocksInGroup", String.class);
            byItem = lookup.getMethod("getBlocksInGroup", Item.class);
        }
    }
}
