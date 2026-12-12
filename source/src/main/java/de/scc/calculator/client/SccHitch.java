package de.scc.calculator.client;

import de.scc.calculator.SccLog;
import net.minecraft.client.Minecraft;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Locale;

/**
 * Reports long client stalls with GC and heap context, ported from the
 * original. The original measured frame time through NeoForge render events
 * and broke it down into SCC/sky/window/planner time; Fabric has no frame event
 * and the port has no callers feeding those counters, so the measurement is the
 * interval between client ticks and the log line omits the breakdown.
 */
public final class SccHitch {
    private static final long HITCH_NANOS = 100_000_000L;
    private static final long REPORT_EVERY_NANOS = 5_000_000_000L;
    private static final long WARMUP_NANOS = 30_000_000_000L;

    private static final List<GarbageCollectorMXBean> GC = ManagementFactory.getGarbageCollectorMXBeans();
    private static long lastTick;
    private static long gcAtLastTick;
    private static long levelSince;
    private static long lastReport;
    private static int suppressed;
    private static long suppressedWorst;

    private SccHitch() { }

    /** Called from END_CLIENT_TICK; the original hooked RenderFrameEvent.Pre. */
    public static void tick(Minecraft minecraft) {
        long now = System.nanoTime();
        if (minecraft == null || minecraft.level == null || minecraft.isPaused()) {
            levelSince = 0L;
            lastTick = 0L;
            return;
        }
        if (levelSince == 0L) levelSince = now;
        long gc = gcMillis();
        if (lastTick != 0L && now - levelSince > WARMUP_NANOS) {
            long elapsed = now - lastTick;
            if (elapsed > HITCH_NANOS) note(now, elapsed, gc - gcAtLastTick);
        }
        lastTick = now;
        gcAtLastTick = gc;
    }

    private static long gcMillis() {
        long total = 0L;
        for (GarbageCollectorMXBean gc : GC) {
            long time = gc.getCollectionTime();
            if (time > 0L) total += time;
        }
        return total;
    }

    private static void note(long now, long elapsed, long gcMillis) {
        if (now - lastReport < REPORT_EVERY_NANOS) {
            suppressed++;
            suppressedWorst = Math.max(suppressedWorst, elapsed);
            return;
        }
        lastReport = now;
        Runtime runtime = Runtime.getRuntime();
        long used = runtime.totalMemory() - runtime.freeMemory() >> 20;
        long max = runtime.maxMemory() >> 20;
        long ms = elapsed / 1_000_000L;
        String cause = gcMillis >= ms / 2L
                ? "garbage collection - memory pressure, not SCC"
                : "another mod or the game itself (SCC timing is not instrumented in this port)";
        String extra = suppressed == 0 ? ""
                : String.format("  (+%d more since the last line, worst %d ms)",
                        suppressed, suppressedWorst / 1_000_000L);
        SccLog.info("hitch", String.format(Locale.ROOT,
                "frame took %d ms, GC %d ms, heap %d/%d MB -> %s%s",
                ms, gcMillis, used, max, cause, extra));
        suppressed = 0;
        suppressedWorst = 0L;
    }
}
