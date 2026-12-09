package de.scc.calculator.compat.chisel;

import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Turns a chisel mod's block groups into SCC recipe-book entries.
 *
 * <p>Every group with at least two distinct items becomes one recipe per
 * non-base variant. A "base" is an item that is vanilla or crafted by a vanilla
 * recipe; bases are preferred as the ingredient so a chiseled block is never
 * consumed to make another chiseled block. Ported from SCC 1.6.5
 * {@code ChiselGroups}.</p>
 */
public final class ChiselGroups {
    private ChiselGroups() {
    }

    public static Count add(RecipeBook book, String prefix, ResourceLocation category,
                            String displayName, Collection<? extends Collection<Item>> groups) {
        int recipes = 0;
        int groupsAdded = 0;

        groupLoop:
        for (Collection<Item> group : groups) {
            LinkedHashSet<Item> distinct = new LinkedHashSet<>();
            for (Item item : group) {
                if (item != null && item != Items.AIR) distinct.add(item);
            }
            if (distinct.size() < 2) continue;

            List<StackKey> bases = new ArrayList<>();
            List<Item> variants = new ArrayList<>();
            for (Item item : distinct) {
                if (isBase(book, item)) {
                    StackKey key = StackKey.of(item);
                    if (key != null && !bases.contains(key)) bases.add(key);
                } else {
                    variants.add(item);
                }
            }

            boolean noBase = bases.isEmpty();
            if (variants.isEmpty()) continue;
            List<StackKey> ordered = rawFirst(book, bases);
            int before = recipes;
            Iterator<Item> iterator = variants.iterator();
            while (true) {
                Item variant;
                StackKey output;
                List<StackKey> options;
                while (true) {
                    if (!iterator.hasNext()) {
                        if (recipes > before) groupsAdded++;
                        continue groupLoop;
                    }
                    variant = iterator.next();
                    output = StackKey.of(variant);
                    if (output == null) continue;
                    options = ordered;
                    if (!noBase) break;

                    // Without a vanilla base any other member of the group may
                    // be consumed, except the variant being produced.
                    options = new ArrayList<>();
                    for (Item member : distinct) {
                        StackKey key = StackKey.of(member);
                        if (key != null && !key.equals(output) && !options.contains(key)) options.add(key);
                    }
                    if (!options.isEmpty()) break;
                }

                ResourceLocation id = BuiltInRegistries.ITEM.getKey(variant);
                book.add(new SccRecipe(
                        "scc:chisel_" + prefix + "/" + id.getNamespace() + "/" + id.getPath(),
                        category,
                        displayName,
                        output,
                        1,
                        List.of(new SccRecipe.Input(options, 1, true))));
                recipes++;
            }
        }

        return new Count(recipes, groupsAdded);
    }

    /**
     * Orders ingredient options so that items not made from another option come
     * first, keeping the cheapest/base block as the preferred ingredient.
     */
    public static List<StackKey> rawFirst(RecipeBook book, List<StackKey> keys) {
        if (keys.size() < 2) return keys;
        List<StackKey> first = new ArrayList<>(keys.size());
        List<StackKey> later = new ArrayList<>();
        for (StackKey key : keys) {
            if (madeFromOther(book, key, keys)) later.add(key);
            else first.add(key);
        }
        if (!later.isEmpty() && !first.isEmpty()) {
            first.addAll(later);
            return List.copyOf(first);
        }
        return keys;
    }

    private static boolean madeFromOther(RecipeBook book, StackKey key, List<StackKey> candidates) {
        for (SccRecipe recipe : book.recipesFor(key)) {
            for (SccRecipe.Input input : recipe.inputs()) {
                if (!input.consumed()) continue;
                for (StackKey option : input.options()) {
                    if (!option.equals(key) && candidates.contains(option)
                            && !madeFrom(book, option, key)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean madeFrom(RecipeBook book, StackKey source, StackKey target) {
        for (SccRecipe recipe : book.recipesFor(source)) {
            for (SccRecipe.Input input : recipe.inputs()) {
                if (input.consumed() && input.options().contains(target)) return true;
            }
        }
        return false;
    }

    public static boolean isBase(RecipeBook book, Item item) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        if ("minecraft".equals(id.getNamespace())) return true;
        for (SccRecipe recipe : book.recipesFor(item)) {
            if ("minecraft".equals(recipe.typeId().getNamespace())) return true;
        }
        return false;
    }

    public record Count(int recipes, int groups) {
    }
}
