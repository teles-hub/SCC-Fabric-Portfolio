package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import java.util.Map;
import net.minecraft.Util;

/**
 * Short-lived terminal stock cache: a snapshot stays valid for 30 seconds.
 *
 * <p>Ported from SCC 1.6.5 {@code client.TerminalStock}; it lives with the other
 * terminal model classes in this port.</p>
 */
public final class TerminalStock {
    private static final long MAX_AGE = 30000L;
    private static Map<StackKey, Long> stock = Map.of();
    private static long stamp;

    private TerminalStock() {
    }

    public static void update(Map<StackKey, Long> stock) {
        TerminalStock.stock = stock;
        stamp = Util.getMillis();
    }

    public static boolean isFresh() {
        return !stock.isEmpty() && Util.getMillis() - stamp < MAX_AGE;
    }

    public static Map<StackKey, Long> current() {
        return isFresh() ? stock : Map.of();
    }

    public static void clear() {
        stock = Map.of();
        stamp = 0L;
    }
}
