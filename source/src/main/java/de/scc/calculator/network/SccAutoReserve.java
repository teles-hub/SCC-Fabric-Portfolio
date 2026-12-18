package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Server-thread top-up ticker for terminal order lists saved as reserves.
 *
 * <p>A reserve is an ordinary persisted order list with {@code topUp} set. This
 * ticker only inspects already-loaded terminals and never forces chunks. It
 * plans at most one reserve per pass, reusing the same bounded planner, job
 * queue, escrow and scheduler as a manual craft request. Stock is checked
 * before planning, so a full reserve does not enqueue anything.</p>
 *
 * <p>Recipe discovery is advanced with a fixed budget per tick, so a large
 * recipe book is scanned across many ticks instead of blocking one. Sessions
 * are keyed weakly by terminal and keep no level or block entity alive.</p>
 */
public final class SccAutoReserve {
    private static final long INTERVAL = 100L;
    private static final int RECIPE_BUDGET = 128;
    private static final Map<ServerLevel, Map<BlockPos, Integer>> CURSORS = new WeakHashMap<>();
    private static final Map<SccTerminalBlockEntity, SccServerRecipePlanner.ReservePlan> PLANS =
            new WeakHashMap<>();
    private static long lastAdvanceTick = Long.MIN_VALUE;

    private SccAutoReserve() {
    }

    public static void tick(ServerLevel level, BlockPos terminalPos, SccTerminalBlockEntity terminal) {
        if (level == null || terminalPos == null || terminal == null
                || !level.getServer().isSameThread()
                || terminal.isRemoved() || !level.hasChunkAt(terminalPos)) return;

        SccServerRecipePlanner.ReservePlan pending = pending(terminal);
        // Idle ticks have nothing to do; fetching the view here only warmed the
        // ten-tick cache and triggered scans. A pending plan still needs the
        // online view before it advances, so it keeps the fetch below.
        if (pending == null && level.getGameTime() % INTERVAL != 0L) return;
        if (pending != null && level.getGameTime() == lastAdvanceTick) return;

        SccNetworkView view = SccNetworkCache.view(level, terminalPos);
        if (view == null || view.truncated() || !view.online()
                || !view.terminals().contains(terminalPos)) return;

        if (pending != null) {
            // At most one bounded slice per server tick, even with many terminals.
            lastAdvanceTick = level.getGameTime();
            SccServerRecipePlanner.BatchOutcome outcome =
                    SccServerRecipePlanner.advanceReserve(level, pending, RECIPE_BUDGET);
            if (outcome != null) {
                finish(terminal);
                if (outcome.created() > 0) terminal.setChanged();
            }
            return;
        }

        List<OrderBook.OrderList> reserves = terminal.orderBook().lists().stream()
                .filter(OrderBook.OrderList::topUp)
                .filter(order -> !order.lines().isEmpty())
                .toList();
        if (reserves.isEmpty()) return;

        Map<BlockPos, Integer> byPos = CURSORS.computeIfAbsent(level, ignored -> new HashMap<>());
        int cursor = byPos.getOrDefault(terminalPos, 0);
        OrderBook.OrderList reserve = reserves.get(cursor % reserves.size());
        byPos.put(terminalPos, cursor + 1);
        if (reserve.lines().size() > SccServerRecipePlanner.MAX_ORDER_LIST_TARGETS) return;

        SccServerRecipePlanner.ReservePlan started = SccServerRecipePlanner.planReserve(
                level, terminalPos, reserve, ownerOf(reserve, level, terminalPos), RECIPE_BUDGET);
        if (started != null) put(terminal, started);
    }

    private static synchronized SccServerRecipePlanner.ReservePlan pending(SccTerminalBlockEntity terminal) {
        return PLANS.get(terminal);
    }

    private static synchronized void put(SccTerminalBlockEntity terminal,
                                         SccServerRecipePlanner.ReservePlan plan) {
        PLANS.put(terminal, plan);
    }

    private static synchronized void finish(SccTerminalBlockEntity terminal) {
        PLANS.remove(terminal);
    }

    /** Uses the saving player when known, otherwise a stable terminal-derived owner. */
    private static UUID ownerOf(OrderBook.OrderList reserve, ServerLevel level, BlockPos terminalPos) {
        try {
            return UUID.fromString(reserve.owner());
        } catch (IllegalArgumentException ignored) {
            String seed = "scc-reserve:" + level.dimension().location() + ":" + terminalPos.asLong();
            return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
        }
    }
}
