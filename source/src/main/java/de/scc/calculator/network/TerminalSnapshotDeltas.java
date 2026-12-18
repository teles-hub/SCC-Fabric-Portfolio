package de.scc.calculator.network;

import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.network.payload.TerminalSnapshotPayload.Entry;
import de.scc.calculator.network.payload.TerminalSnapshotPayload.Reservation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure diff/merge helpers for the bounded terminal snapshot.
 *
 * <p>The original terminal sent a full sync and then streamed
 * {@code TerminalDeltaPayload} rows. The Fabric port keeps the same bounded
 * full snapshot as the base and sends only changed/added entries plus the keys
 * that disappeared; the client merges a delta onto the snapshot it already
 * holds. Everything here is side-effect free, so both sides can share it.</p>
 */
public final class TerminalSnapshotDeltas {

    private TerminalSnapshotDeltas() { }

    /**
     * Diffs a complete payload against the client's previous one.
     *
     * @param full a complete payload ({@code baseRevision == 0}); a delta is
     *             not a valid input here
     * @return the complete payload (with {@code revision}) when there is no
     *         usable base, when the position or base revision does not match,
     *         or when more than {@link SccTerminalSnapshots#INCREMENTAL_LIMIT}
     *         entries changed/were removed; a delta payload otherwise; and
     *         {@code null} when nothing (entries, reservations or header)
     *         changed.
     */
    public static TerminalSnapshotPayload diff(TerminalSnapshotPayload base,
            TerminalSnapshotPayload full, int revision) {
        if (full == null) return null;
        if (base == null || !base.pos().equals(full.pos()) || base.revision() <= 0
                || (full.baseRevision() > 0 && full.baseRevision() != base.revision())) {
            return withRevision(full, revision);
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        Map<String, Integer> kinds = new LinkedHashMap<>();
        Map<String, Entry> entries = new LinkedHashMap<>();
        for (Entry entry : base.entries()) {
            counts.put(entry.variantKey(), entry.count());
            kinds.put(entry.variantKey(), entry.kind());
            entries.put(entry.variantKey(), entry);
        }
        return diff(full, base.revision(), revision, counts, kinds, base.reservations(),
                entries, headerStamp(base));
    }

    /**
     * Diffs against the primitive base retained by
     * {@link TerminalSnapshotStreams}: only variant key, count and kind are
     * known, so a label/display-only change is not detected here and waits for
     * the next complete snapshot.
     *
     * @param baseRevision revision the retained base was sent with
     * @param baseCounts   variant key to count of the base
     * @param baseKinds    variant key to kind of the base
     * @param baseReservations reservations of the base
     * @param baseHeader   {@link #headerStamp(TerminalSnapshotPayload)} of the base
     */
    public static TerminalSnapshotPayload diff(TerminalSnapshotPayload full, int baseRevision,
            int revision, Map<String, Long> baseCounts, Map<String, Integer> baseKinds,
            List<Reservation> baseReservations, long baseHeader) {
        if (full == null) return null;
        if (baseRevision <= 0 || baseCounts == null || baseKinds == null) {
            return withRevision(full, revision);
        }
        // shortcut: the retained base has no labels/displays, so cosmetic-only
        // changes wait for the next complete snapshot; upgrade by storing a
        // display fingerprint in TerminalSnapshotStreams.
        return diff(full, baseRevision, revision, baseCounts, baseKinds,
                baseReservations == null ? List.of() : baseReservations, null, baseHeader);
    }

    private static TerminalSnapshotPayload diff(TerminalSnapshotPayload full, int baseRevision,
            int revision, Map<String, Long> baseCounts, Map<String, Integer> baseKinds,
            List<Reservation> baseReservations, Map<String, Entry> cosmeticBase, long baseHeader) {
        List<Entry> changed = new ArrayList<>();
        Set<String> nextKeys = new HashSet<>();
        for (Entry entry : full.entries()) {
            nextKeys.add(entry.variantKey());
            Long count = baseCounts.get(entry.variantKey());
            Integer kind = baseKinds.get(entry.variantKey());
            boolean same = count != null && count.longValue() == entry.count()
                    && kind != null && kind.intValue() == entry.kind();
            if (same && cosmeticBase != null) {
                Entry old = cosmeticBase.get(entry.variantKey());
                same = old != null && old.label().equals(entry.label())
                        && sameDisplay(old.display(), entry.display());
            }
            if (!same) changed.add(entry);
        }
        List<String> removed = new ArrayList<>();
        for (String key : baseCounts.keySet()) {
            if (!nextKeys.contains(key)) removed.add(key);
        }
        if (changed.size() + removed.size() > SccTerminalSnapshots.INCREMENTAL_LIMIT) {
            return withRevision(full, revision);
        }
        if (changed.isEmpty() && removed.isEmpty()
                && reservationsEqual(baseReservations, full.reservations())
                && baseHeader == headerStamp(full)) {
            return null;
        }
        return new TerminalSnapshotPayload(full.pos(), full.available(), revision,
                full.totalEntries(), full.energyStored(), full.truncated(),
                full.slotsUsed(), full.slotsTotal(), full.fluidPermille(),
                full.energyPermille(), full.warnPercent(), changed, full.reservations(),
                baseRevision, removed);
    }

    /**
     * Merges a delta onto its base.
     *
     * <p>Unchanged rows keep the base order; a changed row stays in place with
     * the delta's content and a new row is appended in delta order. Header
     * fields and reservations come from the delta, and the result is a
     * complete payload ({@code baseRevision == 0}) carrying the delta's
     * revision so revision-keyed client caches advance together.</p>
     *
     * @return the merged payload, or {@code null} when the delta has no
     *         matching base (wrong position or revision) and must be dropped
     */
    public static TerminalSnapshotPayload apply(TerminalSnapshotPayload base,
            TerminalSnapshotPayload delta) {
        if (delta == null) return null;
        if (delta.baseRevision() == 0) return delta;
        if (base == null || !base.pos().equals(delta.pos())
                || base.revision() != delta.baseRevision()) {
            return null;
        }
        Map<String, Entry> merged = new LinkedHashMap<>();
        for (Entry entry : base.entries()) {
            merged.put(entry.variantKey(), entry);
        }
        for (Entry entry : delta.entries()) {
            merged.put(entry.variantKey(), entry);
        }
        for (String removed : delta.removedKeys()) {
            merged.remove(removed);
        }
        return new TerminalSnapshotPayload(delta.pos(), delta.available(), delta.revision(),
                delta.totalEntries(), delta.energyStored(), delta.truncated(),
                delta.slotsUsed(), delta.slotsTotal(), delta.fluidPermille(),
                delta.energyPermille(), delta.warnPercent(), new ArrayList<>(merged.values()),
                delta.reservations());
    }

    /**
     * Cheap fingerprint of the header fields a delta carries (availability,
     * totals, energy, slots, fills, warning). A 64-bit mix, so two different
     * headers could theoretically collide; the cost of that is one skipped
     * header refresh until the next change.
     */
    public static long headerStamp(TerminalSnapshotPayload payload) {
        if (payload == null) return 0L;
        long stamp = 17L;
        stamp = mix(stamp, payload.available() ? 1L : 0L);
        stamp = mix(stamp, payload.totalEntries());
        stamp = mix(stamp, payload.energyStored());
        stamp = mix(stamp, payload.truncated() ? 1L : 0L);
        stamp = mix(stamp, payload.slotsUsed());
        stamp = mix(stamp, payload.slotsTotal());
        stamp = mix(stamp, payload.fluidPermille());
        stamp = mix(stamp, payload.energyPermille());
        stamp = mix(stamp, payload.warnPercent());
        return stamp;
    }

    private static long mix(long stamp, long value) {
        return stamp * 1_000_003L + value;
    }

    /** A complete copy of {@code full} with the given revision and no delta fields. */
    private static TerminalSnapshotPayload withRevision(TerminalSnapshotPayload full, int revision) {
        return new TerminalSnapshotPayload(full.pos(), full.available(), revision,
                full.totalEntries(), full.energyStored(), full.truncated(),
                full.slotsUsed(), full.slotsTotal(), full.fluidPermille(),
                full.energyPermille(), full.warnPercent(), full.entries(),
                full.reservations());
    }

    private static boolean sameDisplay(ItemStack left, ItemStack right) {
        if (left.isEmpty() || right.isEmpty()) return left.isEmpty() && right.isEmpty();
        return left.equals(right);
    }

    /** Reservation lists are already merged by key; compare them as maps to stay order independent. */
    private static boolean reservationsEqual(List<Reservation> left, List<Reservation> right) {
        if (left.size() != right.size()) return false;
        Map<String, Long> amounts = new HashMap<>();
        for (Reservation reservation : left) {
            amounts.put(reservation.variantKey(), reservation.amount());
        }
        for (Reservation reservation : right) {
            Long amount = amounts.remove(reservation.variantKey());
            if (amount == null || amount.longValue() != reservation.amount()) return false;
        }
        return amounts.isEmpty();
    }
}
