package de.scc.calculator.network;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SccOperationJournalTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static SccOperationJournal.Entry intent(String operationId, long crafts) {
        return new SccOperationJournal.Entry(1L, 0, operationId, "scc:calculator", 0, 64, 0,
                "minecraft:iron_ingot", "minecraft:smelting", crafts,
                SccOperationJournal.Phase.PREPARING.key(),
                List.of(new SccOperationJournal.OutputLot("minecraft:iron_ingot", 1L)),
                List.of(),
                List.of(new SccOperationJournal.ReservationLot("minecraft:iron_ore", 1L, true)));
    }

    @Test
    void beginIsIdempotentForTheSameIntentOnly() {
        SccOperationJournal journal = new SccOperationJournal();
        assertTrue(journal.begin(intent("op-one", 1L)));
        assertTrue(journal.begin(intent("op-one", 1L)));
        assertFalse(journal.begin(intent("op-one", 2L)));
        assertEquals(1, journal.entries().size());
    }

    @Test
    void phasesOnlyAdvanceInOrder() {
        SccOperationJournal journal = new SccOperationJournal();
        journal.begin(intent("op-one", 1L));
        assertFalse(journal.markDispatching("op-one"));
        assertFalse(journal.markAcknowledged("op-one"));
        assertTrue(journal.markReserved("op-one"));
        assertFalse(journal.markReserved("op-one"));
        assertTrue(journal.markDispatching("op-one"));
        assertTrue(journal.markDispatched("op-one"));
        assertTrue(journal.observeOutputs("op-one",
                List.of(new SccOperationJournal.OutputLot("minecraft:iron_ingot", 1L))));
        assertTrue(journal.markOutputCommitted("op-one"));
        assertTrue(journal.markAcknowledged("op-one"));
    }

    @Test
    void reloadTurnsDispatchingIntoRecoveryRequired() {
        SccOperationJournal journal = new SccOperationJournal();
        journal.begin(intent("op-one", 1L));
        journal.markReserved("op-one");
        journal.markDispatching("op-one");
        CompoundTag saved = new CompoundTag();
        journal.save(saved);

        SccOperationJournal restored = new SccOperationJournal();
        restored.load(saved);
        assertEquals(SccOperationJournal.Phase.RECOVERY_REQUIRED.key(),
                restored.byOperationId("op-one").phase());
        // Only an authoritative accepted machine token clears the ambiguity.
        assertTrue(restored.reconcileAccepted("op-one"));
    }

    @Test
    void abortedAndAcknowledgedReceiptsAreMutuallyExclusive() {
        SccOperationJournal journal = new SccOperationJournal();
        journal.begin(intent("op-one", 1L));
        assertTrue(journal.abortBeforeDispatch("op-one"));
        assertFalse(journal.reconcileAcknowledged("op-one"));
        assertTrue(journal.reconcileAborted("op-one"));

        journal.begin(intent("op-two", 1L));
        assertTrue(journal.reconcileAcknowledged("op-two"));
        assertFalse(journal.reconcileAborted("op-two"));
    }

    @Test
    void journalIsBoundedAndPrunesTerminalEntries() {
        SccOperationJournal journal = new SccOperationJournal();
        for (int index = 0; index < SccOperationJournal.MAX_OPERATIONS; index++) {
            assertTrue(journal.begin(intent("op-" + index, 1L)));
        }
        assertFalse(journal.begin(intent("op-overflow", 1L)));
        assertTrue(journal.abortBeforeDispatch("op-0"));
        assertTrue(journal.begin(intent("op-overflow", 1L)));
    }
}
