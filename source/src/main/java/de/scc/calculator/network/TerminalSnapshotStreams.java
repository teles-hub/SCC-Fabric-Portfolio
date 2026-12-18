package de.scc.calculator.network;

import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.network.payload.TerminalSnapshotPayload.Entry;
import de.scc.calculator.network.payload.TerminalSnapshotPayload.Reservation;
import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player terminal stream state for incremental snapshots.
 *
 * <p>The original terminal kept a synced ghost block entity per player and
 * applied deltas to it. This port keeps the same idea as plain primitives on
 * the server: one stream per player (the terminal last requested), its last
 * sent revision, the entry counts/kinds and reservations the client should now
 * hold, and the header fingerprint. Only maps of primitives are retained -
 * never an {@link Entry}, {@link net.minecraft.world.item.ItemStack} or
 * payload - so a stream cannot pin item stacks in memory.</p>
 *
 * <p><b>Threading:</b> every method is called from the server thread (the C2S
 * snapshot handler), so plain {@link HashMap}s are enough; there is no locking.
 * Tests call it from one thread too.</p>
 */
public final class TerminalSnapshotStreams {

    /** Hard cap on retained map entries per player; past it the stream resets. */
    public static final int MAX_RETAINED_KEYS = 8192;
    /** Original stream idle timeout: a client that stays away this long gets a full sync. */
    static final long IDLE_NANOS = 60_000_000_000L;

    private static final Map<UUID, Stream> STREAMS = new HashMap<>();

    private TerminalSnapshotStreams() { }

    /** Identity of one terminal stream: dimension id plus terminal position. */
    public record StreamKey(String dimension, BlockPos pos) {
        public StreamKey {
            dimension = dimension == null ? "" : dimension;
            pos = pos == null ? BlockPos.ZERO : pos.immutable();
        }
    }

    /**
     * Read-only view of the retained base. The maps are the live internal maps:
     * callers must only read them.
     */
    public record Stored(int revision, Map<String, Long> counts,
                         Map<String, Integer> kinds, List<Reservation> reservations,
                         long headerStamp) { }

    /**
     * Returns the retained base revision for the stream, or {@code 0} when the
     * next request must be answered with a complete snapshot (new stream,
     * different terminal/dimension, idle for more than 60 s, or revision
     * overflow). Revisions start at 1, so 0 always means "no base".
     */
    public static int nextRevision(UUID player, StreamKey key, long nowNanos) {
        if (player == null || key == null) return 0;
        Stream stream = STREAMS.computeIfAbsent(player, id -> new Stream());
        if (!stream.key.equals(key)) {
            stream.reset(key);
        }
        if (stream.revision > 0 && (stream.revision == Integer.MAX_VALUE
                || nowNanos - stream.lastRequestNanos > IDLE_NANOS)) {
            stream.reset(key);
        }
        stream.lastRequestNanos = nowNanos;
        return stream.revision;
    }

    /** Retained base for the stream, or {@code null} when there is none. */
    public static Stored current(UUID player, StreamKey key) {
        Stream stream = player == null ? null : STREAMS.get(player);
        if (stream == null || key == null || !stream.key.equals(key) || stream.revision <= 0) {
            return null;
        }
        return new Stored(stream.revision, stream.counts, stream.kinds,
                stream.reservations.entrySet().stream()
                        .map(entry -> new Reservation(entry.getKey(), entry.getValue()))
                        .toList(),
                stream.headerStamp);
    }

    /**
     * Records what the client now holds after a payload was sent. A complete
     * payload replaces the stream; a delta is merged onto the retained base
     * (and dropped when that base is gone). Only counts, kinds, reservations
     * and the header fingerprint are kept.
     */
    public static void remember(UUID player, StreamKey key, int revision,
                                TerminalSnapshotPayload sent) {
        if (player == null || key == null || sent == null || revision <= 0) return;
        Stream stream = STREAMS.computeIfAbsent(player, id -> new Stream());
        if (!stream.key.equals(key)) {
            stream.reset(key);
        }
        Map<String, Long> counts;
        Map<String, Integer> kinds;
        if (sent.baseRevision() > 0) {
            if (stream.revision != sent.baseRevision()) {
                stream.reset(key);
                return;
            }
            counts = new LinkedHashMap<>(stream.counts);
            kinds = new LinkedHashMap<>(stream.kinds);
            for (Entry entry : sent.entries()) {
                counts.put(entry.variantKey(), entry.count());
                kinds.put(entry.variantKey(), entry.kind());
            }
            for (String removed : sent.removedKeys()) {
                counts.remove(removed);
                kinds.remove(removed);
            }
        } else {
            counts = new LinkedHashMap<>();
            kinds = new LinkedHashMap<>();
            for (Entry entry : sent.entries()) {
                counts.put(entry.variantKey(), entry.count());
                kinds.put(entry.variantKey(), entry.kind());
            }
        }
        Map<String, Long> reservations = new LinkedHashMap<>();
        for (Reservation reservation : sent.reservations()) {
            reservations.put(reservation.variantKey(), reservation.amount());
        }
        // counts and reservations are the distinct retained keys (kinds mirrors counts).
        if (counts.size() + reservations.size() > MAX_RETAINED_KEYS) {
            stream.reset(key);
            return;
        }
        stream.revision = revision;
        stream.counts = counts;
        stream.kinds = kinds;
        stream.reservations = reservations;
        stream.headerStamp = TerminalSnapshotDeltas.headerStamp(sent);
    }

    /** Drops the player's stream; the next request is a full snapshot. */
    public static void reset(UUID player) {
        if (player != null) STREAMS.remove(player);
    }

    /** Drops every stream (server/session shutdown). */
    public static void clear() {
        STREAMS.clear();
    }

    private static final class Stream {
        private StreamKey key = new StreamKey("", BlockPos.ZERO);
        private int revision;
        private long lastRequestNanos;
        private Map<String, Long> counts = Map.of();
        private Map<String, Integer> kinds = Map.of();
        private Map<String, Long> reservations = Map.of();
        private long headerStamp;

        private void reset(StreamKey next) {
            key = next;
            revision = 0;
            counts = Map.of();
            kinds = Map.of();
            reservations = Map.of();
            headerStamp = 0L;
        }
    }
}
