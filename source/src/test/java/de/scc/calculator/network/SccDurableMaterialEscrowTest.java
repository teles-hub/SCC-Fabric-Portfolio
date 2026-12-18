package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SccDurableMaterialEscrowTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static String key(net.minecraft.world.item.Item item) {
        return StackKey.of(new ItemStack(item)).encode();
    }

    private static SccItemStore store(int amount, net.minecraft.world.item.Item item) {
        SccItemStore store = new SccItemStore(1_000L, () -> { });
        store.restoreState(new SccItemStore.State(List.of(new ItemStack(item, amount)), List.of()));
        return store;
    }

    @Test
    void reservationSpansStoresAndResumeDoesNotExtractTwice() {
        String ore = key(Items.IRON_ORE);
        SccItemStore first = store(5, Items.IRON_ORE);
        SccItemStore second = store(5, Items.IRON_ORE);
        List<SccItemStore> stores = List.of(first, second);
        List<SccDurableMaterialEscrow.Input> demand =
                List.of(new SccDurableMaterialEscrow.Input(ore, 6, true));

        SccDurableMaterialEscrow.Outcome reserved =
                SccDurableMaterialEscrow.reserve("op-1", stores, demand, 1L);
        assertTrue(reserved.successful(), reserved.status());
        assertEquals(6L, reserved.lots().stream().mapToLong(SccDurableMaterialEscrow.Lot::amount).sum());

        // A resumed operation reuses the durable lots instead of taking more items.
        SccDurableMaterialEscrow.Outcome resumed =
                SccDurableMaterialEscrow.reserve("op-1", stores, demand, 1L);
        assertTrue(resumed.successful(), resumed.status());
        assertEquals(6L, resumed.lots().stream().mapToLong(SccDurableMaterialEscrow.Lot::amount).sum());
        assertEquals(5, first.reservationOperation("op-1").lots().get(0).amount());
        assertEquals(1, second.reservationOperation("op-1").lots().get(0).amount());
    }

    @Test
    void releaseReturnsItemsAndBlocksConsumption() {
        String ore = key(Items.IRON_ORE);
        SccItemStore store = store(10, Items.IRON_ORE);
        List<SccItemStore> stores = List.of(store);
        List<SccDurableMaterialEscrow.Input> demand =
                List.of(new SccDurableMaterialEscrow.Input(ore, 4, true));

        assertTrue(SccDurableMaterialEscrow.reserve("op-1", stores, demand, 1L).successful());
        assertTrue(SccDurableMaterialEscrow.release("op-1", stores));
        assertFalse(SccDurableMaterialEscrow.consume("op-1", stores));
        assertTrue(SccDurableMaterialEscrow.acknowledge("op-1", stores));
        assertEquals(10L, store.count(StackKey.decode(ore)));
    }

    @Test
    void consumedOperationKeepsItsMarkerUntilAcknowledged() {
        String ore = key(Items.IRON_ORE);
        SccItemStore store = store(10, Items.IRON_ORE);
        List<SccItemStore> stores = List.of(store);
        List<SccDurableMaterialEscrow.Input> demand =
                List.of(new SccDurableMaterialEscrow.Input(ore, 4, true));

        assertTrue(SccDurableMaterialEscrow.reserve("op-1", stores, demand, 1L).successful());
        assertTrue(SccDurableMaterialEscrow.consume("op-1", stores));
        assertEquals(6L, store.count(StackKey.decode(ore)));
        assertEquals("reservation_operation_terminal",
                SccDurableMaterialEscrow.reserve("op-1", stores, demand, 1L).status());
        assertTrue(SccDurableMaterialEscrow.acknowledge("op-1", stores));
        assertTrue(SccDurableMaterialEscrow.reserve("op-1", stores, demand, 1L).successful());
    }

    @Test
    void outputInsertionIsIdempotentPerOperation() {
        String ingot = key(Items.IRON_INGOT);
        SccItemStore store = store(1, Items.STONE);
        List<SccItemStore> stores = List.of(store);
        List<SccDurableMaterialEscrow.Product> products =
                List.of(new SccDurableMaterialEscrow.Product(ingot, 2L));

        assertTrue(SccDurableMaterialEscrow.insertOutputs("out-1", stores, products).successful());
        assertEquals(2L, store.count(StackKey.decode(ingot)));
        assertTrue(SccDurableMaterialEscrow.insertOutputs("out-1", stores, products).successful());
        assertEquals(2L, store.count(StackKey.decode(ingot)));
        assertTrue(SccDurableMaterialEscrow.acknowledgeOutputs("out-1", stores));
    }
}
