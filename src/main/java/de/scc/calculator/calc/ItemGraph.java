package de.scc.calculator.calc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Cached, ingredient-level view of a {@link RecipeBook}. */
public final class ItemGraph {
    private final RecipeBook book;
    private final Map<String, List<Child>> children = new HashMap<>();
    private final Map<String, List<StackKey>> keyOptions = new HashMap<>();
    private final Map<String, List<StackKey>> refinedFiltered = new HashMap<>();

    public record Child(StackKey item, int count, boolean consumed, String key) {
    }

    public ItemGraph(RecipeBook book) {
        this.book = book == null ? new RecipeBook() : book;
    }

    /** Discards cached ingredient choices after settings or provider data change. */
    public void refreshPreferred() {
        children.clear();
    }

    public List<Child> childrenOf(SccRecipe recipe) {
        if (recipe == null || recipe.inputs().isEmpty()) {
            return List.of();
        }
        String cachedKey = recipe.id() + "|" + recipe.output().encode();
        List<Child> existing = children.get(cachedKey);
        if (existing != null) {
            return existing;
        }

        List<Child> result = new ArrayList<>(recipe.inputs().size());
        Set<StackKey> preferred = CalcSettings.preferredKeys();
        for (int index = 0; index < recipe.inputs().size(); index++) {
            SccRecipe.Input input = recipe.inputs().get(index);
            List<StackKey> options = input.options();
            if (options == null || options.isEmpty()) {
                continue;
            }
            String slot = slotKey(recipe.id(), index);
            keyOptions.putIfAbsent(RecipeUtil.keyOf(options), options);
            keyOptions.putIfAbsent(slot, options);
            StackKey chosen = choose(options, preferred, slot);
            if (chosen == null) {
                continue;
            }
            result.add(new Child(chosen, Math.max(1, input.count()), input.consumed(), slot));
        }
        List<Child> immutable = List.copyOf(result);
        children.put(cachedKey, immutable);
        return immutable;
    }

    private static StackKey choose(List<StackKey> options, Set<StackKey> preferred, String slot) {
        StackKey override = CalcSettings.get().ingredientOverride(slot);
        if (override != null && options.contains(override)) {
            return override;
        }
        for (StackKey option : options) {
            if (option != null && preferred.contains(option)) {
                return option;
            }
        }

        StackKey best = null;
        int bestRank = Integer.MAX_VALUE;
        for (StackKey option : options) {
            if (option == null) {
                continue;
            }
            int rank = option.plain() ? 0 : option.onlyModData() ? 1 : 2;
            if (best == null || rank < bestRank
                    || rank == bestRank && RecipeUtil.compareKeys(option, best) < 0) {
                best = option;
                bestRank = rank;
            }
        }
        return best;
    }

    private static String slotKey(String recipeId, int index) {
        return (recipeId == null ? "?" : recipeId) + "#" + index;
    }

    /** All ingredient options registered for a graph key. */
    public List<StackKey> optionsOf(String key) {
        List<StackKey> options = keyOptions.get(key);
        return options == null ? List.of() : options;
    }

    /**
     * Options for a key after dropping entries another option already refines:
     * an entry is refined when a recipe producing it also consumes a sibling
     * option while needing something else, and that sibling itself has a recipe
     * that uses both.
     */
    public List<StackKey> baseOptionsOf(String key) {
        List<StackKey> options = keyOptions.get(key);
        return options == null ? List.of() : baseOptions(key, options);
    }

    private List<StackKey> baseOptions(String key, List<StackKey> options) {
        if (options.size() < 2) {
            return options;
        }
        List<StackKey> cached = refinedFiltered.get(key);
        if (cached != null) {
            return cached;
        }

        Set<StackKey> all = new LinkedHashSet<>(options);
        List<StackKey> kept = new ArrayList<>(options.size());
        boolean hasVanilla = false;
        boolean keptVanilla = false;
        for (StackKey option : options) {
            boolean vanilla = RecipeUtil.isVanilla(option.item());
            if (vanilla) {
                hasVanilla = true;
            }
            if (!refinedFrom(option, all)) {
                kept.add(option);
                if (vanilla) {
                    keptVanilla = true;
                }
            }
        }

        List<StackKey> result = !kept.isEmpty() && (!hasVanilla || keptVanilla)
                ? List.copyOf(kept) : options;
        refinedFiltered.put(key, result);
        return result;
    }

    private boolean refinedFrom(StackKey option, Set<StackKey> all) {
        for (SccRecipe recipe : book.recipesFor(option)) {
            StackKey partner = null;
            boolean hasOther = false;
            for (SccRecipe.Input input : recipe.inputs()) {
                if (!input.consumed()) {
                    continue;
                }
                boolean found = false;
                for (StackKey candidate : input.options()) {
                    if (!candidate.equals(option) && all.contains(candidate)) {
                        partner = candidate;
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    hasOther = true;
                }
            }
            if (partner != null && hasOther && !refinedWith(partner, option)) {
                return true;
            }
        }
        return false;
    }

    private boolean refinedWith(StackKey partner, StackKey option) {
        for (SccRecipe recipe : book.recipesFor(partner)) {
            boolean usesOption = false;
            boolean usesOther = false;
            for (SccRecipe.Input input : recipe.inputs()) {
                if (!input.consumed()) {
                    continue;
                }
                if (input.options().contains(option)) {
                    usesOption = true;
                } else {
                    usesOther = true;
                }
            }
            if (usesOption && usesOther) {
                return true;
            }
        }
        return false;
    }

    public RecipeBook book() {
        return book;
    }

    public Set<StackKey> allItems() {
        return book.allItems();
    }

    public int totalItems() {
        return new LinkedHashSet<>(allItems()).size();
    }
}
