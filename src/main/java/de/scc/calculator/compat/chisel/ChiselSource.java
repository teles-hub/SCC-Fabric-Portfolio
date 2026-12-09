package de.scc.calculator.compat.chisel;

import de.scc.calculator.calc.RecipeBook;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * One optional chisel-like mod (Rechiseled, Chisel, Chipped).
 *
 * <p>Implementations never link against the optional mod: they probe
 * {@code FabricLoader} for the mod id and reach its API through reflection, so
 * a missing mod always degrades to {@link #loaded()} returning {@code false}.</p>
 */
public interface ChiselSource {
    String modId();

    String category();

    Set<String> groupPages();

    boolean loaded();

    void addRecipes(RecipeBook book, @Nullable Level level);

    @Nullable
    int[] conversion(Level level, Item from, Item to);
}
