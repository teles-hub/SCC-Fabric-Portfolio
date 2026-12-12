package de.scc.calculator.compat.chisel;

import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.compat.rechiseled.RechiseledChisel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Registry of chisel-like integrations (Rechiseled, Chisel, Chipped).
 *
 * <p>Each source is optional and guarded; {@link #anyLoaded()} decides whether
 * the Chisel Calculator has an inventory at all. The source order is the
 * original preference order: Rechiseled first, then Chisel, then Chipped.</p>
 */
public final class Chisels {
    public static final ResourceLocation MACHINE = RechiseledChisel.MACHINE;

    private static final ChiselSource RECHISELED = new ChiselSource() {
        @Override public String modId() { return RechiseledChisel.MODID; }
        @Override public String category() { return RechiseledChisel.CATEGORY; }
        @Override public Set<String> groupPages() { return Set.of(RechiseledChisel.CATEGORY); }
        @Override public boolean loaded() { return RechiseledChisel.loaded(); }
        @Override public void addRecipes(RecipeBook book, @Nullable Level level) {
            RechiseledChisel.add(book, level == null || level.isClientSide());
        }
        @Override public int[] conversion(Level level, Item from, Item to) {
            return RechiseledChisel.conversion(level, from, to);
        }
    };

    public static final List<ChiselSource> SOURCES =
            List.of(RECHISELED, ChiselMod.INSTANCE, ChippedChisel.INSTANCE);

    private Chisels() {
    }

    public static boolean anyLoaded() {
        for (ChiselSource source : SOURCES) {
            if (source.loaded()) return true;
        }
        return false;
    }

    public static Set<String> categories() {
        LinkedHashSet<String> categories = new LinkedHashSet<>();
        for (ChiselSource source : SOURCES) {
            if (source.loaded()) categories.add(source.category());
        }
        return categories;
    }

    public static String primaryCategory() {
        for (ChiselSource source : SOURCES) {
            if (source.loaded()) return source.category();
        }
        return RechiseledChisel.CATEGORY;
    }

    public static boolean isChiselCategory(@Nullable String category) {
        if (category == null) return false;
        for (ChiselSource source : SOURCES) {
            if (source.category().equals(category)) return true;
        }
        return false;
    }

    public static boolean isGroupPage(@Nullable String page) {
        if (page == null) return false;
        for (ChiselSource source : SOURCES) {
            if (source.groupPages().contains(page)) return true;
        }
        return false;
    }

    /** Adds every loaded chisel source without a level (conversions only use loaded items). */
    public static void add(RecipeBook book) {
        add(book, null);
    }

    /** Adds every loaded chisel source; the level lets recipes read the recipe manager. */
    public static void add(RecipeBook book, @Nullable Level level) {
        if (book == null) return;
        for (ChiselSource source : SOURCES) {
            if (source.loaded()) source.addRecipes(book, level);
        }
    }

    @Nullable
    public static int[] conversion(@Nullable Level level, Item from, Item to) {
        if (level == null || from == to) return null;
        for (ChiselSource source : SOURCES) {
            if (!source.loaded()) continue;
            int[] ratio = source.conversion(level, from, to);
            if (ratio != null) return ratio;
        }
        return null;
    }
}
