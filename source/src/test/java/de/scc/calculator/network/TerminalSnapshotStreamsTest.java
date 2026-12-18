package de.scc.calculator.network;

import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.network.payload.TerminalSnapshotPayload.Entry;
import de.scc.calculator.network.payload.TerminalSnapshotPayload.Reservation;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class TerminalSnapshotStreamsTest {
    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final TerminalSnapshotStreams.StreamKey KEY =
            new TerminalSnapshotStreams.StreamKey("minecraft:overworld", new BlockPos(1, 2, 3));
    private static final TerminalSnapshotStreams.StreamKey OTHER =
            new TerminalSnapshotStreams.StreamKey("minecraft:the_nether", new BlockPos(1, 2, 3));

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void cleanup() {
        TerminalSnapshotStreams.clear();
    }

    private static Entry entry(String key, long count) {
        return new Entry(key, key, count, TerminalSnapshotPayload.KIND_ITEM, ItemStack.EMPTY);
    }

    private static TerminalSnapshotPayload snapshot(int revision, List<Entry> entries) {
        return snapshot(revision, entries, List.of());
    }

    private static TerminalSnapshotPayload snapshot(int revision, List<Entry> entries,
            List<Reservation> reservations) {
        return new TerminalSnapshotPayload(KEY.pos(), true, revision, entries.size(), 0L, false,
                0L, 0L, TerminalSnapshotPayload.FILL_UNKNOWN,
                TerminalSnapshotPayload.FILL_UNKNOWN, 90, entries, reservations);
    }

    private static TerminalSnapshotPayload delta(int baseRevision, int revision, List<Entry> entries) {
        return new TerminalSnapshotPayload(KEY.pos(), true, revision, entries.size(), 0L, false,
                0L, 0L, TerminalSnapshotPayload.FILL_UNKNOWN,
                TerminalSnapshotPayload.FILL_UNKNOWN, 90, entries, List.of(), baseRevision, List.of());
    }

    @Test
    void noStreamMeansNoBase() {
        assertEquals(0, TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 1_000L));
        assertNull(TerminalSnapshotStreams.current(PLAYER, KEY));
    }

    @Test
    void matchingBaseIsReused() {
        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 1_000L);
        TerminalSnapshotStreams.remember(PLAYER, KEY, 1, snapshot(1, List.of(entry("a", 1L))));

        assertEquals(1, TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 2_000L));
        assertNotNull(TerminalSnapshotStreams.current(PLAYER, KEY));
    }

    @Test
    void matchingBaseProducesDeltaAndMergedState() {
        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 1_000L);
        TerminalSnapshotStreams.remember(PLAYER, KEY, 1,
                snapshot(1, List.of(entry("a", 1L), entry("b", 2L))));
        assertEquals(1, TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 2_000L));
        TerminalSnapshotStreams.Stored stored = TerminalSnapshotStreams.current(PLAYER, KEY);

        TerminalSnapshotPayload full = snapshot(2, List.of(entry("a", 1L), entry("b", 3L), entry("c", 4L)));
        TerminalSnapshotPayload delta = TerminalSnapshotDeltas.diff(full, stored.revision(), 2,
                stored.counts(), stored.kinds(), stored.reservations(), stored.headerStamp());
        assertNotNull(delta);
        assertEquals(1, delta.baseRevision());
        assertEquals(2, delta.entries().size());

        TerminalSnapshotStreams.remember(PLAYER, KEY, 2, delta);
        TerminalSnapshotStreams.Stored merged = TerminalSnapshotStreams.current(PLAYER, KEY);
        assertNotNull(merged);
        assertEquals(2, merged.revision());
        assertEquals(3, merged.counts().size());
        assertEquals(4L, merged.counts().get("c"));
        assertEquals(3L, merged.counts().get("b"));
    }

    @Test
    void staleBaseRevisionIsNotReused() {
        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 1_000L);
        TerminalSnapshotStreams.remember(PLAYER, KEY, 5, snapshot(5, List.of(entry("a", 1L))));

        int retained = TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 2_000L);
        assertEquals(5, retained);
        // A delta built against any other base is dropped and the stream resets.
        TerminalSnapshotStreams.remember(PLAYER, KEY, 6, delta(4, 6, List.of(entry("a", 2L))));
        assertNull(TerminalSnapshotStreams.current(PLAYER, KEY));
    }

    @Test
    void differentDimensionOrPositionResets() {
        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 1_000L);
        TerminalSnapshotStreams.remember(PLAYER, KEY, 1, snapshot(1, List.of(entry("a", 1L))));

        assertEquals(0, TerminalSnapshotStreams.nextRevision(PLAYER, OTHER, 2_000L));
        assertNull(TerminalSnapshotStreams.current(PLAYER, OTHER));
        assertEquals(0, TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 3_000L));
    }

    @Test
    void identicalContentProducesNothing() {
        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 1_000L);
        TerminalSnapshotPayload full = snapshot(1, List.of(entry("a", 1L)));
        TerminalSnapshotStreams.remember(PLAYER, KEY, 1, full);
        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 2_000L);
        TerminalSnapshotStreams.Stored stored = TerminalSnapshotStreams.current(PLAYER, KEY);

        assertNull(TerminalSnapshotDeltas.diff(full, stored.revision(), 2,
                stored.counts(), stored.kinds(), stored.reservations(), stored.headerStamp()));
    }

    @Test
    void idleTimeoutResets() {
        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 0L);
        TerminalSnapshotStreams.remember(PLAYER, KEY, 1, snapshot(1, List.of(entry("a", 1L))));

        assertEquals(0, TerminalSnapshotStreams.nextRevision(
                PLAYER, KEY, TerminalSnapshotStreams.IDLE_NANOS + 1L));
    }

    @Test
    void revisionOverflowResets() {
        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 0L);
        TerminalSnapshotStreams.remember(PLAYER, KEY, Integer.MAX_VALUE,
                snapshot(Integer.MAX_VALUE, List.of(entry("a", 1L))));

        assertEquals(0, TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 1L));
    }

    @Test
    void retainedKeyCapResets() {
        List<Entry> entries = new ArrayList<>();
        List<Reservation> reservations = new ArrayList<>();
        int half = TerminalSnapshotStreams.MAX_RETAINED_KEYS / 2;
        for (int index = 0; index < half; index++) {
            entries.add(entry("e" + index, 1L));
            reservations.add(new Reservation("r" + index, 1L));
        }
        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 0L);
        TerminalSnapshotStreams.remember(PLAYER, KEY, 1, snapshot(1, entries, reservations));
        assertNotNull(TerminalSnapshotStreams.current(PLAYER, KEY));

        TerminalSnapshotPayload delta = new TerminalSnapshotPayload(KEY.pos(), true, 2, 1, 0L,
                false, 0L, 0L, TerminalSnapshotPayload.FILL_UNKNOWN,
                TerminalSnapshotPayload.FILL_UNKNOWN, 90, List.of(entry("extra", 1L)),
                reservations, 1, List.of());
        TerminalSnapshotStreams.remember(PLAYER, KEY, 2, delta);

        assertNull(TerminalSnapshotStreams.current(PLAYER, KEY));
        assertEquals(0, TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 1L));
    }

    @Test
    void deltaWithoutRetainedBaseIsDropped() {
        TerminalSnapshotPayload delta = new TerminalSnapshotPayload(KEY.pos(), true, 2, 1, 0L,
                false, 0L, 0L, TerminalSnapshotPayload.FILL_UNKNOWN,
                TerminalSnapshotPayload.FILL_UNKNOWN, 90, List.of(entry("a", 1L)), List.of(),
                1, List.of());

        TerminalSnapshotStreams.remember(PLAYER, KEY, 2, delta);
        assertNull(TerminalSnapshotStreams.current(PLAYER, KEY));
    }

    @Test
    void resetAndClearDropStreams() {
        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 0L);
        TerminalSnapshotStreams.remember(PLAYER, KEY, 1, snapshot(1, List.of(entry("a", 1L))));
        TerminalSnapshotStreams.reset(PLAYER);
        assertNull(TerminalSnapshotStreams.current(PLAYER, KEY));

        TerminalSnapshotStreams.nextRevision(PLAYER, KEY, 0L);
        TerminalSnapshotStreams.remember(PLAYER, KEY, 1, snapshot(1, List.of(entry("a", 1L))));
        TerminalSnapshotStreams.clear();
        assertNull(TerminalSnapshotStreams.current(PLAYER, KEY));
    }
}
