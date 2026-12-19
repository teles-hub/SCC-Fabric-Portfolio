package de.scc.calculator.client.rei;

import me.shedaniel.rei.api.client.REIRuntime;

/**
 * Search-field bridge into REI, the recipe viewer shipped by Cobbleverse.
 *
 * <p>Only reached through {@code RecipeViewers} behind the
 * {@code roughlyenoughitems} mod check, so vanilla and the other viewers never
 * load this class. Every call keeps the same {@code Throwable} guard as the EMI
 * and JEI bridges; REI types stay out of the descriptors below.</p>
 */
public final class ReiIntegration {
    private ReiIntegration() {
    }

    public static String filterText() {
        try {
            var field = REIRuntime.getInstance().getSearchTextField();
            return field == null ? "" : field.getText();
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static void setFilterText(String text) {
        try {
            var field = REIRuntime.getInstance().getSearchTextField();
            if (field != null) {
                field.setText(text == null ? "" : text);
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean isSearchFocused() {
        try {
            var field = REIRuntime.getInstance().getSearchTextField();
            return field != null && field.isFocused();
        } catch (Throwable ignored) {
            return false;
        }
    }
}
