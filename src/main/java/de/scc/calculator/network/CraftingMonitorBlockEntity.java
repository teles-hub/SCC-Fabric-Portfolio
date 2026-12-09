package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Crafting monitor: lists the network's active craft jobs, one per line, and
 * prints the full report to chat on use.
 */
public final class CraftingMonitorBlockEntity extends SccNetworkBlockEntity
        implements MonitorLook, MonitorSlots.Slotted, MonitorWalls.Shared {
    private static final int SAMPLE = 20;
    public static final int MAX_LINES = 6;

    private String lines = "";
    private int cooldown;
    private int slot;
    private boolean display3d;
    private final MonitorWalls.WallSync wallSync = new MonitorWalls.WallSync();

    public CraftingMonitorBlockEntity(BlockPos pos, BlockState state) {
        super(MonitorBlocks.CRAFTING_MONITOR_BE.get(), pos, state);
    }

    public String lines() { return lines; }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  CraftingMonitorBlockEntity monitor) {
        MonitorBlocks.wallTick(monitor);
        if (monitor.cooldown > 0) {
            monitor.cooldown--;
            return;
        }
        monitor.cooldown = SAMPLE;
        try {
            monitor.sample();
        } catch (Throwable failure) {
            SccLog.caught("monitor", "job list could not be built", failure);
        }
    }

    private void sample() {
        MonitorWalls.Wall wall = MonitorWalls.of(this);
        if (wall != null && !wall.isMaster(worldPosition)) {
            if (!lines.isEmpty()) {
                lines = "";
                setChanged();
                sync();
            }
            return;
        }
        SccNetworkView view = MonitorBlocks.network(this);
        List<SccCraftJobQueue.Job> assigned = new ArrayList<>(MonitorSlots.assign(view, this, true));
        if (assigned.size() > 1) {
            assigned.sort((left, right) -> Long.compare(
                    MonitorSlots.order(right), MonitorSlots.order(left)));
        }
        int capacity = wall == null ? MAX_LINES : MonitorSlots.capacity(wall.width(), wall.height());
        StringBuilder text = new StringBuilder();
        int index = 0;
        for (SccCraftJobQueue.Job job : assigned) {
            if (index >= capacity) break;
            if (index > 0) text.append('\n');
            String status = job.status() == null || job.status().isBlank() ? "start" : job.status();
            text.append(job.targetKey())
                    .append('\t').append(job.amount())
                    .append('\t').append(job.completedSteps() + 1)
                    .append('\t').append(job.stepCount())
                    .append('\t').append(status)
                    .append('\t').append(job.completedSteps());
            index++;
        }
        String next = text.toString();
        if (!next.equals(lines)) {
            lines = next;
            setChanged();
            sync();
        }
    }

    /** Textual report of every active job, printed to chat and the server log. */
    public void report(Player player) {
        List<String> report = new ArrayList<>();
        report.add("H\t" + Component.translatable("scc.gui.craftmon.title").getString());
        int shown = 0;
        for (SccCraftJobQueue.Job job : MonitorSlots.jobs(MonitorBlocks.network(this))) {
            shown++;
            StackKey key = StackKey.decode(job.targetKey());
            String name = key == null ? job.targetKey() : key.display().getHoverName().getString();
            report.add("I\t" + job.targetKey() + "\t" + Component.translatable("scc.craftmon.line",
                    job.amount(), name, job.completedSteps() + 1, job.stepCount(),
                    Component.translatable("scc.msg.job.reason." + reasonKey(job.status()))).getString());
        }
        if (shown == 0) report.add("M\t" + Component.translatable("scc.craftmon.none").getString());
        for (String line : report) SccLog.info("request", "  " + line.replace('\t', ' '));
        player.displayClientMessage(Component.literal(String.join("\n", report)), false);
    }

    private static String reasonKey(String status) {
        if (status == null) return "start";
        return switch (status) {
            case "running" -> "crafting";
            case "waiting_machine" -> "locked";
            case "waiting_materials" -> "missing";
            case "completed" -> "done";
            case "cancelled" -> "cancelled";
            case "failed" -> "stalled";
            default -> "start";
        };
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
        if (!lines.isEmpty()) tag.putString("jobs", lines);
        if (display3d) tag.putBoolean("display3d", true);
        if (slot > 0) tag.putInt("slot", slot);
        wallSync.save(tag);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        lines = tag.getString("jobs");
        display3d = tag.getBoolean("display3d");
        slot = tag.getInt("slot");
        wallSync.load(tag);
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
}
