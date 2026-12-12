package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccItemHandler;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.SlottedStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.StoragePreconditions;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleSlotStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Transactional Fabric {@link SlottedStorage} view over an {@link SccItemHandler}.
 *
 * <p>The handler contract is NeoForge-shaped: mutations happen immediately and
 * only the per-call {@code simulate} flag prevents them. This adapter therefore
 * snapshots every handler slot before a real mutation and restores the snapshot
 * when the Fabric transaction is aborted. A simulated call is just a nested
 * transaction that is never committed, so it rolls back through the same path
 * and the handler's own insert/extract logic stays the single source of truth.</p>
 *
 * <p>The handler must support {@link SccItemHandler#setStackInSlot} for the
 * rollback; the station handlers exposed through this view do.</p>
 */
public final class ItemHandlerStorage extends SnapshotParticipant<List<ItemStack>>
        implements SlottedStorage<ItemVariant> {
    private final SccItemHandler handler;
    private final List<Slot> slots;

    public ItemHandlerStorage(SccItemHandler handler) {
        this.handler = handler;
        int size = handler.getSlots();
        List<Slot> views = new ArrayList<>(size);
        for (int slot = 0; slot < size; slot++) views.add(new Slot(slot));
        this.slots = List.copyOf(views);
    }

    @Override public int getSlotCount() {
        return this.slots.size();
    }

    @Override public SingleSlotStorage<ItemVariant> getSlot(int slot) {
        return this.slots.get(slot);
    }

    @Override
    public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
        StoragePreconditions.notBlankNotNegative(resource, maxAmount);
        long inserted = 0L;
        for (Slot slot : this.slots) {
            inserted += slot.insert(resource, maxAmount - inserted, transaction);
            if (inserted >= maxAmount) break;
        }
        return inserted;
    }

    @Override
    public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
        StoragePreconditions.notBlankNotNegative(resource, maxAmount);
        long extracted = 0L;
        for (Slot slot : this.slots) {
            extracted += slot.extract(resource, maxAmount - extracted, transaction);
            if (extracted >= maxAmount) break;
        }
        return extracted;
    }

    @Override
    public Iterator<StorageView<ItemVariant>> iterator() {
        List<StorageView<ItemVariant>> views = new ArrayList<>(this.slots.size());
        views.addAll(this.slots);
        return views.iterator();
    }

    @Override
    protected List<ItemStack> createSnapshot() {
        int size = this.handler.getSlots();
        List<ItemStack> stacks = new ArrayList<>(size);
        for (int slot = 0; slot < size; slot++) stacks.add(this.handler.getStackInSlot(slot).copy());
        return List.copyOf(stacks);
    }

    @Override
    protected void readSnapshot(List<ItemStack> snapshot) {
        // Backwards: a handler that reacts to writes (the smithing bench re-runs
        // crafting on every write) sees its output slots restored before the
        // input slots return, so the last write is an input.
        for (int slot = snapshot.size() - 1; slot >= 0; slot--) {
            this.handler.setStackInSlot(slot, snapshot.get(slot).copy());
        }
    }

    private final class Slot implements SingleSlotStorage<ItemVariant> {
        private final int index;

        private Slot(int index) {
            this.index = index;
        }

        @Override
        public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            StoragePreconditions.notBlankNotNegative(resource, maxAmount);
            if (maxAmount <= 0L) return 0L;
            ItemStack current = handler.getStackInSlot(index);
            if (!current.isEmpty() && !resource.matches(current)) return 0L;
            ItemStack stack = resource.toStack();
            if (stack.isEmpty() || !handler.isItemValid(index, stack)) return 0L;
            long limit = Math.min(handler.getSlotLimit(index), stack.getMaxStackSize());
            long room = limit - current.getCount();
            if (room <= 0L) return 0L;
            ItemStack wanted = stack.copyWithCount((int) Math.min(room, maxAmount));
            updateSnapshots(transaction);
            ItemStack remainder = handler.insertItem(index, wanted, false);
            return wanted.getCount() - remainder.getCount();
        }

        @Override
        public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            StoragePreconditions.notBlankNotNegative(resource, maxAmount);
            if (maxAmount <= 0L) return 0L;
            ItemStack current = handler.getStackInSlot(index);
            if (current.isEmpty() || !resource.matches(current)) return 0L;
            int wanted = (int) Math.min(current.getCount(), maxAmount);
            updateSnapshots(transaction);
            ItemStack extracted = handler.extractItem(index, wanted, false);
            return Math.min(wanted, extracted.getCount());
        }

        @Override
        public ItemVariant getResource() {
            ItemStack stack = handler.getStackInSlot(index);
            return stack.isEmpty() ? ItemVariant.blank() : ItemVariant.of(stack);
        }

        @Override
        public long getAmount() {
            return handler.getStackInSlot(index).getCount();
        }

        @Override
        public long getCapacity() {
            ItemStack current = handler.getStackInSlot(index);
            long limit = handler.getSlotLimit(index);
            return current.isEmpty() ? limit : Math.min(limit, current.getMaxStackSize());
        }

        @Override
        public boolean isResourceBlank() {
            return handler.getStackInSlot(index).isEmpty();
        }
    }
}
