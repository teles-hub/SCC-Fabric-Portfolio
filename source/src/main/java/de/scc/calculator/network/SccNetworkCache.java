package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.lang.ref.WeakReference;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Dimension-scoped short-lived cache. Topology mutations invalidate the full dimension. */
public final class SccNetworkCache {
    private static final long CACHE_TICKS = 10L;
    /**
     * Upper bound per dimension. Expired entries are purged first; fresh ones
     * are evicted oldest-first.
     */
    private static final int MAX_ENTRIES_PER_LEVEL = 4096;
    private static final Map<Level, Map<BlockPos, Entry>> CACHE = new WeakHashMap<>();
    private static long hits;
    private static long misses;

    private SccNetworkCache() { }

    public static synchronized SccNetworkView peek(Level level, BlockPos pos) {
        // Like the original NetworkCache: only the server caches. A client view
        // is derived from synced block entities and must be rebuilt on demand.
        if (level == null || pos == null || level.isClientSide) return null;
        Map<BlockPos, Entry> byOrigin = CACHE.get(level);
        if (byOrigin == null) return null;
        Entry entry = byOrigin.get(pos);
        SccNetworkView cached = entry == null ? null : entry.get();
        if (cached == null || level.getGameTime() - entry.createdAt > CACHE_TICKS) {
            if (entry != null) byOrigin.remove(pos);
            if (byOrigin.isEmpty()) CACHE.remove(level);
            return null;
        }
        hits++;
        return cached;
    }

    public static synchronized SccNetworkView view(Level level, BlockPos pos) {
        if (level == null || pos == null) return SccNetworkView.empty(level, pos);
        if (level.isClientSide) return SccNetworkScanner.scan(level, pos);
        SccNetworkView cached = peek(level, pos);
        if (cached != null) return cached;
        misses++;
        long profile = de.scc.calculator.SccProfiler.begin();
        SccNetworkView scanned = SccNetworkScanner.scan(level, pos);
        de.scc.calculator.SccProfiler.end("* network scan", profile);
        Map<BlockPos, Entry> byOrigin = CACHE.computeIfAbsent(level, ignored -> new HashMap<>());
        purge(level, byOrigin);
        // Cache under the requested origin only: SccNetworkView.origin() drives
        // location-dependent work (drops, accelerator lookups) and must never
        // come from another node of the same component.
        byOrigin.put(pos.immutable(), new Entry(level.getGameTime(), scanned));
        purge(level, byOrigin);
        return scanned;
    }

    /** Keeps one dimension's map bounded; callers already hold the class lock. */
    private static void purge(Level level, Map<BlockPos, Entry> byOrigin) {
        if (byOrigin.size() <= MAX_ENTRIES_PER_LEVEL) return;
        long now = level.getGameTime();
        byOrigin.entrySet().removeIf(cached -> {
            Entry entry = cached.getValue();
            return entry.get() == null || now - entry.createdAt > CACHE_TICKS;
        });
        if (byOrigin.size() <= MAX_ENTRIES_PER_LEVEL) return;
        // Still above the cap (many fresh scans in one tick window): drop the
        // oldest entries. A missing entry only costs one rescan.
        List<BlockPos> oldest = byOrigin.entrySet().stream()
                .sorted(Comparator.comparingLong(cached -> cached.getValue().createdAt))
                .limit(byOrigin.size() - MAX_ENTRIES_PER_LEVEL)
                .map(Map.Entry::getKey)
                .toList();
        for (BlockPos pos : oldest) byOrigin.remove(pos);
    }

    public static synchronized void invalidate(Level level) {
        if (level != null) CACHE.remove(level);
    }

    public static synchronized void invalidate(Level level, BlockPos pos) {
        // A single topology edge can split or merge two components; invalidating the dimension
        // is safer than trying to identify all affected cached components.
        invalidate(level);
    }

    public static synchronized void clear() {
        CACHE.clear();
        hits = 0L;
        misses = 0L;
    }

    public static synchronized long hits() { return hits; }
    public static synchronized long misses() { return misses; }

    private static final class Entry extends WeakReference<SccNetworkView> {
        private final long createdAt;
        private Entry(long createdAt, SccNetworkView view) {
            super(view);
            this.createdAt = createdAt;
        }
    }
}
