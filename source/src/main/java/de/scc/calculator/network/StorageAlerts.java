package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.SccServerConfig;
import de.scc.calculator.registry.SccNetworkBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Port of the 1.7.1 {@code StorageAlerts}: warns players who can reach a terminal
 * when a network's item or fluid storage crosses {@code storageWarnPercent} and
 * again when it fills up. State is per network and re-arms only after the fill
 * drops {@value #REARM} below the threshold, so a network parked at the limit
 * does not spam notices.
 *
 * <p>Port adaptations, all forced by the Fabric tree:</p>
 * <ul>
 *   <li>{@code NetworkView.shareKey()} does not exist in {@link SccNetworkView},
 *       so {@link #shareKey(SccNetworkView)} derives the same stable key from the
 *       lowest dimension+position of the view's nodes (identity fallback for an
 *       empty view, exactly like the original).</li>
 *   <li>{@code NetworkView.terminals()} returns positions, not live terminal
 *       entities, so {@link #concerns(ServerPlayer, SccNetworkView)} resolves the
 *       antenna by position (including Cable Bus hosted parts) on demand.</li>
 *   <li>The original caller passed {@code NetworkView.Stock.slotsUsed/slotsTotal}
 *       and {@code NetworkView.fillNow()}. Those live figures are recomputed from
 *       the view by {@link #slotUsage(SccNetworkView)} and
 *       {@link #fillNow(SccNetworkView)}, mirroring {@code SccTerminalSnapshots}
 *       (whose helpers are private and cannot be reused without editing it).</li>
 *   <li>Notices go through {@link SccNotices} (Fabric {@code NoticePayload})
 *       instead of the NeoForge network channel; the terminal icon is the ported
 *       terminal block item.</li>
 * </ul>
 *
 * <p>Wiring (not done here): call {@link #check(SccTerminalBlockEntity, SccNetworkView)}
 * from {@code SccTerminalBlockEntity.serverTick}, inside the existing ten-tick
 * branch, with {@code terminal.network()} as the view.</p>
 */
public final class StorageAlerts {
    /** Reach in blocks within which a player counts as able to see a terminal. */
    private static final double NEAR = 32.0;
    /** Fill must fall this far below the threshold before a new warning arms. */
    private static final float REARM = 0.05F;
    private static final Map<String, int[]> STATE = new HashMap<>();

    private StorageAlerts() {
    }

    /**
     * Convenience entry for the terminal ticker: reads slot usage and fluid fill
     * from the view, then runs the original state machine.
     */
    public static void check(SccTerminalBlockEntity terminal, SccNetworkView view) {
        if (terminal == null || view == null) return;
        // Same gate as the six-argument check: do not sweep the storage when the
        // figures would be discarded anyway.
        SccServerConfig config = SccServerConfig.get();
        if (!config.storageWarnings || !view.online()) return;
        long[] slots = slotUsage(view);
        long[] fill = fillNow(view);
        check(terminal, view, slots[0], slots[1], fill[0], fill[1]);
    }

    /**
     * Original {@code StorageAlerts.check(TerminalBlockEntity, NetworkView, long, long, long, long)}:
     * item and fluid used/total figures come from the network aggregate.
     */
    public static void check(SccTerminalBlockEntity terminal, SccNetworkView view,
                             long itemUsed, long itemTotal, long fluidUsed, long fluidTotal) {
        Level level = terminal.getLevel();
        if (level == null || level.isClientSide() || level.getServer() == null) return;
        SccServerConfig config = SccServerConfig.get();
        if (!config.storageWarnings || !view.online()) return;
        float threshold = Math.max(0.5F, Math.min(1.0F, config.storageWarnPercent / 100.0F));
        if (STATE.size() > 4096) STATE.clear();
        int[] state = STATE.computeIfAbsent(shareKey(view), key -> new int[]{-1, -1});
        int item = step(state, 0, itemTotal > 0L ? (double) itemUsed / itemTotal : -1.0, threshold);
        int fluid = step(state, 1, fluidTotal > 0L ? (double) fluidUsed / fluidTotal : -1.0, threshold);
        if (item > 0) tell(level.getServer(), view, terminal, "item", item, itemUsed, itemTotal);
        if (fluid > 0) tell(level.getServer(), view, terminal, "fluid", fluid, fluidUsed, fluidTotal);
    }

    /**
     * Original {@code step}: a per-kind latch that reports 0 on the first sighting,
     * re-arms below {@code threshold - REARM}, and reports 1 (warn) or 2 (full)
     * only when the severity rises.
     */
    private static int step(int[] state, int index, double ratio, float threshold) {
        if (ratio < 0.0) {
            state[index] = 0;
            return 0;
        }
        int severity = ratio >= 0.999 ? 2 : (ratio >= threshold ? 1 : 0);
        if (state[index] < 0) {
            state[index] = severity;
            return 0;
        }
        if (ratio < threshold - REARM) {
            state[index] = 0;
            return 0;
        }
        if (severity > state[index]) {
            state[index] = severity;
            return severity;
        }
        return 0;
    }

    /** Original {@code tell}: one notice per reachable player with TAKE rights, plus a log line. */
    private static void tell(MinecraftServer server, SccNetworkView view, SccTerminalBlockEntity terminal,
                             String kind, int severity, long used, long total) {
        int percent = (int) Math.min(100.0, Math.floor(used * 100.0 / Math.max(1L, total)));
        MutableComponent message = Component.translatable(
                "scc.msg.storage." + kind + (severity >= 2 ? ".full" : ".warn"), percent);
        ItemLike iconSource = "fluid".equals(kind) ? Items.WATER_BUCKET : (ItemLike) SccNetworkBlocks.TERMINAL.get();
        ItemStack icon = new ItemStack(iconSource);
        int sent = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (concerns(player, view) && SccSecurity.may(player, view, SccSecurity.Right.TAKE)) {
                SccNotices.say(player, icon, message, false);
                sent++;
            }
        }
        SccLog.info("storage", kind + " storage of network " + shareKey(view) + " at " + percent
                + " % (" + used + "/" + total + ") - " + (severity >= 2 ? "full" : "warning")
                + " sent to " + sent + " player(s) (terminal " + terminal.getBlockPos().toShortString() + ")");
    }

    /**
     * Original {@code concerns}: a player cares when a terminal of this network is
     * within 32 blocks in the same level, or when a wireless terminal is linked to
     * an antenna on this network (any dimension, subject to the antenna's own gate).
     */
    private static boolean concerns(ServerPlayer player, SccNetworkView view) {
        Level networkLevel = view.level();
        for (BlockPos pos : view.terminals()) {
            if (networkLevel != null && networkLevel == player.level()
                    && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)
                    <= NEAR * NEAR) {
                return true;
            }
        }
        for (BlockPos pos : view.terminals()) {
            for (BlockEntity part : partsAt(networkLevel, pos)) {
                if (!(part instanceof SccNetworkAntennaBlockEntity antenna) || antenna.getLevel() == null) continue;
                BlockPos antennaPos = antenna.getBlockPos();
                ResourceKey<Level> dimension = antenna.getLevel().dimension();
                ItemStack linked = WirelessAccess.find(player, stack
                        -> antennaPos.equals(WirelessAccess.linkedPos(stack))
                        && dimension.equals(WirelessAccess.linkedDim(stack)));
                if (!linked.isEmpty()) return true;
            }
        }
        return false;
    }

    /** The block entity at a position plus any parts hosted by a Cable Bus there. */
    private static List<BlockEntity> partsAt(Level level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return List.of();
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) return List.of();
        if (!(entity instanceof SccCableBusBlockEntity bus)) return List.of(entity);
        List<BlockEntity> parts = new ArrayList<>(bus.parts().size() + 1);
        parts.add(entity);
        parts.addAll(bus.parts());
        return parts;
    }

    /**
     * Original {@code NetworkView.shareKey()}: the lowest {@code dimension@posLong}
     * over the network's nodes, cached per view there and recomputed here (the
     * key is deterministic, so the alert latch survives view rebuilds).
     */
    private static String shareKey(SccNetworkView view) {
        Level level = view.level();
        String key = null;
        for (BlockPos pos : view.nodes()) {
            String candidate = (level == null ? "-" : level.dimension().toString()) + "@" + pos.asLong();
            if (key == null || candidate.compareTo(key) < 0) key = candidate;
        }
        return key == null ? "net@" + System.identityHashCode(view) : key;
    }

    /**
     * Original {@code NetworkView.slotUsage()}: one unlimited store makes the whole
     * slot count unmeasurable and reports {@code 0/0}.
     */
    private static long[] slotUsage(SccNetworkView network) {
        long used = 0L;
        long total = 0L;
        for (SccStorageBlockEntity storage : network.storages()) {
            if (storage.unlimitedStore()) return new long[]{0L, 0L};
            long[] slots = storage.slotUsage();
            if (slots.length >= 2) {
                used = saturatedAdd(used, slots[0]);
                total = saturatedAdd(total, slots[1]);
            }
        }
        return new long[]{used, total};
    }

    /**
     * Original {@code NetworkView.sccFill()}: fluid and energy usage of the SCC
     * storages. A total of 0 means unmeasurable, exactly like the original
     * {@code -1} fill sentinel. Only the fluid pair is consumed by the alerts.
     */
    private static long[] fillNow(SccNetworkView network) {
        long fluidUsed = 0L;
        long fluidTotal = 0L;
        long energyUsed = 0L;
        long energyTotal = 0L;
        boolean fluidUnknown = false;
        boolean energyUnknown = false;
        for (SccStorageBlockEntity storage : network.storages()) {
            if (storage.kind() == SccStorageBlock.Kind.FLUID) {
                if (storage.fillTotal() <= 0L) fluidUnknown = true;
                fluidUsed = saturatedAdd(fluidUsed, storage.fillUsed());
                fluidTotal = saturatedAdd(fluidTotal, storage.fillTotal());
            } else if (storage.kind() == SccStorageBlock.Kind.ENERGY) {
                if (storage.fillTotal() <= 0L) energyUnknown = true;
                energyUsed = saturatedAdd(energyUsed, storage.fillUsed());
                energyTotal = saturatedAdd(energyTotal, storage.fillTotal());
            }
        }
        return new long[]{fluidUsed, fluidUnknown ? 0L : fluidTotal,
                energyUsed, energyUnknown ? 0L : energyTotal};
    }

    private static long saturatedAdd(long left, long right) {
        long sum = left + right;
        return sum < 0L ? Long.MAX_VALUE : sum;
    }
}
