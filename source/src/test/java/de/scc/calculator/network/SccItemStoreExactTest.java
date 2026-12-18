package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SccItemStoreExactTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack sword(int damage, int count) {
        ItemStack stack = new ItemStack(Items.IRON_SWORD, count);
        stack.setDamageValue(damage);
        return stack;
    }

    private static SccItemStore store(ItemStack... stacks) {
        SccItemStore store = new SccItemStore(10_000L, () -> { });
        store.restoreState(new SccItemStore.State(List.of(stacks), List.of()));
        return store;
    }

    private static String key(ItemStack stack) {
        return StackKey.of(stack).encode();
    }

    private static CompoundTag escrowTag(String itemKey, long amount, ListTag exact) {
        CompoundTag lot = new CompoundTag();
        lot.putString("item", itemKey);
        lot.putLong("amount", amount);
        lot.putString("consumed", "true");
        if (exact != null) lot.put("exact", exact);
        CompoundTag operation = new CompoundTag();
        operation.putString("id", "legacy");
        operation.putString("state", "ACTIVE");
        ListTag lots = new ListTag();
        lots.add(lot);
        operation.put("lots", lots);
        CompoundTag root = new CompoundTag();
        root.put("entries", new ListTag());
        ListTag escrow = new ListTag();
        escrow.add(operation);
        root.put("scc_escrow_operations", escrow);
        return root;
    }

    @Test
    void countExactSeparatesVariantsSharingOneStackKey() {
        ItemStack first = sword(1, 3);
        ItemStack second = sword(2, 4);
        SccItemStore store = store(first, second);
        StackKey shared = StackKey.of(first);
        assertNotNull(shared);
        assertEquals(shared, StackKey.of(second));
        assertEquals(7L, store.count(shared));
        assertEquals(3L, store.countExact(first));
        assertEquals(4L, store.countExact(second));
        assertEquals(0L, store.countExact(sword(9, 1)));
        assertEquals(0L, store.countExact(ItemStack.EMPTY));
    }

    @Test
    void releaseRestoresExactVariants() {
        ItemStack first = sword(1, 3);
        ItemStack second = sword(2, 4);
        SccItemStore store = store(first, second);
        assertEquals(5L, store.reserveForOperation("op", key(first), true, 5L));
        SccItemStore.EscrowOperation operation = store.reservationOperation("op");
        assertNotNull(operation);
        assertEquals(2, operation.lots().get(0).exactParts().size());
        assertTrue(store.releaseReservation("op"));
        assertEquals(3L, store.countExact(first));
        assertEquals(4L, store.countExact(second));
        assertEquals(7L, store.count(StackKey.of(first)));
    }

    @Test
    void finishReturnsOnlyReusableLots() {
        SccItemStore store = store(new ItemStack(Items.IRON_ORE, 2), new ItemStack(Items.IRON_INGOT, 3));
        assertEquals(2L, store.reserveForOperation("op", key(new ItemStack(Items.IRON_ORE)), true, 2L));
        assertEquals(3L, store.reserveForOperation("op", key(new ItemStack(Items.IRON_INGOT)), false, 3L));
        assertTrue(store.finishReservation("op"));
        assertEquals(0L, store.countExact(new ItemStack(Items.IRON_ORE)));
        assertEquals(3L, store.countExact(new ItemStack(Items.IRON_INGOT)));
    }

    @Test
    void saveLoadKeepsExactParts() {
        ItemStack ore = new ItemStack(Items.IRON_ORE);
        SccItemStore store = store(new ItemStack(Items.IRON_ORE, 5));
        assertEquals(3L, store.reserveForOperation("op", key(ore), true, 3L));
        CompoundTag saved = store.save(RegistryAccess.EMPTY);
        SccItemStore loaded = new SccItemStore(10_000L, () -> { });
        loaded.load(saved, RegistryAccess.EMPTY);
        SccItemStore.EscrowOperation operation = loaded.reservationOperation("op");
        assertNotNull(operation);
        assertEquals(3L, operation.lots().get(0).amount());
        assertEquals(1, operation.lots().get(0).exactParts().size());
        assertEquals(3L, operation.lots().get(0).exactParts().get(0).amount());
        assertEquals(2L, loaded.countExact(ore));
        assertTrue(loaded.releaseReservation("op"));
        assertEquals(5L, loaded.countExact(ore));
    }

    @Test
    void legacyLotWithoutExactFallsBackToKey() {
        ItemStack ore = new ItemStack(Items.IRON_ORE);
        SccItemStore store = new SccItemStore(10_000L, () -> { });
        store.load(escrowTag(key(ore), 3L, null), RegistryAccess.EMPTY);
        SccItemStore.EscrowOperation operation = store.reservationOperation("legacy");
        assertNotNull(operation);
        assertTrue(operation.lots().get(0).exactParts().isEmpty());
        assertTrue(store.releaseReservation("legacy"));
        assertEquals(3L, store.countExact(ore));
    }

    @Test
    void corruptExactKeepsTheLotAmount() {
        ItemStack ore = new ItemStack(Items.IRON_ORE);
        ListTag exact = new ListTag();
        CompoundTag part = new CompoundTag();
        part.putLong("n", 1L);
        part.put("it", ore.save(RegistryAccess.EMPTY));
        exact.add(part);
        SccItemStore store = new SccItemStore(10_000L, () -> { });
        store.load(escrowTag(key(ore), 3L, exact), RegistryAccess.EMPTY);
        SccItemStore.EscrowOperation operation = store.reservationOperation("legacy");
        assertNotNull(operation);
        assertEquals(3L, operation.lots().get(0).amount());
        assertTrue(operation.lots().get(0).exactParts().isEmpty());
        assertTrue(store.releaseReservation("legacy"));
        assertEquals(3L, store.countExact(ore));
    }

    @Test
    void outputLotPersistsExactParts() {
        SccItemStore store = store(new ItemStack(Items.STONE, 1));
        ItemStack ingot = new ItemStack(Items.IRON_INGOT);
        assertEquals(2L, store.insertForOperation("out", key(ingot), ingot, 2L));
        SccItemStore.OutputOperation operation = store.outputOperation("out");
        assertNotNull(operation);
        assertEquals(1, operation.lots().get(0).exactParts().size());
        CompoundTag saved = store.save(RegistryAccess.EMPTY);
        SccItemStore loaded = new SccItemStore(10_000L, () -> { });
        loaded.load(saved, RegistryAccess.EMPTY);
        SccItemStore.OutputOperation loadedOperation = loaded.outputOperation("out");
        assertNotNull(loadedOperation);
        assertEquals(2L, loadedOperation.lots().get(0).amount());
        assertEquals(1, loadedOperation.lots().get(0).exactParts().size());
        assertEquals(2L, loadedOperation.lots().get(0).exactParts().get(0).amount());
    }

    @Test
    void getStackInSlotReturnsACopy() {
        SccItemStore store = store(new ItemStack(Items.IRON_INGOT, 5));
        ItemStack slot = store.getStackInSlot(0);
        slot.shrink(2);
        assertEquals(5L, store.countExact(new ItemStack(Items.IRON_INGOT)));
    }

    @Test
    void simulatedInsertMatchesRealInsertOnAnOccupiedSlot() {
        SccItemStore store = store(new ItemStack(Items.IRON_INGOT, 5));
        ItemStack simulated = store.insertItem(0, new ItemStack(Items.IRON_INGOT, 3), true);
        assertEquals(5L, store.countExact(new ItemStack(Items.IRON_INGOT)));
        ItemStack real = store.insertItem(0, new ItemStack(Items.IRON_INGOT, 3), false);
        assertEquals(simulated.getCount(), real.getCount());
        assertEquals(8L, store.countExact(new ItemStack(Items.IRON_INGOT)));
    }

    @Test
    void simulatedInsertSeesAVariantInAnotherSlot() {
        SccItemStore store = store(new ItemStack(Items.IRON_INGOT, 5));
        int emptySlot = 1;
        assertTrue(store.getStackInSlot(emptySlot).isEmpty());
        ItemStack simulated = store.insertItem(emptySlot, new ItemStack(Items.IRON_INGOT, 3), true);
        assertTrue(simulated.isEmpty());
        assertEquals(5L, store.countExact(new ItemStack(Items.IRON_INGOT)));
        ItemStack real = store.insertItem(emptySlot, new ItemStack(Items.IRON_INGOT, 3), false);
        assertEquals(simulated.getCount(), real.getCount());
        assertEquals(8L, store.countExact(new ItemStack(Items.IRON_INGOT)));
    }

    @Test
    void saveDoesNotMutateEntries() {
        SccItemStore store = store(sword(3, 1), sword(0, 2));
        assertTrue(store.indexConsistent());
        ItemStack before = store.getStackInSlot(0);
        int count = before.getCount();
        store.save(RegistryAccess.EMPTY);
        assertTrue(store.indexConsistent());
        assertEquals(count, store.getStackInSlot(0).getCount());
        assertTrue(ItemStack.isSameItemSameComponents(before, store.getStackInSlot(0)));
    }
}
