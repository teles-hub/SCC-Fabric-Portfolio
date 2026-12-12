package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.anim.Flash;
import de.scc.calculator.anim.Glide;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Calculator monitor: samples every calculator on the network into a textual
 * report and shows the craft job assigned to this wall member.
 */
public final class CalculatorMonitorBlockEntity extends SccNetworkBlockEntity
        implements MonitorLook, MonitorSlots.Slotted, MonitorWalls.Shared {
    private static final int SAMPLE = 20;
    private static final int WINDOW = 60;
    private static final int REPORT_EVERY = 5;

    private final Map<Object, Load> loads = new HashMap<>();
    private int cooldown;
    private int sinceReport;
    private String report = "";
    private String jobItem = "";
    private long jobTotal;
    private long jobDone;
    private long jobLeft;
    private int jobStep;
    private int jobSteps;
    private String jobStatus = "";
    @Nullable private SccNetworkView listedFor;
    private List<BlockEntity> listed = List.of();
    private int slot;
    private boolean display3d;
    private final MonitorWalls.WallSync wallSync = new MonitorWalls.WallSync();
    // Face animation state kept on the entity like the original. Glide/Flash
    // only use net.minecraft.Util, so they stay safe on a dedicated server.
    public final Glide shownProgress = new Glide();
    public final Flash doneFlash = new Flash();
    public String shownJob = "";

    public CalculatorMonitorBlockEntity(BlockPos pos, BlockState state) {
        super(MonitorBlocks.CALCULATOR_MONITOR_BE.get(), pos, state);
    }

    public String report() { return report; }
    public String jobItem() { return jobItem; }
    public long jobTotal() { return jobTotal; }
    public long jobDone() { return jobDone; }
    public long jobLeft() { return jobLeft; }
    public int jobStep() { return jobStep; }
    public int jobSteps() { return jobSteps; }
    public String jobStatus() { return jobStatus; }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  CalculatorMonitorBlockEntity monitor) {
        MonitorBlocks.wallTick(monitor);
        if (monitor.cooldown > 0) {
            monitor.cooldown--;
            return;
        }
        monitor.cooldown = SAMPLE;
        try {
            monitor.sample();
        } catch (Throwable failure) {
            SccLog.caught("monitor", "report could not be built", failure);
        }
    }

    private boolean sampleJob(SccNetworkView view) {
        SccCraftJobQueue.Job job = null;
        if (!MonitorWalls.hiddenMember(this)) {
            List<SccCraftJobQueue.Job> assigned = MonitorSlots.assign(view, this, false);
            if (!assigned.isEmpty()) job = assigned.get(0);
        }
        String item = "";
        long total = 0L;
        long done = 0L;
        long left = 0L;
        int step = 0;
        int steps = 0;
        String status = "";
        if (job != null) {
            item = job.targetKey();
            total = job.amount();
            done = job.completedSteps();
            left = Math.max(0L, job.stepCount() - job.completedSteps());
            step = job.completedSteps() + 1;
            steps = job.stepCount();
            status = job.status() == null ? "" : job.status();
        }
        boolean changed = !item.equals(jobItem) || total != jobTotal || done != jobDone
                || left != jobLeft || step != jobStep || steps != jobSteps
                || !status.equals(jobStatus);
        jobItem = item;
        jobTotal = total;
        jobDone = done;
        jobLeft = left;
        jobStep = step;
        jobSteps = steps;
        jobStatus = status;
        return changed;
    }

    private void sample() {
        if (level == null) return;
        SccNetworkView view = MonitorBlocks.network(this);
        boolean jobChanged = sampleJob(view);
        List<String> lines = new ArrayList<>();
        Set<Object> seen = new HashSet<>();

        for (BlockEntity calculator : calculators(view)) {
            int side = calculator instanceof SccNetworkBlockEntity network
                    && network.sccHostSide() != null
                    ? network.sccHostSide().get3DDataValue() : 0;
            Object id = calculator.getBlockPos().asLong() + "#" + side;
            seen.add(id);
            if (calculator instanceof ProcessingCalculatorBlockEntity processing) {
                boolean busy = processing.stillWorking() || active(processing);
                Load load = note(id, busy);
                String status = !processing.hasMachine() ? "nomachine" : statusOf(busy, load);
                lines.add(line(processing, status, load, 0, 0, processing.machineName()));
            } else if (calculator instanceof SccCalculationCrafterBlockEntity crafter) {
                boolean busy = active(crafter);
                Load load = note(id, busy);
                lines.add(line(crafter, statusOf(busy, load), load, 0, crafter.capacity(), ""));
            } else {
                boolean busy = active(calculator);
                Load load = note(id, busy);
                lines.add(line(calculator, statusOf(busy, load), load, 0, 0, ""));
            }
        }

        if (view.level() != null) {
            for (SccStorageConnectorBlockEntity connector : view.connectors()) {
                long voided = connector.voidedItems();
                if (voided <= 0L) continue;
                BlockPos pos = connector.getBlockPos();
                String target = BuiltInRegistries.BLOCK
                        .getKey(view.level().getBlockState(connector.storagePos()).getBlock())
                        .toString();
                lines.add("!void|" + target + "|" + voided + "|"
                        + pos.getX() + "," + pos.getY() + "," + pos.getZ());
            }
        }

        loads.keySet().retainAll(seen);
        String next = String.join("\n", lines);
        sinceReport++;
        boolean changed = !next.equals(report)
                && (sinceReport >= REPORT_EVERY || report.isEmpty());
        if (changed) {
            report = next;
            sinceReport = 0;
        }
        if (changed || jobChanged) sync();
    }

    private List<BlockEntity> calculators(SccNetworkView view) {
        if (view == listedFor && stillThere(listed)) return listed;
        listedFor = view;
        listed = MonitorBlocks.parts(view, CalculatorMonitorBlockEntity::isCalculator);
        return listed;
    }

    private static boolean stillThere(List<BlockEntity> entities) {
        for (BlockEntity entity : entities) {
            if (entity.isRemoved()) return false;
        }
        return true;
    }

    private static boolean isCalculator(BlockEntity entity) {
        return entity instanceof ProcessingCalculatorBlockEntity
                || entity instanceof TransferCalculatorBlockEntity
                || entity instanceof BreakingCalculatorBlockEntity
                || entity instanceof SccCalculationCrafterBlockEntity;
    }

    private static String statusOf(boolean busy, Load load) {
        if (busy) return "busy";
        return load.idleSince > WINDOW ? "cold" : "idle";
    }

    private Load note(Object id, boolean busy) {
        Load load = loads.computeIfAbsent(id, ignored -> new Load());
        if (load.seen >= WINDOW) {
            load.busy -= Math.round((float) load.busy / load.seen);
            load.seen--;
        }
        load.seen++;
        if (busy) {
            load.busy++;
            load.idleSince = 0;
        } else {
            load.idleSince++;
        }
        return load;
    }

    private static boolean active(BlockEntity entity) {
        BlockState state = entity.getBlockState();
        for (var property : state.getProperties()) {
            if (property instanceof BooleanProperty flag && "active".equals(flag.getName())) {
                return state.getValue(flag);
            }
        }
        return false;
    }

    private static String line(BlockEntity entity, String status, Load load,
                               int busySlots, int capacity, String machine) {
        int percent = load.seen <= 0 ? 0 : Math.round(load.busy * 100.0F / load.seen);
        BlockPos pos = entity.getBlockPos();
        String tier = entity instanceof NetworkNode node ? node.tier().id() : SccTier.BASIC.id();
        return BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock())
                + "|" + tier + "|" + status + "|" + percent + "|" + busySlots + "|" + capacity
                + "|" + (machine == null ? "" : machine)
                + "|" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    @Override public int slot() { return slot; }

    @Override public void setSlot(int value) {
        slot = Math.max(0, Math.min(MonitorSlots.MAX_SLOT, value));
        cooldown = 0;
        setChanged();
        sync();
    }

    @Override public boolean display3d() { return display3d; }

    @Override public void setDisplay3d(boolean value) {
        display3d = value;
        setChanged();
        sync();
    }

    @Override public MonitorWalls.WallSync wallSync() { return wallSync; }

    @Override public CompoundTag wallSettings() {
        CompoundTag tag = new CompoundTag();
        if (display3d) tag.putBoolean("display3d", true);
        if (slot > 0) tag.putInt("slot", slot);
        return tag;
    }

    @Override public void applyWallSettings(CompoundTag tag) {
        if (slot != tag.getInt("slot")) setSlot(tag.getInt("slot"));
        if (display3d != tag.getBoolean("display3d")) setDisplay3d(tag.getBoolean("display3d"));
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!report.isEmpty()) tag.putString("report", report);
        if (display3d) tag.putBoolean("display3d", true);
        if (slot > 0) tag.putInt("slot", slot);
        wallSync.save(tag);
        if (!jobItem.isEmpty()) {
            tag.putString("jobItem", jobItem);
            tag.putLong("jobTotal", jobTotal);
            tag.putLong("jobDone", jobDone);
            tag.putLong("jobLeft", jobLeft);
            tag.putInt("jobStep", jobStep);
            tag.putInt("jobSteps", jobSteps);
            tag.putString("jobStatus", jobStatus);
        }
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        report = tag.getString("report");
        display3d = tag.getBoolean("display3d");
        slot = tag.getInt("slot");
        wallSync.load(tag);
        jobItem = tag.getString("jobItem");
        jobTotal = tag.getLong("jobTotal");
        jobDone = tag.getLong("jobDone");
        jobLeft = tag.getLong("jobLeft");
        jobStep = tag.getInt("jobStep");
        jobSteps = tag.getInt("jobSteps");
        jobStatus = tag.getString("jobStatus");
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override public void setRemoved() {
        MonitorBlocks.wallRemoved(this);
        super.setRemoved();
    }

    private static final class Load {
        int seen;
        int busy;
        int idleSince;
    }
}
