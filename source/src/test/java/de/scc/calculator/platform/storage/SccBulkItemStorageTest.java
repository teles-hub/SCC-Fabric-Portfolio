package de.scc.calculator.platform.storage;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SccItemStore;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SccBulkItemStorageTest {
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
        SccItemStore store = new SccItemStore(1_000L, () -> { });
        store.restoreState(new SccItemStore.State(List.of(stacks), List.of()));
        return store;
    }

    @Test
    void iteratorShowsOneExactVariantPerView() {
        ItemStack first = sword(1, 3);
        ItemStack second = sword(2, 4);
        SccItemStore store = store(first, second);
        assertEquals(7L, store.count(StackKey.of(first)));

        List<StorageView<ItemVariant>> views = new ArrayList<>();
        new SccBulkItemStorage(store).iterator().forEachRemaining(views::add);

        assertEquals(2, views.size());
        long sum = 0L;
        List<Long> amounts = new ArrayList<>();
        for (StorageView<ItemVariant> view : views) {
            sum += view.getAmount();
            amounts.add(view.getAmount());
        }
        amounts.sort(java.util.Comparator.naturalOrder());
        assertEquals(List.of(3L, 4L), amounts);
        assertEquals(7L, sum);
    }

    @Test
    void extractOnlyTakesTheRequestedVariant() {
        ItemStack first = sword(1, 3);
        ItemStack second = sword(2, 4);
        SccItemStore store = store(first, second);
        SccBulkItemStorage storage = new SccBulkItemStorage(store);
        long moved;
        try (Transaction transaction = Transaction.openOuter()) {
            moved = storage.extract(ItemVariant.of(first), 10L, transaction);
            transaction.commit();
        }
        assertEquals(3L, moved);
        assertEquals(0L, store.countExact(first));
        assertEquals(4L, store.countExact(second));
    }

    @Test
    void exhaustedVariantViewIsBlank() {
        ItemStack first = sword(1, 3);
        ItemStack second = sword(2, 4);
        SccItemStore store = store(first, second);
        Iterator<StorageView<ItemVariant>> iterator = new SccBulkItemStorage(store).iterator();
        StorageView<ItemVariant> view = null;
        while (iterator.hasNext()) {
            StorageView<ItemVariant> candidate = iterator.next();
            if (!candidate.isResourceBlank() && candidate.getResource().equals(ItemVariant.of(first))) {
                view = candidate;
                break;
            }
        }
        assertNotNull(view);
        try (Transaction transaction = Transaction.openOuter()) {
            view.extract(ItemVariant.of(first), 3L, transaction);
            transaction.commit();
        }
        assertTrue(view.isResourceBlank());
        assertEquals(0L, view.getAmount());
        assertEquals(4L, store.countExact(second));
    }
}
