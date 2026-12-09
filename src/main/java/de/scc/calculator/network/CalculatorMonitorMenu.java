package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Menu for the calculator monitor. It carries the monitor position plus the
 * server-built report snapshot through {@link SccHostedNetworkPart.MenuData}
 * (16-bit vanilla data slots), so the screen never resolves the BlockEntity on
 * the client.
 */
public final class CalculatorMonitorMenu extends AbstractContainerMenu {
    /** Report text is packed two ASCII chars per slot; longer reports are cut at a line. */
    private static final int DATA_PRESENT = 0;
    private static final int DATA_REPORT = 1;
    private static final int REPORT_SLOTS = 384;
    private static final int DATA_COUNT = DATA_REPORT + REPORT_SLOTS;

    private final BlockPos pos;
    private final Player player;
    private final SccHostedNetworkPart.MenuData data;

    public CalculatorMonitorMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(MonitorBlocks.CALCULATOR_MONITOR_MENU.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        this.data = new SccHostedNetworkPart.MenuData(DATA_COUNT, this::addDataSlot);
    }

    public BlockPos pos() { return pos; }

    // ---- Client view: snapshot published by the server menu -----------------

    public boolean hasMonitor() { return data.flag(DATA_PRESENT); }

    public String report() { return data.text(DATA_REPORT, REPORT_SLOTS); }

    @Override public void broadcastChanges() {
        if (player != null && player.level() != null && !player.level().isClientSide) publishData();
        super.broadcastChanges();
    }

    private void publishData() {
        CalculatorMonitorBlockEntity monitor = monitor(player);
        if (monitor != null) {
            BlockEntity master = MonitorWalls.master(monitor);
            if (master instanceof CalculatorMonitorBlockEntity resolved) monitor = resolved;
        }
        data.flag(DATA_PRESENT, monitor != null);
        data.text(DATA_REPORT, REPORT_SLOTS, monitor == null ? "" : bounded(monitor.report()));
    }

    private static String bounded(String report) {
        int max = REPORT_SLOTS * 2;
        if (report == null) return "";
        if (report.length() <= max) return report;
        int cut = report.lastIndexOf('\n', max);
        return report.substring(0, cut <= 0 ? max : cut);
    }

    /** Resolves the monitor at the menu position, preferring the last opened bus face. */
    @Nullable
    public CalculatorMonitorBlockEntity monitor(Player player) {
        var entity = player.level().getBlockEntity(pos);
        if (entity instanceof CalculatorMonitorBlockEntity monitor) return monitor;
        if (entity instanceof SccCableBusBlockEntity bus) {
            if (bus.part(bus.lastMenuSide()) instanceof CalculatorMonitorBlockEntity monitor) {
                return monitor;
            }
            for (var part : bus.parts()) {
                if (part instanceof CalculatorMonitorBlockEntity monitor) return monitor;
            }
        }
        return null;
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override public boolean stillValid(Player player) {
        if (monitor(player) == null) return false;
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }
}
