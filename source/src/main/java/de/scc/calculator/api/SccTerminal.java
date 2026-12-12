package de.scc.calculator.api;

import de.scc.calculator.calc.StackKey;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Server-safe extension points for entries displayed by an SCC terminal.
 *
 * <p>Unlike the original NeoForge API, this common-side contract does not
 * reference Minecraft client Screen classes. Client UI adapters can provide
 * their own screen bridge without making dedicated servers load client types.</p>
 */
public final class SccTerminal {
    private static final List<Entry> ENTRIES = new CopyOnWriteArrayList<>();

    private SccTerminal() { }

    /** Register an entry by namespaced ID; a duplicate ID replaces the previous entry. */
    public static void addEntry(Entry entry) {
        if (entry != null) {
            ENTRIES.removeIf(existing -> existing.id().equals(entry.id()));
            ENTRIES.add(entry);
        }
    }

    public static List<Entry> entries() {
        return ENTRIES;
    }

    /** Count one component-sensitive item variant in a terminal handle's stock snapshot. */
    public static long count(Handle handle, ItemStack stack) {
        if (handle == null || stack == null || stack.isEmpty()) return 0L;
        StackKey key = StackKey.of(stack);
        Long amount = key == null ? null : handle.stock().get(key);
        return amount == null ? 0L : amount;
    }

    public record Entry(String id, String glyph, Supplier<Component> title,
                        Supplier<Component> help, Consumer<Handle> open) { }

    /** Narrow server-safe contract for a terminal session. */
    public interface Handle {
        BlockPos terminalPos();
        Map<StackKey, Long> stock();
        boolean order(StackKey item, long amount, boolean simulate);
        boolean craftable(StackKey item);
        void back();
    }
}
