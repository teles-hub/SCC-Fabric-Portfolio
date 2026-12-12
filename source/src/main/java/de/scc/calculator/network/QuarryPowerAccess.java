package de.scc.calculator.network;

/**
 * Internal SCC power-grid contract for quarry consumers.
 *
 * <p>The installed provider performs transactional extraction from the
 * always-full machine-facing SCC energy supply. The group id is retained for
 * diagnostics; no bypass ledger is used. A missing provider means the quarry
 * fails closed.</p>
 */
public final class QuarryPowerAccess {
    public static final String GROUP = "harvesters";
    private static volatile Provider provider;

    private QuarryPowerAccess() { }

    public static void register(Provider value) {
        provider = value;
    }

    public static long draw(SccNetworkView network, long amount, boolean simulate) {
        Provider current = provider;
        if (current == null || amount <= 0L) return 0L;
        long drawn = current.draw(network, GROUP, amount, simulate);
        return Math.max(0L, Math.min(amount, drawn));
    }

    public static boolean available() {
        return provider != null;
    }

    public static void clearForTests() {
        provider = null;
    }

    @FunctionalInterface
    public interface Provider {
        long draw(SccNetworkView network, String group, long amount, boolean simulate);
    }
}
