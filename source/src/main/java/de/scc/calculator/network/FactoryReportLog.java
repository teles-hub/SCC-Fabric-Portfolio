package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Data model of the factory-log records read by {@link FactoryReport}.
 *
 * <p>SCC 1.7.1 {@code FactoryLog} is not a class in this port: the 1.7.1
 * fidelity ledger maps it to
 * {@link ControllerRegistry.ControllerHooks#tickFactoryLog}, which is a no-op
 * hook today, so there is no saved statistics store to query. This helper keeps
 * exactly the fields of {@code FactoryLog.Net}, {@code Machine}, {@code Ref}
 * and {@code ItemStat} that the report reads, with the original ring layout, so
 * the report algorithm stays a line-for-line port. A future factory-log
 * implementation (or the controller hook) fills it through {@link #setSource};
 * nothing here samples or persists by itself.</p>
 *
 * <p>The original {@code SLOT_TICKS}/{@code TIME_DIV} pair is kept: the time
 * compression knob has no server config entry in this port, so
 * {@link #TIME_DIV} stays 1 unless a caller changes it.</p>
 */
final class FactoryReportLog {
    static final int RINGS = 3;
    static final int[] SLOTS = {12, 48, 30};
    static final long[] SLOT_TICKS = {6000L, 72000L, 1728000L};
    static final String[] BLOCKERS = {
            "working", "missing", "nomachine", "nocrafter", "machinefull", "storagefull",
            "nofuel", "locked", "paused", "nopower", "queue", "other"};
    static int TIME_DIV = 1;

    private FactoryReportLog() {
    }

    static long slotTicks(int ring) {
        return Math.max(1L, SLOT_TICKS[ring] / Math.max(1, TIME_DIV));
    }

    /** Supplies the factory-log record of a network, or null when none was sampled. */
    @FunctionalInterface
    interface Source {
        @Nullable Net netOf(@Nullable SccNetworkView view);
    }

    @Nullable private static volatile Source source;

    /** Installs the factory-log provider; null restores the unsampled state. */
    static void setSource(@Nullable Source value) {
        source = value;
    }

    @Nullable
    static Net netOf(@Nullable SccNetworkView view) {
        Source current = source;
        return current == null || view == null ? null : current.netOf(view);
    }

    /** Per-item counters, indexed by group ({@code ""} is the total group). */
    static final class ItemStat {
        final String item;
        final Map<String, int[][]> byGroup = new LinkedHashMap<>();

        ItemStat(String item) {
            this.item = item;
        }
    }

    /** One machine of the network with its per-ring sample counters. */
    static final class Machine {
        final String key;
        String group = "";
        String icon = "";
        String label = "";
        byte kind;
        BlockPos pos = BlockPos.ZERO;
        final int[][] rings = new int[RINGS][];
        transient String liveKey = "";
        transient int liveState = -1;
        transient String liveItem = "";

        Machine(String key) {
            this.key = key;
            for (int ring = 0; ring < RINGS; ring++) rings[ring] = new int[SLOTS[ring] * 10];
        }
    }

    /** A machine attached to the network. */
    record Ref(Machine machine) {
    }

    /** One sampled network: slot cursors, net counters, group energy and item stats. */
    static final class Net {
        String id;
        final long[] slot = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        final long[][] net = new long[RINGS][];
        final Map<String, long[][]> groupFe = new LinkedHashMap<>();
        final LinkedHashMap<String, ItemStat> items = new LinkedHashMap<>(16, 0.75F, true);
        long firstSeen = -1L;
        List<Ref> refs = List.of();

        Net(String id) {
            this.id = id;
            for (int ring = 0; ring < RINGS; ring++) net[ring] = new long[SLOTS[ring] * 21];
        }
    }
}
