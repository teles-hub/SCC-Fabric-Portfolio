package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.SccServerConfig;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.StockHistoryPayload;
import de.scc.calculator.platform.PlatformNetwork;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * World-saved fine/coarse stock history per controller, ported from SCC 1.7.1
 * {@code StockHistory}.
 *
 * <p>The sampling, buckets, backfill, rate and on-disk format are unchanged.
 * The source used {@code NetworkView} change tracking and terminal menus for
 * the query; this port samples {@link SccNetworkView#itemContents()} and sends
 * query answers through {@link #replySink}. NeoForge's server-stopped event is
 * replaced by the Fabric lifecycle event.</p>
 */
public final class StockHistory extends SavedData {
    private static final String NAME = "scc_stock_history";
    public static final int FINE = 24;
    public static final int COARSE = 48;
    public static final int COARSE_EVERY = 6;
    public static final int MAX_SORTS = 2048;
    private static final int MAX_NETS = 32;
    public static final long HOUR = 72_000L;
    public static final long UNKNOWN = Long.MIN_VALUE;
    public static final long NO_RATE = Long.MIN_VALUE;
    public static int SAMPLE_TICKS = 6000;

    private final Map<String, Net> nets = new HashMap<>();
    @Nullable private static StockHistory cached;
    private static long statRuns;
    private static long statNanos;
    private static long statMaxNanos;
    private static long statSince;
    private static final int MIN_TICKS = 4;
    private static final Map<UUID, Long> LAST = new HashMap<>();

    /** Terminal reply transport, wired to {@link StockHistoryPayload} below. */
    @FunctionalInterface
    public interface ReplySink {
        void reply(ServerPlayer player, String key, long count, long rate,
                   int sampleTicks, long[] fine, long[] coarse);
    }

    /** Resolves the network a player is looking at (original TerminalAccess). */
    public static volatile Function<ServerPlayer, SccNetworkView> viewSource = player -> null;
    public static volatile ReplySink replySink;

    static {
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            cached = null;
            LAST.clear();
        });
        // Original terminalOf(): the open terminal menu names the dimension and position.
        viewSource = player -> {
            if (!(player.containerMenu instanceof SccTerminalView menu)) return null;
            ServerLevel level = WirelessAccess.networkLevel(player, menu.pos());
            if (level == null || !level.hasChunkAt(menu.pos())) return null;
            return SccNetworkCache.view(level, menu.pos());
        };
        // Original reply(): send the sampled series back to the requesting player.
        replySink = (player, key, count, rate, sampleTicks, fine, coarse) ->
                PlatformNetwork.sendToPlayer(player,
                        new StockHistoryPayload(key, count, rate, sampleTicks, fine, coarse));
    }

    private StockHistory() { }

    private static SavedData.Factory<StockHistory> factory() {
        return new SavedData.Factory<>(StockHistory::new, StockHistory::load,
                net.minecraft.util.datafix.DataFixTypes.LEVEL);
    }

    public static StockHistory get(MinecraftServer server) {
        StockHistory instance = cached;
        if (instance == null) {
            instance = server.overworld().getDataStorage().computeIfAbsent(factory(), NAME);
            cached = instance;
        }
        return instance;
    }

    private static long[] filled(int length) {
        long[] values = new long[length];
        Arrays.fill(values, Long.MIN_VALUE);
        return values;
    }

    private static void push(long[] values, long value) {
        System.arraycopy(values, 1, values, 0, values.length - 1);
        values[values.length - 1] = value;
    }

    private static long coarseTicks() {
        return Math.max(1, SAMPLE_TICKS) * COARSE_EVERY;
    }

    private static int discoverTicks() {
        return Math.max(20, Math.min(200, SAMPLE_TICKS));
    }

    private static String idOf(CalculatorControllerBlockEntity controller) {
        Level level = controller.getLevel();
        return (level == null ? "?" : level.dimension().location().toString())
                + "|" + controller.getBlockPos().asLong();
    }

    private Net net(String id, long now) {
        Net net = nets.get(id);
        if (net == null) {
            if (nets.size() >= MAX_NETS) {
                String oldest = null;
                long oldestAt = Long.MAX_VALUE;
                for (Map.Entry<String, Net> entry : nets.entrySet()) {
                    if (entry.getValue().lastUsed < oldestAt) {
                        oldestAt = entry.getValue().lastUsed;
                        oldest = entry.getKey();
                    }
                }
                if (oldest != null) nets.remove(oldest);
            }
            net = new Net();
            net.quietSince = now;
            nets.put(id, net);
        }
        return net;
    }

    public static void tick(CalculatorControllerBlockEntity controller, SccNetworkView view) {
        Level level = controller.getLevel();
        if (level == null || level.isClientSide || view == null) return;
        long now = level.getGameTime();
        int window = discoverTicks();
        if (Math.floorMod(now + controller.getBlockPos().hashCode(), window) != 0) return;
        if (!SccServerConfig.get().stockHistory) return;
        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        if (!controllers.isEmpty() && controllers.get(0) != controller) return;
        MinecraftServer server = level.getServer();
        if (server == null) return;
        long start = System.nanoTime();
        StockHistory history = get(server);
        Net net = history.net(idOf(controller), now);
        net.lastUsed = now;
        net.clock = now;
        if (history.discover(net, view, now)) history.setDirty();
        note(System.nanoTime() - start, now, history);
    }

    /** Samples one network; the change set replaces NetworkView.changesSince. */
    private boolean discover(Net net, SccNetworkView view, long now) {
        Map<StackKey, Long> contents = view.itemContents();
        for (Map.Entry<StackKey, Long> entry : contents.entrySet()) {
            Long previous = net.lastCounts.put(entry.getKey(), entry.getValue());
            if (previous != null && previous.longValue() == entry.getValue().longValue()) continue;
            if (net.series.get(entry.getKey()) != null) continue;
            Series series = new Series();
            backfill(net, series, entry.getValue());
            series.startAt = net.lastDiscover;
            series.startCount = entry.getValue();
            net.series.put(entry.getKey(), series);
        }
        var iterator = net.lastCounts.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<StackKey, Long> entry = iterator.next();
            if (contents.containsKey(entry.getKey())) continue;
            iterator.remove();
            if (net.series.get(entry.getKey()) != null) continue;
            Series series = new Series();
            backfill(net, series, 0L);
            series.startAt = net.lastDiscover;
            series.startCount = 0L;
            net.series.put(entry.getKey(), series);
        }
        net.lastDiscover = now;
        return sample(net, view, contents, now);
    }

    private static void backfill(Net net, Series series, long count) {
        series.savedRow = null;
        long window = Math.max(1, SAMPLE_TICKS);
        if (net.fineBucket != Long.MIN_VALUE) {
            for (int index = 0; index < FINE; index++) {
                long at = (net.fineBucket - index) * window;
                if (at < net.quietSince) break;
                series.fine[FINE - 1 - index] = count;
            }
        }
        if (net.coarseBucket != Long.MIN_VALUE) {
            for (int index = 0; index < COARSE; index++) {
                long at = (net.coarseBucket - index) * coarseTicks();
                if (at < net.quietSince) break;
                series.coarse[COARSE - 1 - index] = count;
            }
        }
    }

    private static long countOf(SccNetworkView view, Map<StackKey, Long> contents, StackKey key) {
        if (key.item() instanceof SubstanceItem) return view.count(key);
        Long value = contents.get(key);
        return value == null ? 0L : value;
    }

    private boolean sample(Net net, SccNetworkView view, Map<StackKey, Long> contents, long now) {
        long fineBucket = now / Math.max(1, SAMPLE_TICKS);
        long coarseBucket = now / coarseTicks();
        if (net.sampleTicks != Math.max(1, SAMPLE_TICKS)) {
            net.sampleTicks = Math.max(1, SAMPLE_TICKS);
            if (net.fineBucket != Long.MIN_VALUE) {
                net.fineBucket = fineBucket;
                net.coarseBucket = coarseBucket;
                return false;
            }
        }
        if (fineBucket == net.fineBucket) return false;
        boolean newCoarse = coarseBucket != net.coarseBucket;
        long missingFine = net.fineBucket != Long.MIN_VALUE && fineBucket >= net.fineBucket
                ? Math.min(FINE, fineBucket - net.fineBucket - 1L) : 0L;
        long missingCoarse = net.coarseBucket != Long.MIN_VALUE && coarseBucket >= net.coarseBucket
                ? Math.min(COARSE, coarseBucket - net.coarseBucket - 1L) : 0L;
        for (Map.Entry<StackKey, Series> entry : net.series.entrySet()) {
            long count = countOf(view, contents, entry.getKey());
            Series series = entry.getValue();
            for (long index = 0L; index < missingFine; index++) push(series.fine, Long.MIN_VALUE);
            push(series.fine, count);
            if (newCoarse) {
                for (long index = 0L; index < missingCoarse; index++) push(series.coarse, Long.MIN_VALUE);
                push(series.coarse, count);
            }
            series.savedRow = null;
        }
        net.fineBucket = fineBucket;
        if (newCoarse) net.coarseBucket = coarseBucket;
        return true;
    }

    private static void note(long nanos, long now, StockHistory history) {
        statRuns++;
        statNanos += nanos;
        statMaxNanos = Math.max(statMaxNanos, nanos);
        if (SccLog.on() && (now - statSince >= 1200L || now < statSince)) {
            int sorts = 0;
            for (Net net : history.nets.values()) sorts += net.series.size();
            SccLog.info("history", statRuns + " runs, avg " + (statRuns == 0L ? 0L : statNanos / 1000L / statRuns)
                    + " µs, max " + statMaxNanos / 1000L + " µs, " + history.nets.size()
                    + " net(s), " + sorts + " sorts tracked (last minute)");
            statMaxNanos = 0L;
            statNanos = 0L;
            statRuns = 0L;
            statSince = now;
        }
    }

    /** Original answer(): resolves the viewed network through the hooks above. */
    public static void answer(ServerPlayer player, String keyEncoded) {
        long now = player.serverLevel().getGameTime();
        Long last = LAST.get(player.getUUID());
        if (last != null && now - last >= 0L && now - last < MIN_TICKS) return;
        LAST.put(player.getUUID(), now);
        StackKey key = StackKey.decode(keyEncoded);
        SccNetworkView view = SccServerConfig.get().stockHistory ? viewSource.apply(player) : null;
        List<CalculatorControllerBlockEntity> controllers =
                view == null ? List.of() : ControllerRegistry.controllers(view);
        if (key != null && view != null && !controllers.isEmpty()) {
            MinecraftServer server = player.getServer();
            if (server == null) return;
            StockHistory history = get(server);
            Net net = history.net(idOf(controllers.get(0)), now);
            Map<StackKey, Long> contents = view.itemContents();
            long count = countOf(view, contents, key);
            Series series = net.series.get(key);
            if (series == null) {
                series = new Series();
                backfill(net, series, count);
                series.startAt = now;
                series.startCount = count;
                net.clock = now;
                net.series.put(key, series);
                history.setDirty();
            }
            reply(player, keyEncoded, count, rate(net, series, count, now),
                    Math.max(1, SAMPLE_TICKS), series.fine.clone(), series.coarse.clone());
        } else {
            reply(player, keyEncoded, -1L, NO_RATE, Math.max(1, SAMPLE_TICKS), new long[0], new long[0]);
        }
    }

    private static void reply(ServerPlayer player, String key, long count, long rate,
                              int sampleTicks, long[] fine, long[] coarse) {
        ReplySink sink = replySink;
        if (sink != null) sink.reply(player, key, count, rate, sampleTicks, fine, coarse);
    }

    static long rate(Net net, Series series, long count, long now) {
        long window = Math.max(1, SAMPLE_TICKS);
        long lookback = window * 12L;
        long minimum = Math.min(1200L, window);
        long newestAt = Long.MAX_VALUE;
        long newestCount = 0L;
        if (net.fineBucket != Long.MIN_VALUE) {
            for (int index = 0; index < FINE; index++) {
                long value = series.fine[FINE - 1 - index];
                long at = (net.fineBucket - index) * window;
                if (now - at > lookback) break;
                if (value != Long.MIN_VALUE) {
                    newestAt = at;
                    newestCount = value;
                }
            }
        }
        if (series.startAt >= 0L && now - series.startAt <= lookback && series.startAt < newestAt) {
            newestAt = series.startAt;
            newestCount = series.startCount;
        }
        return newestAt != Long.MAX_VALUE && now - newestAt >= minimum
                ? Math.round((count - newestCount) * 72_000.0 / (now - newestAt)) : NO_RATE;
    }

    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag encodedNets = new ListTag();
        for (Map.Entry<String, Net> entry : nets.entrySet()) {
            Net net = entry.getValue();
            CompoundTag encoded = new CompoundTag();
            encoded.putString("id", entry.getKey());
            encoded.putLong("fb", net.fineBucket);
            encoded.putLong("cb", net.coarseBucket);
            encoded.putLong("used", net.lastUsed);
            encoded.putLong("qs", net.quietSince);
            encoded.putInt("st", net.sampleTicks);
            ListTag rows = new ListTag();
            for (Map.Entry<StackKey, Series> row : net.series.entrySet()) {
                Series series = row.getValue();
                CompoundTag encodedRow = series.savedRow;
                if (encodedRow == null) {
                    String key = row.getKey().encode();
                    if (key == null || key.length() > 1024) continue;
                    encodedRow = new CompoundTag();
                    encodedRow.putString("k", key);
                    encodedRow.put("f", new LongArrayTag(series.fine.clone()));
                    encodedRow.put("c", new LongArrayTag(series.coarse.clone()));
                    encodedRow.putLong("sa", series.startAt);
                    encodedRow.putLong("sc", series.startCount);
                    series.savedRow = encodedRow;
                }
                rows.add(encodedRow);
            }
            encoded.put("rows", rows);
            encodedNets.add(encoded);
        }
        tag.put("nets", encodedNets);
        return tag;
    }

    private static StockHistory load(CompoundTag tag, HolderLookup.Provider registries) {
        StockHistory history = new StockHistory();
        ListTag encodedNets = tag.getList("nets", 10);
        for (int index = 0; index < encodedNets.size() && history.nets.size() < MAX_NETS; index++) {
            CompoundTag encoded = encodedNets.getCompound(index);
            Net net = new Net();
            net.fineBucket = encoded.getLong("fb");
            net.coarseBucket = encoded.getLong("cb");
            net.lastUsed = encoded.getLong("used");
            net.quietSince = encoded.getLong("qs");
            if (encoded.contains("st")) net.sampleTicks = Math.max(1, encoded.getInt("st"));
            ListTag rows = encoded.getList("rows", 10);
            for (int row = 0; row < rows.size() && net.series.size() < MAX_SORTS; row++) {
                CompoundTag encodedRow = rows.getCompound(row);
                StackKey key = StackKey.decode(encodedRow.getString("k"));
                if (key == null) continue;
                Series series = new Series();
                copyInto(encodedRow.getLongArray("f"), series.fine);
                copyInto(encodedRow.getLongArray("c"), series.coarse);
                series.startAt = encodedRow.getLong("sa");
                series.startCount = encodedRow.getLong("sc");
                net.series.put(key, series);
            }
            history.nets.put(encoded.getString("id"), net);
        }
        return history;
    }

    private static void copyInto(long[] source, long[] target) {
        if (source == null || source.length == 0) return;
        int length = Math.min(source.length, target.length);
        System.arraycopy(source, source.length - length, target, target.length - length, length);
    }

    public static String dev(MinecraftServer server) {
        StockHistory history = get(server);
        ArrayList<String> rows = new ArrayList<>();
        for (Map.Entry<String, Net> entry : history.nets.entrySet()) {
            rows.add(entry.getKey() + "=" + entry.getValue().series.size() + " sorts, fb " + entry.getValue().fineBucket);
        }
        return String.join("; ", rows);
    }

    static final class Net {
        final LinkedHashMap<StackKey, Series> series = new LinkedHashMap<>(256, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<StackKey, Series> eldest) {
                if (size() <= MAX_SORTS) return false;
                Net.this.quietSince = Math.max(Net.this.quietSince, Net.this.clock);
                return true;
            }
        };
        final LinkedHashMap<StackKey, Long> lastCounts = new LinkedHashMap<>(256, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<StackKey, Long> eldest) {
                return size() > MAX_SORTS;
            }
        };
        long fineBucket = Long.MIN_VALUE;
        long coarseBucket = Long.MIN_VALUE;
        int sampleTicks = 6000;
        long lastDiscover = Long.MIN_VALUE;
        long quietSince;
        long lastUsed;
        long clock;
    }

    static final class Series {
        final long[] fine = filled(FINE);
        final long[] coarse = filled(COARSE);
        long startAt = -1L;
        long startCount;
        /**
         * Row encoded by the last save, reused while the series is unchanged so
         * a full-world save does not re-encode every history row. Any mutation
         * must null it; the next save then re-encodes.
         */
        @Nullable CompoundTag savedRow;
    }
}
