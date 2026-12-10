package de.scc.calculator.client;

import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.screen.CraftSim;
import de.scc.calculator.network.CraftStep;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * Craftables advertised by the AE2/RS terminal integration text.
 *
 * <p>Ported from SCC 1.6.5 {@code client.Ae2Book}. AE2 is not part of the
 * Fabric build, so nothing feeds {@link #set(String)} from a live AE2 screen;
 * the class still keeps the original bookkeeping so callers (CraftSim) see the
 * exact degraded path: an empty book means {@link #canCraft(StackKey)} is
 * false and no AE2 pseudo-recipe is offered.</p>
 */
public final class Ae2Book {
    private static String raw = "";
    private static Set<StackKey> craftables = Set.of();
    private static Set<StackKey> rsCraftables = Set.of();
    private static final Map<StackKey, SccRecipe> RECIPES = new HashMap<>();

    private Ae2Book() {
    }

    public static void set(String text) {
        String value = text == null ? "" : text;
        if (value.equals(raw)) {
            return;
        }

        raw = value;
        RECIPES.clear();
        CraftSim.invalidate();
        if (value.isBlank()) {
            craftables = Set.of();
            rsCraftables = Set.of();
            return;
        }

        LinkedHashSet<StackKey> all = new LinkedHashSet<>();
        LinkedHashSet<StackKey> rs = new LinkedHashSet<>();
        boolean afterRsMarker = false;
        for (String line : value.split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            if (line.trim().equals("#rs")) {
                afterRsMarker = true;
                continue;
            }
            StackKey key = StackKey.decode(line.trim());
            if (key != null) {
                all.add(key);
                if (afterRsMarker) {
                    rs.add(key);
                }
            }
        }

        craftables = all;
        rsCraftables = rs.isEmpty() ? Set.of() : rs;
    }

    public static String raw() {
        return raw;
    }

    public static boolean isEmpty() {
        return craftables.isEmpty();
    }

    public static Set<StackKey> results() {
        return craftables;
    }

    public static boolean canCraft(StackKey key) {
        return key != null && craftables.contains(key);
    }

    public static boolean isRs(StackKey key) {
        return key != null && rsCraftables.contains(key);
    }

    private static ResourceLocation typeOf(StackKey key) {
        return isRs(key) ? CraftStep.RS : CraftStep.AE2;
    }

    public static SccRecipe recipeFor(StackKey key) {
        return RECIPES.computeIfAbsent(key, target -> new SccRecipe(
                (isRs(target) ? "rs:" : "ae2:") + target.encode(), typeOf(target),
                isRs(target) ? "RS" : "AE2", target, 1, List.of()));
    }

    public static List<CraftStep> plan(StackKey key, long amount) {
        return canCraft(key) && amount > 0L
                ? List.of(new CraftStep((isRs(key) ? "rs:" : "ae2:") + key.encode(), typeOf(key),
                        key, 1, Math.max(1L, amount), List.of()))
                : null;
    }
}
