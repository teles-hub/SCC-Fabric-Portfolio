package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccItemHandler;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.SlottedStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleSlotStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * {@link SccItemHandler} view over a Fabric Transfer API item storage.
 *
 * <p>The original calculator drove a NeoForge {@code IItemHandler}; this bridge
 * exposes the same slot-oriented contract over {@code Storage<ItemVariant>} so
 * machine discovery, simulated insertion and extraction keep working without a
 * NeoForge capability in the port. Every mutation is transactional.</p>
 */
public final class ProcessingCalculatorMachine implements SccItemHandler {
    private final Storage<ItemVariant> storage;
    private final List<StorageView<ItemVariant>> views;

    public ProcessingCalculatorMachine(Storage<ItemVariant> storage) {
        if (storage == null) throw new IllegalArgumentException("Machine storage is required");
        this.storage = storage;
        this.views = snapshot(storage);
    }

    public Storage<ItemVariant> storage() {
        return storage;
    }

    @Override public int getSlots() {
        return views.size();
    }

    @Override public ItemStack getStackInSlot(int slot) {
        StorageView<ItemVariant> view = view(slot);
        if (view == null || view.isResourceBlank() || view.getAmount() <= 0L) return ItemStack.EMPTY;
        return view.getResource().toStack((int) Math.min(view.getAmount(), Integer.MAX_VALUE));
    }

    @Override public void setStackInSlot(int slot, ItemStack stack) {
        SingleSlotStorage<ItemVariant> target = slot(slot);
        if (target == null) return;
        try (Transaction transaction = SccTransactions.open()) {
            ItemVariant current = target.getResource();
            if (!current.isBlank()) target.extract(current, target.getAmount(), transaction);
            if (stack != null && !stack.isEmpty()) target.insert(ItemVariant.of(stack), stack.getCount(), transaction);
            transaction.commit();
        }
    }

    @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        SingleSlotStorage<ItemVariant> target = slot(slot);
        if (target == null) return stack;
        try (Transaction transaction = SccTransactions.open()) {
            long inserted = target.insert(ItemVariant.of(stack), stack.getCount(), transaction);
            if (!simulate) transaction.commit();
            if (inserted >= stack.getCount()) return ItemStack.EMPTY;
            return stack.copyWithCount(stack.getCount() - (int) inserted);
        }
    }

    @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0) return ItemStack.EMPTY;
        SingleSlotStorage<ItemVariant> target = slot(slot);
        if (target == null || target.isResourceBlank()) return ItemStack.EMPTY;
        ItemVariant variant = target.getResource();
        try (Transaction transaction = SccTransactions.open()) {
            long extracted = target.extract(variant, amount, transaction);
            if (!simulate) transaction.commit();
            return extracted <= 0L ? ItemStack.EMPTY : variant.toStack((int) extracted);
        }
    }

    @Override public int getSlotLimit(int slot) {
        return 64;
    }

    @Override public boolean isItemValid(int slot, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        SingleSlotStorage<ItemVariant> target = slot(slot);
        if (target == null) return false;
        try (Transaction transaction = SccTransactions.open()) {
            return target.insert(ItemVariant.of(stack), 1, transaction) > 0L;
        }
    }

    /** Total amount of a key across every machine slot. */
    public long countMatching(StackKeyLike matcher) {
        long total = 0L;
        for (int slot = 0; slot < getSlots(); slot++) {
            ItemStack stack = getStackInSlot(slot);
            if (!stack.isEmpty() && matcher.matches(stack)) total += stack.getCount();
        }
        return total;
    }

    /** Extracts matching items from every slot, returning what was actually moved. */
    public ItemStack extractMatching(StackKeyLike matcher, int amount) {
        ItemStack result = ItemStack.EMPTY;
        int remaining = amount;
        for (int slot = 0; slot < getSlots() && remaining > 0; slot++) {
            ItemStack stack = getStackInSlot(slot);
            if (stack.isEmpty() || !matcher.matches(stack)) continue;
            ItemStack extracted = extractItem(slot, remaining, false);
            if (extracted.isEmpty()) continue;
            if (result.isEmpty()) result = extracted;
            else result.grow(extracted.getCount());
            remaining -= extracted.getCount();
        }
        return result;
    }

    private SingleSlotStorage<ItemVariant> slot(int slot) {
        if (!(storage instanceof SlottedStorage<ItemVariant> slotted)) return null;
        List<SingleSlotStorage<ItemVariant>> slots = slotted.getSlots();
        return slot >= 0 && slot < slots.size() ? slots.get(slot) : null;
    }

    private StorageView<ItemVariant> view(int slot) {
        return slot >= 0 && slot < views.size() ? views.get(slot) : null;
    }

    private static List<StorageView<ItemVariant>> snapshot(Storage<ItemVariant> storage) {
        List<StorageView<ItemVariant>> copy = new ArrayList<>();
        Iterator<StorageView<ItemVariant>> iterator = storage.iterator();
        while (iterator.hasNext()) copy.add(iterator.next());
        return List.copyOf(copy);
    }

    /** Minimal matching contract to avoid a dependency on the item-key implementation. */
    public interface StackKeyLike {
        boolean matches(ItemStack stack);
    }
}
