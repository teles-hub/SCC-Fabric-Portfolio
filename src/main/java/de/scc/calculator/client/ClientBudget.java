package de.scc.calculator.client;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import net.minecraft.client.Minecraft;

/**
 * Client-side compute budget of the terminal.
 *
 * <p>Faithful port of SCC 1.6.5 {@code ClientBudget}: the same FPS scaling,
 * the same pause windows after expensive work and the same once-a-minute
 * report. Only the imports change; Fabric keeps
 * {@link Minecraft#getFps()} and {@link StackKey#reportSpread()}.</p>
 */
public final class ClientBudget {
    private static final long SHARE = 25L;
    private static long blockedUntil;
    private static long spentAnalysis;
    private static long spentIndex;
    private static long spentCraft;
    private static long worstUnit;
    private static long reportAt;
    private static int reports;
    private static final int FPS_FLOOR = 40;
    private static final int FPS_FULL = 100;
    private static final long SCREEN_SHARE = 6L;
    private static long screenBlockedUntil;

    private ClientBudget() {
    }

    public static boolean allow() {
        return System.nanoTime() >= blockedUntil;
    }

    public static long scaled(long value) {
        int fps = fps();
        if (fps <= 0) {
            return value;
        }

        if (fps >= FPS_FULL) {
            return value;
        }

        if (fps <= FPS_FLOOR) {
            return 0L;
        }

        long range = 60L;
        return value * (fps - FPS_FLOOR) / range;
    }

    private static int fps() {
        try {
            return Minecraft.getInstance().getFps();
        } catch (Throwable failure) {
            return 0;
        }
    }

    public static void spent(long nanos) {
        if (nanos > 0L) {
            blockedUntil = System.nanoTime() + nanos * SHARE;
        }
    }

    public static void noteAnalysis(long nanos) {
        spentAnalysis += nanos;
    }

    public static void noteIndex(long nanos) {
        spentIndex += nanos;
    }

    public static long screenPause(long nanos) {
        int fps = fps();
        if (fps <= 0 || fps >= FPS_FULL) {
            return 0L;
        }

        if (fps <= FPS_FLOOR) {
            return nanos * 8L;
        }

        long factor = 8L - 7L * (fps - FPS_FLOOR) / 60L;
        return nanos * Math.max(0L, factor);
    }

    public static boolean screenAllow() {
        return System.nanoTime() >= screenBlockedUntil;
    }

    public static void screenSpent(long nanos) {
        if (nanos > 0L) {
            screenBlockedUntil = System.nanoTime() + nanos * 5L;
        }
    }

    public static void noteCraft(long nanos) {
        spentCraft += nanos;
        if (nanos > worstUnit) {
            worstUnit = nanos;
        }
    }

    public static void report() {
        long now = System.nanoTime();
        if (reportAt == 0L) {
            reportAt = now + 60000000000L;
        } else if (now >= reportAt) {
            reportAt = now + 60000000000L;
            StackKey.reportSpread();
            long total = spentAnalysis + spentIndex + spentCraft;
            long millis = total / 1000000L;
            if (millis > 400L && reports < 10) {
                reports++;
                SccLog.warn(
                        "tick",
                        "SCC spent "
                                + millis
                                + " ms computing in the last minute (analysis "
                                + spentAnalysis / 1000000L
                                + " ms, search index "
                                + spentIndex / 1000000L
                                + " ms, craftability "
                                + spentCraft / 1000000L
                                + " ms), longest single query "
                                + worstUnit / 1000000L
                                + " ms."
                );
            }

            spentAnalysis = 0L;
            spentIndex = 0L;
            spentCraft = 0L;
            worstUnit = 0L;
        }
    }
}
