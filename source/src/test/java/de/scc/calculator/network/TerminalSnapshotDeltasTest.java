package de.scc.calculator.network;

import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.network.payload.TerminalSnapshotPayload.Entry;
import de.scc.calculator.network.payload.TerminalSnapshotPayload.Reservation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class TerminalSnapshotDeltasTest {
    private static final BlockPos POS = new BlockPos(4, 64, -7);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Entry entry(String key, long count) {
        return new Entry(key, key, count, TerminalSnapshotPayload.KIND_ITEM, ItemStack.EMPTY);
    }

    private static TerminalSnapshotPayload snapshot(int revision, List<Entry> entries) {
        return snapshot(revision, entries, List.of(), 0L);
    }

    private static TerminalSnapshotPayload snapshot(int revision, List<Entry> entries,
            List<Reservation> reservations, long energy) {
        return new TerminalSnapshotPayload(POS, true, revision, entries.size(), energy, false,
                0L, 0L, TerminalSnapshotPayload.FILL_UNKNOWN,
                TerminalSnapshotPayload.FILL_UNKNOWN, 90, entries, reservations);
    }

    private static List<String> keys(List<Entry> entries) {
        return entries.stream().map(Entry::variantKey).toList();
    }

    @Test
    void applyReconstructsAddedChangedAndRemoved() {
        TerminalSnapshotPayload base = snapshot(3, List.of(
                entry("a", 1L), entry("b", 2L), entry("gone", 9L)));
        TerminalSnapshotPayload full = snapshot(4, List.of(
                entry("a", 1L), entry("b", 5L), entry("new", 7L)));

        TerminalSnapshotPayload delta = TerminalSnapshotDeltas.diff(base, full, 4);
        assertNotNull(delta);
        assertEquals(3, delta.baseRevision());
        assertEquals(4, delta.revision());
        assertEquals(List.of("gone"), delta.removedKeys());
        assertEquals(List.of("b", "new"), keys(delta.entries()));

        TerminalSnapshotPayload merged = TerminalSnapshotDeltas.apply(base, delta);
        assertNotNull(merged);
        assertEquals(0, merged.baseRevision());
        assertEquals(4, merged.revision());
        assertEquals(full.entries(), merged.entries());
        assertEquals(full.reservations(), merged.reservations());
    }

    @Test
    void removedKeysDisappear() {
        TerminalSnapshotPayload base = snapshot(1, List.of(
                entry("a", 1L), entry("b", 2L), entry("c", 3L)));
        TerminalSnapshotPayload full = snapshot(2, List.of(entry("a", 1L), entry("c", 3L)));

        TerminalSnapshotPayload merged = TerminalSnapshotDeltas.apply(base,
                TerminalSnapshotDeltas.diff(base, full, 2));
        assertNotNull(merged);
        assertEquals(List.of("a", "c"), keys(merged.entries()));
    }

    @Test
    void mergedOrderKeepsBaseRowsAndAppendsNewOnes() {
        TerminalSnapshotPayload base = snapshot(1, List.of(
                entry("b", 1L), entry("a", 1L)));
        TerminalSnapshotPayload full = snapshot(2, List.of(
                entry("a", 2L), entry("b", 1L), entry("d", 4L)));

        TerminalSnapshotPayload delta = TerminalSnapshotDeltas.diff(base, full, 2);
        assertNotNull(delta);
        assertEquals(List.of("a", "d"), keys(delta.entries()));

        TerminalSnapshotPayload merged = TerminalSnapshotDeltas.apply(base, delta);
        assertNotNull(merged);
        assertEquals(List.of("b", "a", "d"), keys(merged.entries()));
    }

    @Test
    void wrongPositionReturnsFull() {
        TerminalSnapshotPayload base = snapshot(3, List.of(entry("a", 1L)));
        TerminalSnapshotPayload full = new TerminalSnapshotPayload(POS.offset(1, 0, 0), true, 4,
                1, 0L, false, 0L, 0L, TerminalSnapshotPayload.FILL_UNKNOWN,
                TerminalSnapshotPayload.FILL_UNKNOWN, 90, List.of(entry("a", 2L)), List.of());

        TerminalSnapshotPayload result = TerminalSnapshotDeltas.diff(base, full, 4);
        assertNotNull(result);
        assertEquals(0, result.baseRevision());
        assertEquals(4, result.revision());
        assertEquals(full.pos(), result.pos());
    }

    @Test
    void wrongBaseRevisionReturnsFull() {
        TerminalSnapshotPayload base = snapshot(3, List.of(entry("a", 1L)));
        TerminalSnapshotPayload full = new TerminalSnapshotPayload(POS, true, 4, 1, 0L, false,
                0L, 0L, TerminalSnapshotPayload.FILL_UNKNOWN,
                TerminalSnapshotPayload.FILL_UNKNOWN, 90, List.of(entry("a", 2L)), List.of(),
                5, List.of());

        TerminalSnapshotPayload result = TerminalSnapshotDeltas.diff(base, full, 4);
        assertEquals(0, result.baseRevision());
        assertEquals(4, result.revision());
    }

    @Test
    void revisionZeroBaseReturnsFull() {
        TerminalSnapshotPayload base = snapshot(0, List.of(entry("a", 1L)));
        TerminalSnapshotPayload full = snapshot(1, List.of(entry("a", 2L)));

        TerminalSnapshotPayload result = TerminalSnapshotDeltas.diff(base, full, 1);
        assertEquals(0, result.baseRevision());
        assertEquals(1, result.revision());
    }

    @Test
    void identicalContentReturnsNull() {
        TerminalSnapshotPayload base = snapshot(3, List.of(entry("a", 1L)));
        TerminalSnapshotPayload full = snapshot(3, List.of(entry("a", 1L)));

        assertNull(TerminalSnapshotDeltas.diff(base, full, 4));
    }

    @Test
    void limitBoundarySendsDeltaAt256AndFullAt257() {
        List<Entry> baseEntries = new ArrayList<>();
        for (int index = 0; index < SccTerminalSnapshots.INCREMENTAL_LIMIT + 20; index++) {
            baseEntries.add(entry("k" + index, 1L));
        }
        TerminalSnapshotPayload base = snapshot(1, baseEntries);

        List<Entry> atLimit = new ArrayList<>();
        List<Entry> overLimit = new ArrayList<>();
        for (int index = 0; index < baseEntries.size(); index++) {
            long count = index < SccTerminalSnapshots.INCREMENTAL_LIMIT ? 2L : 1L;
            atLimit.add(entry("k" + index, count));
            overLimit.add(entry("k" + index,
                    index <= SccTerminalSnapshots.INCREMENTAL_LIMIT ? 2L : 1L));
        }

        TerminalSnapshotPayload delta = TerminalSnapshotDeltas.diff(base, snapshot(2, atLimit), 2);
        assertEquals(SccTerminalSnapshots.INCREMENTAL_LIMIT, delta.entries().size());
        assertEquals(1, delta.baseRevision());

        TerminalSnapshotPayload full = TerminalSnapshotDeltas.diff(base, snapshot(2, overLimit), 2);
        assertEquals(0, full.baseRevision());
        assertEquals(2, full.revision());
    }

    @Test
    void headerOnlyChangeStillSends() {
        TerminalSnapshotPayload base = snapshot(1, List.of(entry("a", 1L)));
        TerminalSnapshotPayload full = snapshot(2, List.of(entry("a", 1L)), List.of(), 42L);

        TerminalSnapshotPayload delta = TerminalSnapshotDeltas.diff(base, full, 2);
        assertNotNull(delta);
        assertEquals(List.of(), delta.entries());
        assertEquals(List.of(), delta.removedKeys());

        TerminalSnapshotPayload merged = TerminalSnapshotDeltas.apply(base, delta);
        assertNotNull(merged);
        assertEquals(42L, merged.energyStored());
        assertEquals(List.of("a"), keys(merged.entries()));
    }

    @Test
    void labelOnlyChangeCountsAsChanged() {
        TerminalSnapshotPayload base = snapshot(1, List.of(
                new Entry("a", "Old name", 1L, TerminalSnapshotPayload.KIND_ITEM, ItemStack.EMPTY)));
        TerminalSnapshotPayload full = snapshot(2, List.of(
                new Entry("a", "New name", 1L, TerminalSnapshotPayload.KIND_ITEM, ItemStack.EMPTY)));

        TerminalSnapshotPayload delta = TerminalSnapshotDeltas.diff(base, full, 2);
        assertNotNull(delta);
        assertEquals(1, delta.entries().size());
        assertEquals("New name", delta.entries().get(0).label());
    }

    @Test
    void reservationChangeStillSends() {
        TerminalSnapshotPayload base = snapshot(1, List.of(entry("a", 1L)),
                List.of(new Reservation("a", 1L)), 0L);
        TerminalSnapshotPayload full = snapshot(2, List.of(entry("a", 1L)),
                List.of(new Reservation("a", 2L)), 0L);

        TerminalSnapshotPayload delta = TerminalSnapshotDeltas.diff(base, full, 2);
        assertNotNull(delta);
        assertEquals(full.reservations(), delta.reservations());
        assertEquals(List.of(), delta.entries());
    }

    @Test
    void applyRejectsMismatchedBase() {
        TerminalSnapshotPayload base = snapshot(1, List.of(entry("a", 1L)));
        TerminalSnapshotPayload delta = TerminalSnapshotDeltas.diff(base,
                snapshot(2, List.of(entry("a", 2L))), 2);

        assertNull(TerminalSnapshotDeltas.apply(snapshot(9, base.entries()), delta));
        assertNull(TerminalSnapshotDeltas.apply(null, delta));
    }
}
