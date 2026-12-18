package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Job distribution across monitor walls, ported from SCC 1.7.1.
 *
 * <p>Every monitor wall shows the same ordered list of active craft jobs. A
 * monitor with a fixed slot (1..9) always shows that job; the remaining ones
 * split the unclaimed jobs in reading order so the last monitor of a wall
 * lists everything that is left.</p>
 */
public final class MonitorSlots {
    public static final int MAX_SLOT = 9;
    private static final Map<SccCraftJobQueue.Job, Long> SEEN =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static long nextSeen;
    private static final Map<SccNetworkView, Map<Class<?>, Listed>> LISTS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile long wallVersion;
    private static final Comparator<SccNetworkBlockEntity> READING_ORDER =
            Comparator.<SccNetworkBlockEntity, String>comparing(monitor -> monitor.getLevel() == null
                            ? "" : monitor.getLevel().dimension().location().toString())
                    .thenComparingInt(monitor -> -monitor.getBlockPos().getY())
                    .thenComparingInt(MonitorSlots::alongRight)
                    .thenComparingInt(monitor -> monitor.getBlockPos().getX())
                    .thenComparingInt(monitor -> monitor.getBlockPos().getZ())
                    .thenComparingInt(MonitorSlots::sideOf);
    public static final int ROW = 16;
    public static final int COLUMN = 128;

    private MonitorSlots() { }

    /** Stable creation order of a job, used to sort every wall consistently. */
    public static long order(SccCraftJobQueue.Job job) {
        synchronized (SEEN) {
            return SEEN.computeIfAbsent(job, ignored -> ++nextSeen);
        }
    }

    /** Active (non-terminal) jobs of every terminal in the network. */
    public static List<SccCraftJobQueue.Job> jobs(SccNetworkView view) {
        List<SccCraftJobQueue.Job> result = new ArrayList<>();
        if (view == null || view.level() == null) return result;
        Level level = view.level();
        Set<SccTerminalBlockEntity> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (BlockPos pos : view.terminals()) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity instanceof SccTerminalBlockEntity terminal) {
                collect(terminal, seen, result);
            } else if (entity instanceof SccCableBusBlockEntity bus) {
                for (BlockEntity part : bus.parts()) {
                    if (part instanceof SccTerminalBlockEntity terminal) {
                        collect(terminal, seen, result);
                    }
                }
            }
        }
        // order() is a synchronized identity lookup: resolve it once per job
        // instead of once per sort comparison.
        record Ordered(long order, SccCraftJobQueue.Job job) { }
        List<Ordered> ordered = new ArrayList<>(result.size());
        for (SccCraftJobQueue.Job job : result) ordered.add(new Ordered(order(job), job));
        ordered.sort(Comparator.comparingLong(Ordered::order));
        result.clear();
        for (Ordered entry : ordered) result.add(entry.job());
        return result;
    }

    private static void collect(SccTerminalBlockEntity terminal, Set<SccTerminalBlockEntity> seen,
                                List<SccCraftJobQueue.Job> out) {
        if (!seen.add(terminal)) return;
        for (SccCraftJobQueue.Job job : terminal.craftJobs().jobs()) {
            if (job.terminal()) continue;
            order(job);
            out.add(job);
        }
    }

    static void wallsChanged() {
        wallVersion++;
    }

    /** Every monitor of the given family on this network, in reading order. */
    public static List<SccNetworkBlockEntity> monitors(SccNetworkView view,
                                                       Class<? extends SccNetworkBlockEntity> type) {
        if (view == null || type == null) return List.of();
        Map<Class<?>, Listed> byClass;
        synchronized (LISTS) {
            byClass = LISTS.computeIfAbsent(view, ignored -> new HashMap<>());
        }

        long currentVersion = wallVersion;
        Listed listed = byClass.get(type);
        if (listed != null && listed.version() == currentVersion && stillThere(listed.monitors())) {
            return listed.monitors();
        }

        List<SccNetworkBlockEntity> found = new ArrayList<>();
        Level level = view.level();
        if (level != null) {
            // Sites of the original view are the graph positions here: the bus
            // position is repeated across nodes/devices/terminals, so dedupe.
            Set<BlockPos> positions = new LinkedHashSet<>();
            positions.addAll(view.nodes());
            positions.addAll(view.devices());
            positions.addAll(view.terminals());
            for (BlockPos pos : positions) {
                BlockEntity entity = level.getBlockEntity(pos);
                if (entity instanceof SccCableBusBlockEntity bus) {
                    for (BlockEntity part : bus.parts()) {
                        if (part instanceof SccNetworkBlockEntity monitor
                                && type.isInstance(monitor)
                                && !MonitorWalls.hiddenMember(monitor)) {
                            found.add(monitor);
                        }
                    }
                } else if (entity instanceof SccNetworkBlockEntity monitor
                        && type.isInstance(monitor)) {
                    found.add(monitor);
                }
            }
        }
        found.sort(READING_ORDER);
        listed = new Listed(currentVersion, List.copyOf(found));
        byClass.put(type, listed);
        return listed.monitors();
    }

    private static boolean stillThere(List<SccNetworkBlockEntity> monitors) {
        for (SccNetworkBlockEntity monitor : monitors) {
            if (monitor.isRemoved()) return false;
        }
        return true;
    }

    private static int alongRight(SccNetworkBlockEntity monitor) {
        BlockState state = monitor.getBlockState();
        if (!state.hasProperty(BlockStateProperties.FACING)) return 0;
        Direction right = MonitorWalls.right(state.getValue(BlockStateProperties.FACING));
        BlockPos pos = monitor.getBlockPos();
        return pos.getX() * right.getStepX() + pos.getY() * right.getStepY()
                + pos.getZ() * right.getStepZ();
    }

    private static int sideOf(SccNetworkBlockEntity monitor) {
        Direction side = monitor.sccHostSide();
        return side == null ? 0 : side.get3DDataValue();
    }

    /**
     * Jobs assigned to one monitor. A slotted monitor returns its own job;
     * the others split the unclaimed jobs in reading order.
     */
    public static List<SccCraftJobQueue.Job> assign(SccNetworkView view,
                                                    SccNetworkBlockEntity entity,
                                                    boolean forward) {
        List<SccCraftJobQueue.Job> activeJobs = jobs(view);
        int slot = entity instanceof Slotted slotted ? slotted.slot() : 0;
        if (slot > 0) {
            return slot <= activeJobs.size()
                    ? List.of(activeJobs.get(slot - 1)) : List.of();
        }

        List<SccNetworkBlockEntity> wall = monitors(view, entity.getClass());
        Set<SccCraftJobQueue.Job> claimed = Collections.newSetFromMap(new IdentityHashMap<>());
        List<SccNetworkBlockEntity> auto = new ArrayList<>();
        for (SccNetworkBlockEntity monitor : wall) {
            int monitorSlot = monitor instanceof Slotted slotted ? slotted.slot() : 0;
            if (monitorSlot > 0) {
                if (monitorSlot <= activeJobs.size()) claimed.add(activeJobs.get(monitorSlot - 1));
            } else {
                auto.add(monitor);
            }
        }

        List<SccCraftJobQueue.Job> free = new ArrayList<>();
        for (SccCraftJobQueue.Job job : activeJobs) {
            if (!claimed.contains(job)) free.add(job);
        }

        int index = auto.indexOf(entity);
        int count = auto.size();
        if (index < 0) {
            index = 0;
            count = 1;
        }

        if (forward) {
            if (index < count - 1) {
                return index < free.size() ? List.of(free.get(index)) : List.of();
            }
            return index >= free.size() ? List.of() : free.subList(index, free.size());
        }
        if (free.size() <= count) {
            return index < free.size() ? List.of(free.get(index)) : List.of();
        }
        return List.of(free.get(free.size() - count + index));
    }

    /** Text scale for a wall: half the smaller dimension, at least 1. */
    public static float scale(int width, int height) {
        return Math.max(1.0F, Math.min(width, height) / 2.0F);
    }

    public static int rows(int width, int height) {
        float scale = scale(width, height);
        return Math.max(1, (int) ((64 * height / scale - 16.0F) / 16.0F));
    }

    public static int columns(int width, int height) {
        float scale = scale(width, height);
        return Math.max(1, (int) ((64 * width / scale - 16.0F) / 128.0F));
    }

    public static int capacity(int width, int height) {
        return Math.min(64, rows(width, height) * columns(width, height));
    }

    private record Listed(long version, List<SccNetworkBlockEntity> monitors) { }

    /** A monitor that can pin itself to one job slot (0 = automatic). */
    public interface Slotted {
        int slot();

        void setSlot(int slot);
    }
}
