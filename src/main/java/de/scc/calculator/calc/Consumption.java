package de.scc.calculator.calc;

import de.scc.calculator.SccConfig;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;

/** Decides whether an ingredient is consumed, using the configured keep-item patterns. */
public final class Consumption {
    private Consumption() {
    }

    public static boolean isConsumed(StackKey key) {
        return key != null && isConsumed(key.item());
    }

    public static boolean isConsumed(Item item) {
        if (item == null) {
            return false;
        }
        // Tools keep their identity through damage and recipes that return the
        // item itself are not consuming it, whatever the config says.
        try {
            ItemStack stack = item.getDefaultInstance();
            if (stack.isDamageableItem()) {
                return false;
            }
            if (RecipeUtil.remainsItself(stack)) {
                return false;
            }
        } catch (Throwable ignored) {
        }

        String id = RecipeUtil.itemId(item).toLowerCase(Locale.ROOT);
        List<String> kept = SccConfig.get().nonConsumedItems;
        if (kept == null) {
            return true;
        }
        for (String pattern : kept) {
            if (pattern != null && matches(id, pattern.toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Matches an item id against a keep-item pattern where {@code *} stands for
     * any run of characters. A leading literal must start the id, a trailing
     * literal must end it, and middle literals must appear in order.
     */
    private static boolean matches(String value, String pattern) {
        if (pattern.isEmpty()) {
            return false;
        }
        if (pattern.indexOf('*') < 0) {
            return value.equals(pattern);
        }

        String[] parts = pattern.split("\\*", -1);
        int cursor = 0;
        for (int index = 0; index < parts.length; index++) {
            String part = parts[index];
            if (part.isEmpty()) {
                continue;
            }
            if (index == 0) {
                if (!value.startsWith(part)) {
                    return false;
                }
                cursor = part.length();
            } else if (index == parts.length - 1 && !pattern.endsWith("*")) {
                return value.endsWith(part) && value.length() - part.length() >= cursor;
            } else {
                int found = value.indexOf(part, cursor);
                if (found < 0) {
                    return false;
                }
                cursor = found + part.length();
            }
        }
        return true;
    }
}
