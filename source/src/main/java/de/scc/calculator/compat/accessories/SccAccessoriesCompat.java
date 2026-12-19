package de.scc.calculator.compat.accessories;

import de.scc.calculator.SccLog;
import io.wispforest.accessories.api.AccessoriesCapability;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

/**
 * Optional bridge to Accessories, which is present in the target Cobbleverse pack.
 *
 * <p>This class is only loaded after the caller verifies that the Accessories mod
 * is installed. The API dependency is compile-only and is never bundled by SCC.</p>
 *
 * <p>Accessories versions drift across packs, so every call is guarded against
 * linkage failures: a mismatched API yields an empty result instead of crashing
 * the caller.</p>
 */
public final class SccAccessoriesCompat {
    private static final long WARN_INTERVAL_MS = 5L * 60L * 1000L;
    private static final AtomicLong LAST_WARN = new AtomicLong();

    private SccAccessoriesCompat() { }

    public static ItemStack findEquipped(Player player, Predicate<ItemStack> predicate) {
        if (player == null || predicate == null) return ItemStack.EMPTY;
        try {
            var optional = AccessoriesCapability.getOptionally(player);
            if (optional.isEmpty()) return ItemStack.EMPTY;
            var capability = optional.get();
            for (var entry : capability.getAllEquipped()) {
                ItemStack stack = entry.stack();
                if (stack != null && !stack.isEmpty() && predicate.test(stack)) return stack;
            }
            return ItemStack.EMPTY;
        } catch (LinkageError unsupported) {
            warnUnsupported(unsupported);
            return ItemStack.EMPTY;
        }
    }

    /**
     * Visits every equipped accessory, stopping when {@code action} returns false.
     * Fabric replacement for the original equipped-slot iteration helper.
     */
    public static void forEachEquipped(Player player, Predicate<ItemStack> action) {
        if (player == null || action == null) return;
        try {
            var optional = AccessoriesCapability.getOptionally(player);
            if (optional.isEmpty()) return;
            var capability = optional.get();
            for (var entry : capability.getAllEquipped()) {
                ItemStack stack = entry.stack();
                if (stack != null && !stack.isEmpty() && !action.test(stack)) break;
            }
        } catch (LinkageError unsupported) {
            warnUnsupported(unsupported);
        }
    }

    /** One warning per window: callers run this every tick for every player. */
    private static void warnUnsupported(LinkageError failure) {
        long now = System.currentTimeMillis();
        long last = LAST_WARN.get();
        if (now - last < WARN_INTERVAL_MS || !LAST_WARN.compareAndSet(last, now)) return;
        SccLog.warn("accessories", "Accessories API mismatch, equipped-slot lookups disabled: " + failure);
    }
}
