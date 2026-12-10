package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import java.util.concurrent.locks.LockSupport;

/**
 * Watchdog that reports a craftability query running past its time limit with
 * the stack trace of the thread that owns it. Ported from SCC 1.6.5; pure Java.
 */
final class QueryWatch {
    private static final long LATE_NANOS = 12000000L;
    private static final int MAX_REPORTS = 10;
    private static volatile Thread owner;
    private static volatile long deadline;
    private static volatile StackKey item;
    private static volatile long queryId;
    private static long reportedId = -1L;
    private static int reports;
    private static Thread watcher;

    private QueryWatch() {
    }

    static void begin(StackKey key, long deadlineNanos) {
        if (reports < MAX_REPORTS) {
            owner = Thread.currentThread();
            item = key;
            queryId++;
            deadline = deadlineNanos;
            Thread thread = watcher;
            if (thread == null) {
                thread = new Thread(QueryWatch::run, "SCC query watch");
                thread.setDaemon(true);
                thread.setPriority(1);
                watcher = thread;
                thread.start();
            } else {
                LockSupport.unpark(thread);
            }
        }
    }

    static void end() {
        deadline = 0L;
    }

    private static void run() {
        while (reports < MAX_REPORTS) {
            long limit = deadline;
            if (limit == 0L) {
                LockSupport.parkNanos(200000000L);
                continue;
            }

            LockSupport.parkNanos(3000000L);
            long id = queryId;
            if (deadline == 0L || id == reportedId) {
                continue;
            }

            long late = System.nanoTime() - deadline;
            if (late < LATE_NANOS) {
                continue;
            }

            Thread thread = owner;
            if (thread == null) {
                continue;
            }

            StackTraceElement[] trace = thread.getStackTrace();
            if (deadline == 0L || queryId != id) {
                continue;
            }

            reportedId = id;
            reports++;
            StringBuilder frames = new StringBuilder();
            int shown = 0;
            for (StackTraceElement frame : trace) {
                String className = frame.getClassName();
                if (!className.startsWith("de.scc.") && shown == 0) {
                    continue;
                }
                if (shown > 0 && className.startsWith("net.minecraft.client.Minecraft")) {
                    break;
                }
                frames.append("\n      at ")
                        .append(className.substring(className.lastIndexOf('.') + 1))
                        .append('.').append(frame.getMethodName())
                        .append(':').append(frame.getLineNumber());
                if (++shown >= 22) {
                    break;
                }
            }

            StringBuilder outside = new StringBuilder();
            for (int index = 0; index < Math.min(4, trace.length)
                    && !trace[index].getClassName().startsWith("de.scc."); index++) {
                outside.append("\n      in ").append(trace[index]);
            }

            StackKey key = item;
            SccLog.warn("tick", "craftability query for "
                    + (key == null ? "?" : RecipeUtil.nameOf(key))
                    + " is " + late / 1000000L + " ms past its time limit, here:"
                    + outside + frames);
        }
    }
}
