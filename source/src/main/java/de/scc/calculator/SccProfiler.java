package de.scc.calculator;

import com.sun.management.ThreadMXBean;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight timing profiler, ported from the original. Callers wrap a hot
 * path with {@link #begin()} / {@link #end(String, long)}; {@link #report()}
 * returns the accumulated lines for the {@code /scc profile} command.
 */
public final class SccProfiler {
    private static volatile boolean on;
    private static final Map<String, long[]> MARKS = new ConcurrentHashMap<>();
    private static final AtomicLong SINCE_NANOS = new AtomicLong(System.nanoTime());
    private static final RuntimeMXBean RUNTIME = ManagementFactory.getRuntimeMXBean();
    private static final long LONG_CALL_NANOS = 8_000_000L;
    private static final long SLOW_CALL_NANOS = 5_000_000L;
    private static final List<GarbageCollectorMXBean> GCS = ManagementFactory.getGarbageCollectorMXBeans();
    private static final ThreadLocal<GcMarks> GC_MARKS = ThreadLocal.withInitial(GcMarks::new);
    private static int longCalls;
    public static volatile boolean alloc;
    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final ThreadLocal<ArrayDeque<long[]>> OPEN = ThreadLocal.withInitial(ArrayDeque::new);

    private SccProfiler() { }

    public static boolean on() {
        return on;
    }

    public static void setOn(boolean value) {
        on = value;
        reset();
    }

    public static void reset() {
        MARKS.clear();
        SINCE_NANOS.set(System.nanoTime());
        longCalls = 0;
    }

    private static long gcMillis() {
        long total = 0L;
        for (GarbageCollectorMXBean gc : GCS) {
            long time = gc.getCollectionTime();
            if (time > 0L) total += time;
        }
        return total;
    }

    public static long begin() {
        if (!on) return 0L;
        long gc = gcMillis();
        long start = System.nanoTime();
        GcMarks marks = GC_MARKS.get();
        if (marks.depth == marks.start.length) {
            marks.start = Arrays.copyOf(marks.start, marks.depth * 2);
            marks.gc = Arrays.copyOf(marks.gc, marks.depth * 2);
        }
        marks.start[marks.depth] = start;
        marks.gc[marks.depth++] = gc;
        if (alloc) OPEN.get().push(new long[]{start, THREADS.getCurrentThreadAllocatedBytes()});
        return start;
    }

    public static void end(String name, long start) {
        if (start == 0L) return;
        long elapsed = System.nanoTime() - start;
        long[] mark = MARKS.computeIfAbsent(name, ignored -> new long[7]);
        long gcAtStart = -1L;
        GcMarks marks = GC_MARKS.get();
        while (marks.depth > 0) {
            int index = --marks.depth;
            if (marks.start[index] == start) {
                gcAtStart = marks.gc[index];
                break;
            }
        }

        mark[0]++;
        mark[1] += elapsed;
        if (elapsed > mark[3]) mark[3] = elapsed;

        long own = elapsed;
        long gcInside = 0L;
        if (elapsed >= SLOW_CALL_NANOS) {
            if (gcAtStart >= 0L) gcInside = Math.min(elapsed, (gcMillis() - gcAtStart) * 1_000_000L);
            own = Math.max(0L, elapsed - gcInside);
            mark[5]++;
            if (own >= SLOW_CALL_NANOS) mark[6]++;
        }
        if (own > mark[4]) mark[4] = own;

        if (elapsed >= LONG_CALL_NANOS && longCalls++ < 200) {
            SccLog.info("timing", String.format(Locale.ROOT,
                    "long call %s: %.2f ms at uptime %.3f s (GC pause inside %.1f ms, own %.2f ms)",
                    name.trim(), elapsed / 1_000_000.0, RUNTIME.getUptime() / 1000.0,
                    gcInside / 1_000_000.0, own / 1_000_000.0));
        }

        if (alloc) {
            ArrayDeque<long[]> open = OPEN.get();
            while (!open.isEmpty()) {
                long[] entry = open.pop();
                if (entry[0] == start) {
                    mark[2] += THREADS.getCurrentThreadAllocatedBytes() - entry[1];
                    break;
                }
            }
        }
    }

    public static List<String> report() {
        long span = Math.max(1L, System.nanoTime() - SINCE_NANOS.get());
        double seconds = span / 1.0E9;
        ArrayList<Map.Entry<String, long[]>> entries = new ArrayList<>(MARKS.entrySet());
        entries.sort((left, right) -> Long.compare(right.getValue()[1], left.getValue()[1]));
        ArrayList<String> lines = new ArrayList<>(entries.size() + 1);
        lines.add(String.format(
                "Measured over %.1f s - share of server time in percent (20 ticks/s = 1000 ms/s)", seconds));

        for (Map.Entry<String, long[]> entry : entries) {
            long[] mark = entry.getValue();
            long calls = mark[0];
            double totalMs = mark[1] / 1_000_000.0;
            double perSecond = totalMs / seconds;
            double perCall = calls == 0L ? 0.0 : mark[1] / 1000.0 / calls;
            String memory = mark.length > 2 && mark[2] > 0L
                    ? String.format("  %8.2f MB/s alloc  %8.1f KB per call",
                            mark[2] / 1_000_000.0 / seconds,
                            calls == 0L ? 0.0 : mark[2] / 1000.0 / calls)
                    : "";
            String slow = String.format("  own max %8.1f us  >=5ms %d (own %d)",
                    mark[4] / 1000.0, mark[5], mark[6]);
            lines.add(String.format(
                    "%-28s %8.2f ms/s  (%4.1f %%)  %8.0f calls/s  %7.1f us per call  max %8.1f us%s%s",
                    entry.getKey(), perSecond, perSecond / 10.0, calls / seconds, perCall,
                    mark[3] / 1000.0, slow, memory));
        }

        if (entries.isEmpty()) lines.add("nothing measured - is the profiler actually running?");
        return lines;
    }

    private static final class GcMarks {
        long[] start = new long[32];
        long[] gc = new long[32];
        int depth;
    }
}
