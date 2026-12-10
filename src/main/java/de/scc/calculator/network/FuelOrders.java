package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * Row ids and pending-order bookkeeping for terminal-driven orders.
 *
 * <p>Ported from the original SCC 1.6.5 {@code FuelOrders}. The row arithmetic
 * and the short-lived {@link Pending}/{@link Open} ledger are unchanged. The
 * original {@code request} sent a {@code PlanRequestPayload} to a player's
 * client planner; this port has no client planner, so the request follows the
 * port's own order path instead: it stores a top-up list in the terminal's
 * {@link OrderBook} (the same path {@code ModuleSlots.order} uses) and
 * remembers who asked. {@link PlanContext} keeps the original shape; fields
 * the port cannot fill (villager trades, custom recipes, AE2 craftables) stay
 * empty strings and are documented where they are produced.</p>
 */
public final class FuelOrders {
    public static final int FUEL_ROW = -1;
    public static final int EXPORT_ROW = -2;
    public static final int JOB_ROW = -3;
    public static final int UPGRADE_ROW = -4;
    public static final int RULE_ROW = -5;
    public static final int CRADLE_ROW = -6;
    public static final int LN_ROW = -7;
    public static final int AE2_ROW = -8;
    public static final int AE2_OFFER_ROW = -9;
    public static final int MODULE_ROW = -10;
    public static final int ORDER_ROW = -11;
    public static final int SLOT_ROW = -12;
    public static final int LOGIC_ROW = -13;
    private static final Map<Pending, Open> OPEN = new ConcurrentHashMap<>();
    private static final long TTL = 60000L;

    public static int logicRow(int index) {
        return -13 - 100 * (Math.max(0, index) + 1);
    }

    private FuelOrders() {
    }

    public static int withSide(int row, int side) {
        return side >= 0 && row < 0 ? row - 100 * (side + 1) : row;
    }

    public static int sideOf(int row) {
        return row <= -100 ? -row / 100 - 1 : -1;
    }

    public static int rowOf(int row) {
        return row <= -100 ? -(-row % 100) : row;
    }

    public static boolean request(ProcessingCalculatorBlockEntity calculator, StackKey key, int amount) {
        return calculator != null
                && request(calculator.getLevel(), calculator.getBlockPos(), calculator.network(), key, amount, FUEL_ROW);
    }

    public static boolean request(@Nullable Level level, BlockPos pos, SccNetworkView network,
                                  StackKey key, int amount, int row) {
        return request(level, pos, network, key, amount, row, null);
    }

    /**
     * Remembers the order and queues its top-up list on the nearest terminal.
     * Returns false when there is no terminal, no player or no room for the list.
     */
    public static boolean request(@Nullable Level level, BlockPos pos, SccNetworkView network,
                                  StackKey key, int amount, int row, @Nullable ServerPlayer player) {
        if (pos == null || network == null || key == null || amount <= 0) {
            return false;
        }
        Level source = level != null ? level : network.level();
        if (!(source instanceof ServerLevel serverLevel)) {
            return false;
        }
        SccTerminalBlockEntity terminal = terminalNear(network, serverLevel);
        if (terminal == null) {
            return false;
        }
        if (player == null) {
            player = pickPlanner(serverLevel.getServer());
        }
        if (player == null) {
            return false;
        }

        remember(player, serverLevel.dimension(), pos, row);
        String name = key.display().getHoverName().getString();
        if (name.length() > OrderBook.MAX_NAME) {
            name = name.substring(0, OrderBook.MAX_NAME);
        }
        long capped = Math.min(amount, OrderBook.MAX_AMOUNT);
        String id = terminal.orderBook().put("", name, true,
                List.of(new OrderBook.Line(key.encode(), capped)), player.getUUID().toString());
        if (id == null) {
            return false;
        }
        terminal.setChanged();
        return true;
    }

    public static void forgetAll() {
        OPEN.clear();
        ModuleSlots.forgetAll();
    }

    private static void remember(ServerPlayer player, @Nullable ResourceKey<Level> dimension,
                                 BlockPos pos, int row) {
        long now = System.currentTimeMillis();
        OPEN.entrySet().removeIf(entry -> now - entry.getValue().asked() > TTL);
        Pending pending = new Pending(player.getUUID(),
                (dimension != null ? dimension : player.level().dimension()).location().toString(),
                pos.immutable(), row);
        OPEN.merge(pending, new Open(1, now),
                (existing, added) -> new Open(Math.min(16, existing.count() + 1), now));
    }

    public static boolean claim(ServerPlayer player, ServerLevel level, BlockPos pos, int row) {
        if (player == null || level == null || pos == null) {
            return false;
        }
        Pending pending = new Pending(player.getUUID(), level.dimension().location().toString(),
                pos.immutable(), row);
        Open open = OPEN.get(pending);
        if (open == null || System.currentTimeMillis() - open.asked() > TTL) {
            OPEN.remove(pending);
            return false;
        }
        if (open.count() <= 1) {
            OPEN.remove(pending);
        } else {
            OPEN.put(pending, new Open(open.count() - 1, open.asked()));
        }
        return true;
    }

    @Nullable
    public static ServerLevel askedIn(ServerPlayer player, BlockPos pos, int row) {
        if (player == null || pos == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        String current = player.level().dimension().location().toString();
        String found = null;
        for (Entry<Pending, Open> entry : OPEN.entrySet()) {
            Pending pending = entry.getKey();
            if (pending.player().equals(player.getUUID()) && pending.row() == row
                    && pending.pos().equals(pos) && now - entry.getValue().asked() <= TTL) {
                if (pending.dim().equals(current)) {
                    found = current;
                    break;
                }
                if (found == null) {
                    found = pending.dim();
                }
            }
        }
        if (found == null) {
            return null;
        }
        ResourceLocation dimension = ResourceLocation.tryParse(found);
        if (dimension == null || player.getServer() == null) {
            return null;
        }
        return player.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
    }

    public static void expect(ServerPlayer player, Level level, BlockPos pos, int row) {
        if (player == null || pos == null) {
            return;
        }
        remember(player, level == null ? null : level.dimension(), pos, row);
    }

    /**
     * Snapshot handed to a client planner. Stock, machines, crafter presence
     * and fluids come from the live network view. Trades, custom recipes and
     * AE2 craftables have no source in this port and stay empty.
     */
    public static PlanContext context(SccNetworkView view, @Nullable Level level) {
        if (view == null) {
            return PlanContext.NONE;
        }
        Level source = level != null ? level : view.level();
        SccTerminalBlockEntity terminal = terminalNear(view, source);
        return new PlanContext(
                terminal != null,
                encodeStock(view),
                encodeMachines(view),
                hasCrafter(source, view),
                encodeFluids(view),
                "",
                "",
                "");
    }

    @Nullable
    private static SccTerminalBlockEntity terminalNear(SccNetworkView view, @Nullable Level level) {
        if (view == null || level == null) {
            return null;
        }
        for (BlockPos pos : view.terminals()) {
            SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, pos);
            if (terminal != null) {
                return terminal;
            }
        }
        return null;
    }

    private static ServerPlayer pickPlanner(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        Iterator<ServerPlayer> players = server.getPlayerList().getPlayers().iterator();
        return players.hasNext() ? players.next() : null;
    }

    private static boolean hasCrafter(@Nullable Level level, SccNetworkView view) {
        if (level == null) {
            return false;
        }
        for (BlockPos pos : view.devices()) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity instanceof SccCalculationCrafterBlockEntity) {
                return true;
            }
            if (entity instanceof SccCableBusBlockEntity bus) {
                for (BlockEntity part : bus.parts()) {
                    if (part instanceof SccCalculationCrafterBlockEntity) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static String encodeStock(SccNetworkView view) {
        StringBuilder text = new StringBuilder(4096);
        int entries = 0;
        for (Entry<StackKey, Long> entry : view.itemContents().entrySet()) {
            long count = entry.getValue() - view.reserved(entry.getKey());
            if (count <= 0L) {
                continue;
            }
            text.append(entry.getKey().encode()).append('=').append(count).append('\n');
            if (++entries >= 4000 || text.length() >= 4000000) {
                break;
            }
        }
        return text.toString();
    }

    private static String encodeFluids(SccNetworkView view) {
        StringBuilder text = new StringBuilder(256);
        for (Entry<Fluid, Long> entry : view.fluidContents().entrySet()) {
            ResourceLocation id = BuiltInRegistries.FLUID.getKey(entry.getKey());
            if (id != null) {
                text.append(id).append('=').append(entry.getValue()).append('\n');
            }
        }
        return text.toString();
    }

    private static String encodeMachines(SccNetworkView view) {
        StringBuilder text = new StringBuilder(128);
        for (SccNetworkView.MachineEndpoint machine : view.machines()) {
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(machine.alias());
        }
        return text.toString();
    }

    private record Open(int count, long asked) {
    }

    private record Pending(UUID player, String dim, BlockPos pos, int row) {
    }

    public record PlanContext(boolean terminal, String stock, String machines, boolean hasCrafter,
                              String fluids, String trades, String custom, String ae2) {
        public static final PlanContext NONE =
                new PlanContext(false, "", "", false, "", "", "", "");
    }
}
