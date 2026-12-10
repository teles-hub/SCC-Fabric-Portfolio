package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.RecentOrdersPayload;
import de.scc.calculator.platform.PlatformNetwork;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player recent-order list, ported from SCC 1.6.5 {@code RecentOrders}.
 *
 * <p>The ten-row cap, the 1024-character key cap, the 200-tick wish merge and
 * the on-disk format are unchanged. NeoForge's {@code ServerStoppedEvent}
 * becomes Fabric's {@code SERVER_STOPPED}; packet sends go through
 * {@link PlatformNetwork}.</p>
 */
public final class RecentOrders extends SavedData {
    private static final String NAME = "scc_recent_orders";
    public static final int MAX = 10;
    private static final int MAX_KEY_CHARS = 1024;
    private final Map<UUID, List<Line>> lists = new HashMap<>();
    @Nullable
    private static RecentOrders cached;
    private static final Map<UUID, Line> WISH = new HashMap<>();
    private static final Map<UUID, Long> WISH_AT = new HashMap<>();

    static {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> cached = null);
    }

    private RecentOrders() {
    }

    private static SavedData.Factory<RecentOrders> factory() {
        return new SavedData.Factory<>(RecentOrders::new, RecentOrders::load, DataFixTypes.LEVEL);
    }

    private static RecentOrders get(MinecraftServer server) {
        RecentOrders instance = cached;
        if (instance == null) {
            instance = server.overworld().getDataStorage().computeIfAbsent(factory(), NAME);
            cached = instance;
        }
        return instance;
    }

    public static void wish(ServerPlayer player, String key, long amount) {
        if (key != null && key.length() <= MAX_KEY_CHARS && amount > 0L) {
            WISH.put(player.getUUID(), new Line(key, amount));
            WISH_AT.put(player.getUUID(), player.serverLevel().getGameTime());
        }
    }

    public static void record(@Nullable ServerPlayer player, @Nullable StackKey key, long amount) {
        if (player == null || key == null || amount <= 0L || player.getServer() == null) return;
        String encoded = key.encode();
        if (encoded == null || encoded.isEmpty() || encoded.length() > MAX_KEY_CHARS) return;

        Line wish = WISH.remove(player.getUUID());
        Long wishAt = WISH_AT.remove(player.getUUID());
        if (wish != null && wishAt != null && wish.key().equals(encoded) && wish.amount() <= amount
                && player.serverLevel().getGameTime() - wishAt < 200L) {
            amount = wish.amount();
        }

        RecentOrders data = get(player.getServer());
        List<Line> rows = data.lists.computeIfAbsent(player.getUUID(), id -> new ArrayList<>());
        rows.removeIf(line -> line.key().equals(encoded));
        rows.add(0, new Line(encoded, amount));
        while (rows.size() > MAX) {
            rows.remove(rows.size() - 1);
        }
        data.setDirty();
        send(player);
    }

    public static void forget(ServerPlayer player, String key) {
        if (player.getServer() == null) return;
        RecentOrders data = get(player.getServer());
        List<Line> rows = data.lists.get(player.getUUID());
        if (rows != null && rows.removeIf(line -> line.key().equals(key))) {
            data.setDirty();
        }
        send(player);
    }

    public static void send(ServerPlayer player) {
        if (player.getServer() == null) return;
        List<Line> rows = get(player.getServer()).lists.getOrDefault(player.getUUID(), List.of());
        List<String> keys = new ArrayList<>(rows.size());
        List<Long> amounts = new ArrayList<>(rows.size());
        for (Line line : rows) {
            keys.add(line.key());
            amounts.add(line.amount());
        }
        PlatformNetwork.sendToPlayer(player,
                new RecentOrdersPayload(RecentOrdersPayload.OP_LIST, keys, amounts));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag players = new ListTag();
        for (Map.Entry<UUID, List<Line>> entry : lists.entrySet()) {
            if (entry.getValue().isEmpty()) continue;
            CompoundTag encoded = new CompoundTag();
            encoded.putUUID("who", entry.getKey());
            ListTag rows = new ListTag();
            for (Line line : entry.getValue()) {
                CompoundTag row = new CompoundTag();
                row.putString("k", line.key());
                row.putLong("n", line.amount());
                rows.add(row);
            }
            encoded.put("rows", rows);
            players.add(encoded);
        }
        tag.put("players", players);
        return tag;
    }

    private static RecentOrders load(CompoundTag tag, HolderLookup.Provider registries) {
        RecentOrders data = new RecentOrders();
        ListTag players = tag.getList("players", 10);
        for (int index = 0; index < players.size(); index++) {
            CompoundTag encoded = players.getCompound(index);
            if (!encoded.hasUUID("who")) continue;
            ArrayList<Line> rows = new ArrayList<>();
            ListTag encodedRows = encoded.getList("rows", 10);
            for (int row = 0; row < encodedRows.size() && rows.size() < MAX; row++) {
                CompoundTag encodedRow = encodedRows.getCompound(row);
                String key = encodedRow.getString("k");
                if (!key.isEmpty()) {
                    rows.add(new Line(key, Math.max(1L, encodedRow.getLong("n"))));
                }
            }
            data.lists.put(encoded.getUUID("who"), rows);
        }
        return data;
    }

    public record Line(String key, long amount) {
    }
}
