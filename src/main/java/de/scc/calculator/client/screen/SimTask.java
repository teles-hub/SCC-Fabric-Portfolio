package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Cooperatively scheduled one-shot job on a daemon thread. The planner slices
 * long searches through {@link #checkpoint()}, so the client tick never blocks
 * on a full craft simulation. Ported from SCC 1.6.5; pure Java, no loader API.
 */
public final class SimTask<T> {
    private static final ThreadLocal<SimTask<?>> CURRENT = new ThreadLocal<>();
    @Nullable
    private static volatile SimTask<?> active;
    private final Supplier<T> job;
    private final String label;
    private final Semaphore resume = new Semaphore(0);
    private final Semaphore yielded = new Semaphore(0);
    private volatile long sliceEnd;
    private volatile boolean started;
    private volatile boolean done;
    private volatile boolean cancelled;
    @Nullable
    private T result;
    @Nullable
    private Throwable error;
    private long busyNanos;
    private int slices;
    private volatile long lastStep;
    private long paused;
    private static final long ORPHAN_NANOS = 2000000000L;

    public SimTask(String label, Supplier<T> job) {
        this.label = label;
        this.job = job;
    }

    private void run() {
        resume.acquireUninterruptibly();
        CURRENT.set(this);
        try {
            if (!cancelled) {
                result = job.get();
            }
        } catch (Throwable failure) {
            error = failure;
        } finally {
            CURRENT.remove();
            done = true;
            yielded.release();
        }
    }

    public boolean step(long nanos) {
        if (done) {
            return true;
        }

        if (!started) {
            SimTask<?> running = active;
            if (running != null && running != this && !running.done && CURRENT.get() == null) {
                running.cancel();
                if (active == running) {
                    active = null;
                }
                SccLog.debug("order", "planning for " + running.label + " interrupted: " + label + " starts");
            }

            started = true;
            active = this;
            Thread worker = new Thread(null, this::run, "SCC planner", 16777216L);
            worker.setDaemon(true);
            worker.start();
        }

        slices++;
        long begin = System.nanoTime();
        sliceEnd = begin + Math.max(0L, nanos);
        resume.release();
        yielded.acquireUninterruptibly();
        long end = System.nanoTime();
        busyNanos += end - begin;
        lastStep = end;
        if (done && active == this) {
            active = null;
        }
        return done;
    }

    public void finish() {
        while (!step(Long.MAX_VALUE)) {
        }
    }

    public void cancel() {
        if (!done) {
            cancelled = true;
            if (!started) {
                done = true;
            } else {
                finish();
            }
        }
    }

    public boolean isDone() {
        return done;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    @Nullable
    public T result() {
        return done && !cancelled && error == null ? result : null;
    }

    @Nullable
    public Throwable error() {
        return error;
    }

    public String label() {
        return label;
    }

    public long busyMillis() {
        return busyNanos / 1000000L;
    }

    public int slices() {
        return slices;
    }

    public static void checkpoint() {
        SimTask<?> task = CURRENT.get();
        if (task != null && System.nanoTime() >= task.sliceEnd && !task.cancelled) {
            long begin = System.nanoTime();
            task.yielded.release();
            task.resume.acquireUninterruptibly();
            task.paused = task.paused + (System.nanoTime() - begin);
        }
    }

    public static long pausedNanos() {
        SimTask<?> task = CURRENT.get();
        return task == null ? 0L : task.paused;
    }

    public static boolean aborting() {
        SimTask<?> task = CURRENT.get();
        return task != null && task.cancelled;
    }

    public static boolean onWorker() {
        return CURRENT.get() != null;
    }

    public static boolean parked() {
        SimTask<?> task = active;
        if (task != null && !task.done && CURRENT.get() == null) {
            if (System.nanoTime() - task.lastStep > ORPHAN_NANOS) {
                cancelParked("nobody is waiting for it any more");
                return false;
            }
            return true;
        }
        return false;
    }

    public static boolean cancelParked(String reason) {
        SimTask<?> task = active;
        if (task != null && !task.done && CURRENT.get() == null) {
            task.cancel();
            if (active == task) {
                active = null;
            }
            SccLog.debug("order", "planning for " + task.label + " interrupted: " + reason);
            return true;
        }
        return false;
    }
}
