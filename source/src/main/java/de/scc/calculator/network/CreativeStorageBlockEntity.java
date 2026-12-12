package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.registry.SccBlockEntities;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Endless item source for the Creative Storage. Every item configured in the
 * shared connector filter is offered to the network with a fixed large amount;
 * the block never stores or accepts anything.
 */
public final class CreativeStorageBlockEntity extends SccStorageConnectorBlockEntity {
    /** Amount the original creative storage reported per configured item. */
    public static final long ENDLESS = 1_000_000_000L;

    private final Storage<ItemVariant> creativeItems = new CreativeItemStorage();

    public CreativeStorageBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.CREATIVE_STORAGE.get(), pos, state);
    }

    @Override
    protected boolean isExternalConnector() {
        return false;
    }

    private List<StackKey> offered() {
        Set<StackKey> keys = new LinkedHashSet<>();
        for (int slot = 0; slot < 27; slot++) {
            ItemStack entry = filterEntry(slot);
            if (entry.isEmpty()) continue;
            try {
                StackKey key = StackKey.of(entry.copyWithCount(1));
                if (key != null) keys.add(key);
            } catch (RuntimeException ignored) {
                // An unregistered or malformed entry is simply not offered.
            }
        }
        return List.copyOf(keys);
    }

    private boolean offers(StackKey key) {
        if (key == null) return false;
        for (StackKey offered : offered()) if (offered.equals(key)) return true;
        return false;
    }

    @Override public Storage<ItemVariant> itemTransferStorage() {
        return creativeItems;
    }

    @Override protected Storage<ItemVariant> externalItems() {
        return creativeItems;
    }

    @Override protected Storage<net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant> externalFluids() {
        return null;
    }

    @Override protected team.reborn.energy.api.EnergyStorage externalEnergy() {
        return null;
    }

    public long count(StackKey key) {
        return offers(key) ? ENDLESS : 0L;
    }

    public ItemStack extract(StackKey key, int amount, boolean simulate) {
        if (!offers(key) || amount <= 0) return ItemStack.EMPTY;
        return key.stack(amount);
    }

    private final class CreativeItemStorage implements Storage<ItemVariant> {
        @Override public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            return 0L;
        }

        @Override public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            if (resource == null || resource.isBlank() || maxAmount <= 0L) return 0L;
            try {
                return offers(StackKey.of(resource.toStack())) ? Math.min(maxAmount, ENDLESS) : 0L;
            } catch (RuntimeException ignored) {
                return 0L;
            }
        }

        @Override public Iterator<StorageView<ItemVariant>> iterator() {
            List<StorageView<ItemVariant>> views = new ArrayList<>();
            for (StackKey key : offered()) views.add(new EndlessView(key));
            return views.iterator();
        }
    }

    private static final class EndlessView implements StorageView<ItemVariant> {
        private final StackKey key;

        private EndlessView(StackKey key) {
            this.key = key;
        }

        @Override public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            if (!resource.equals(getResource()) || maxAmount <= 0L) return 0L;
            return Math.min(maxAmount, ENDLESS);
        }
        @Override public boolean isResourceBlank() { return false; }
        @Override public ItemVariant getResource() { return ItemVariant.of(key.display()); }
        @Override public long getAmount() { return ENDLESS; }
        @Override public long getCapacity() { return ENDLESS; }
    }
}
