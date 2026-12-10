package de.scc.calculator.client;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.OrderBook;
import de.scc.calculator.network.payload.OrderBookPayload;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Client-side order-book state, ported from SCC 1.6.5 {@code OrderBookClient}.
 *
 * <p>The server payload contract is unchanged (see {@link OrderBookPayload});
 * the only platform adaptations are the Fabric send path and the port's
 * {@code OrderBook} NBT model. Clipboard and blueprint replies are kept as
 * opaque tags so an optional Create/Building Gadgets compat screen can consume
 * them when present.</p>
 */
public final class OrderBookClient {
    @Nullable
    private static BlockPos pos;
    private static List<ListView> lists = List.of();
    private static Map<StackKey, Watch> watches = Map.of();
    private static List<Watch> watchOrder = List.of();
    private static boolean noController;
    private static long receivedAt;
    private static long askedAt;
    private static int outstanding;
    private static int revision;
    private static String select = "";
    private static CompoundTag clip = new CompoundTag();
    private static CompoundTag blueprint = new CompoundTag();
    private static int ticksPerMinute = 1200;

    private OrderBookClient() {
    }

    public static void send(BlockPos pos, String op, CompoundTag data) {
        askedAt = Util.getMillis();
        outstanding++;
        PlatformNetworkClient.sendToServer(new OrderBookPayload(pos, op, data));
    }

    public static boolean settled() {
        return outstanding <= 0 || Util.getMillis() - askedAt > 3000L;
    }

    public static void refresh(BlockPos pos, boolean force) {
        long now = Util.getMillis();
        boolean moved = !pos.equals(OrderBookClient.pos);
        if (force || moved || now - askedAt >= 60000L) {
            if (moved) {
                OrderBookClient.pos = pos;
                lists = List.of();
                watches = Map.of();
                watchOrder = List.of();
                noController = false;
                revision++;
            }
            send(pos, "open", new CompoundTag());
        }
    }

    public static void accept(BlockPos pos, CompoundTag data) {
        if (outstanding > 0) outstanding--;

        OrderBookClient.pos = pos;
        receivedAt = Util.getMillis();
        noController = data.getBoolean("nocontroller");
        if (data.contains("tpm")) ticksPerMinute = Math.max(1, data.getInt("tpm"));

        ArrayList<ListView> parsed = new ArrayList<>();
        ListTag encodedLists = data.getList("lists", 10);
        for (int index = 0; index < encodedLists.size(); index++) {
            OrderBook.OrderList list = OrderBook.OrderList.read(encodedLists.getCompound(index));
            ArrayList<Line> lines = new ArrayList<>(list.lines().size());
            for (OrderBook.Line line : list.lines()) {
                StackKey key = StackKey.decode(line.key());
                if (key != null) lines.add(new Line(key, line.amount()));
            }
            parsed.add(new ListView(list.id(), list.name(), list.topUp(), List.copyOf(lines)));
        }
        lists = List.copyOf(parsed);

        if (data.contains("watch") || noController) {
            HashMap<StackKey, Watch> byKey = new HashMap<>();
            ArrayList<Watch> ordered = new ArrayList<>();
            ListTag encodedWatches = data.getList("watch", 10);
            for (int index = 0; index < encodedWatches.size(); index++) {
                Watch watch = readWatch(encodedWatches.getCompound(index));
                if (watch != null) {
                    byKey.put(watch.key(), watch);
                    ordered.add(watch);
                }
            }
            watches = byKey;
            watchOrder = List.copyOf(ordered);
        }

        if (data.contains("select")) select = data.getString("select");

        if (data.contains("clip")) {
            CompoundTag reply = data.getCompound("clip");
            if (reply.contains("bp")) blueprint = reply.getCompound("bp");
            else clip = reply;
        }
        revision++;
    }

    @Nullable
    private static Watch readWatch(CompoundTag tag) {
        StackKey key = StackKey.decode(tag.getString("k"));
        if (key == null) return null;
        return new Watch(key,
                tag.getBoolean("alarm"),
                tag.getLong("min"),
                tag.getInt("stall"),
                tag.getLong("count"),
                tag.getLongArray("fine"),
                tag.getLongArray("in"),
                tag.getLongArray("coarse"),
                tag.getLong("sinceIn"),
                tag.getBoolean("flowing"),
                tag.getBoolean("stalled"),
                tag.getBoolean("low"));
    }

    public static int revision() {
        return revision;
    }

    public static boolean known(BlockPos pos) {
        return pos.equals(OrderBookClient.pos) && receivedAt > 0L;
    }

    public static boolean noController() {
        return noController;
    }

    public static List<ListView> lists() {
        return lists;
    }

    @Nullable
    public static ListView list(String id) {
        for (ListView list : lists) {
            if (list.id().equals(id)) return list;
        }
        return null;
    }

    public static List<Watch> watches() {
        return watchOrder;
    }

    @Nullable
    public static Watch watch(@Nullable StackKey key) {
        return key == null ? null : watches.get(key);
    }

    public static int ticksPerMinute() {
        return ticksPerMinute;
    }

    public static String takeSelect() {
        String value = select;
        select = "";
        return value;
    }

    public static CompoundTag takeClip() {
        CompoundTag value = clip;
        clip = new CompoundTag();
        return value;
    }

    public static CompoundTag takeBlueprint() {
        CompoundTag value = blueprint;
        blueprint = new CompoundTag();
        return value;
    }

    public static CompoundTag encode(String id, String name, boolean topUp, List<Line> lines) {
        ArrayList<OrderBook.Line> encoded = new ArrayList<>(lines.size());
        for (Line line : lines) encoded.add(new OrderBook.Line(line.key().encode(), line.amount()));
        return new OrderBook.OrderList(id, name, topUp, encoded).write();
    }

    public record Line(StackKey key, long amount) {
    }

    public record ListView(String id, String name, boolean topUp, List<Line> lines) {
    }

    public record Watch(
            StackKey key,
            boolean alarm,
            long threshold,
            int stallMinutes,
            long count,
            long[] fine,
            long[] inflow,
            long[] coarse,
            long sinceIn,
            boolean flowing,
            boolean stalled,
            boolean low
    ) {
        public long ratePerHour() {
            long total = 0L;
            int samples = 0;
            for (long value : inflow) {
                if (value != Long.MIN_VALUE) {
                    total += value;
                    samples++;
                }
            }
            return samples == 0 ? -1L : Math.round(total * (60.0 / samples));
        }
    }
}
