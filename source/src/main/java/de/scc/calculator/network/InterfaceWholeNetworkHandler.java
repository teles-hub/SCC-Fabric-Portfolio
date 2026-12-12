package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.storage.SccItemHandler;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Read-only window onto the whole network, shown to blocks in the
 * {@code scc:sees_whole_network} block tag (for example Create's
 * Schematicannon). It only takes items out and never stores them.
 */
public final class InterfaceWholeNetworkHandler implements SccItemHandler, Storage<ItemVariant> {
    private final InterfaceBlockEntity owner;

    InterfaceWholeNetworkHandler(InterfaceBlockEntity owner) {
        this.owner = owner;
    }

    private List<Map.Entry<StackKey, Long>> entries() {
        SccNetworkView view = owner.networkView();
        return view.online() ? new ArrayList<>(view.itemContents().entrySet()) : List.of();
    }

    @Override public int getSlots() { return entries().size(); }

    @Override public ItemStack getStackInSlot(int slot) {
        List<Map.Entry<StackKey, Long>> entries = entries();
        if (slot < 0 || slot >= entries.size()) return ItemStack.EMPTY;
        Map.Entry<StackKey, Long> entry = entries.get(slot);
        return entry.getKey().stack((int) Math.min(entry.getValue(), Integer.MAX_VALUE));
    }

    @Override public void setStackInSlot(int slot, ItemStack stack) { }

    @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        return stack;
    }

    @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
        List<Map.Entry<StackKey, Long>> entries = entries();
        if (slot < 0 || slot >= entries.size() || amount <= 0) return ItemStack.EMPTY;
        StackKey key = entries.get(slot).getKey();
        return owner.extractFromNetwork(key, amount, simulate);
    }

    @Override public int getSlotLimit(int slot) {
        ItemStack stack = getStackInSlot(slot);
        return stack.isEmpty() ? 64 : Math.max(1, stack.getMaxStackSize());
    }

    @Override public boolean isItemValid(int slot, ItemStack stack) {
        return false;
    }

    @Override public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
        return 0L;
    }

    @Override public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
        if (resource == null || resource.isBlank() || maxAmount <= 0L) return 0L;
        Storage<ItemVariant> network = owner.networkItems();
        return network == null ? 0L : network.extract(resource, maxAmount, transaction);
    }

    @Override public Iterator<StorageView<ItemVariant>> iterator() {
        List<StorageView<ItemVariant>> views = new ArrayList<>();
        for (Map.Entry<StackKey, Long> entry : entries()) {
            views.add(new NetworkView(entry.getKey(), entry.getValue()));
        }
        return views.iterator();
    }

    private final class NetworkView implements StorageView<ItemVariant> {
        private final StackKey key;
        private final long amount;

        private NetworkView(StackKey key, long amount) {
            this.key = key;
            this.amount = amount;
        }

        @Override public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            if (resource == null || resource.isBlank() || maxAmount <= 0L) return 0L;
            Storage<ItemVariant> network = owner.networkItems();
            return network == null ? 0L : network.extract(resource, maxAmount, transaction);
        }
        @Override public boolean isResourceBlank() { return key == null; }
        @Override public ItemVariant getResource() { return key == null ? ItemVariant.blank() : ItemVariant.of(key.display()); }
        @Override public long getAmount() { return amount; }
        @Override public long getCapacity() { return Long.MAX_VALUE; }
    }
}
