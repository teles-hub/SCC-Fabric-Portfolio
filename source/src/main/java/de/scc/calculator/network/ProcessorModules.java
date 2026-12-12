package de.scc.calculator.network;

import de.scc.calculator.registry.SccItems;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Bit mapping of the three Processing Calculator modules.
 *
 * <p>Installation, ordering and waiting are handled by {@link ModuleSlots};
 * this class only keeps the original bit order and item identity in one place
 * so the block entity, the menu and the screen cannot disagree.</p>
 */
public final class ProcessorModules {
    public static final int[] BITS = {1, 2, 4};

    private ProcessorModules() {
    }

    public static int bitOf(int index) {
        return index >= 0 && index < BITS.length ? BITS[index] : 0;
    }

    public static int indexOf(int bit) {
        for (int index = 0; index < BITS.length; index++) {
            if (BITS[index] == bit) return index;
        }
        return -1;
    }

    public static String key(int bit) {
        return switch (bit) {
            case 1 -> "routing";
            case 2 -> "supply";
            case 4 -> "pattern";
            default -> "none";
        };
    }

    @Nullable
    public static Item item(int bit) {
        return switch (bit) {
            case 1 -> SccItems.ROUTING_MODULE.get();
            case 2 -> SccItems.SUPPLY_MODULE.get();
            case 4 -> SccItems.PATTERN_MODULE.get();
            default -> null;
        };
    }

    public static ItemStack stack(int bit) {
        Item item = item(bit);
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    public static String describe(int modules) {
        StringBuilder result = new StringBuilder();
        for (int bit : BITS) {
            if ((modules & bit) == 0) continue;
            if (result.length() > 0) result.append('+');
            result.append(key(bit));
        }
        return result.length() == 0 ? "none" : result.toString();
    }

    public static int bitOfItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0;
        for (int bit : BITS) {
            Item item = item(bit);
            if (item != null && stack.is(item)) return bit;
        }
        return 0;
    }
}
