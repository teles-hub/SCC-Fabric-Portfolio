package de.scc.calculator.compat.chisel;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.storage.SccItemHandler;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.item.base.SingleStackStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.SlottedStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;

/**
 * The Chisel Calculator's internal "machine": one input slot and six output
 * slots, converted on demand from the station's wanted output.
 *
 * <p>This is a faithful port of SCC 1.6.5 {@code ChiselStation} on the Fabric
 * Transfer API. The slot-oriented contract is kept as {@link SccItemHandler};
 * {@link #storage()} exposes the same slots as a transactional
 * {@link SlottedStorage} so the processing pipeline can treat the station as
 * the machine inventory. Only the input slot accepts external insertions, and
 * the input cannot be pulled out while a conversion of it is in progress.</p>
 */
public final class ChiselStation implements SccItemHandler {
    private static final int INPUT = 0;
    private static final int OUTPUTS = 6;
    private final NonNullList<ItemStack> slots = NonNullList.withSize(1 + OUTPUTS, ItemStack.EMPTY);
    private final List<Slot> slotViews = new ArrayList<>(1 + OUTPUTS);
    private final Supplier<Level> level;
    private final Supplier<StackKey> wanted;
    private final Runnable changed;
    @Nullable private Item cachedIn;
    @Nullable private Item cachedOut;
    @Nullable private int[] cachedRatio;
    @Nullable private StationStorage storage;
    private long made;
    private ItemStack last = ItemStack.EMPTY;

    public ChiselStation(Supplier<Level> level, Supplier<StackKey> wanted, Runnable changed) {
        this.level = level;
        this.wanted = wanted;
        this.changed = changed;
        for (int slot = 0; slot < this.slots.size(); slot++) this.slotViews.add(new Slot(slot));
    }

    /** Transactional Fabric view over the seven slots, for the processing pipeline. */
    public SlottedStorage<ItemVariant> storage() {
        if (storage == null) storage = new StationStorage();
        return storage;
    }

    @Nullable
    private int[] ratioFor(ItemStack stack) {
        StackKey target = wanted.get();
        if (target == null || stack.isEmpty()) return null;
        Item output = target.item();
        if (output == null) return null;
        if (stack.getItem() == cachedIn && output == cachedOut) return cachedRatio;
        cachedIn = stack.getItem();
        cachedOut = output;
        cachedRatio = Chisels.conversion(level.get(), stack.getItem(), output);
        return cachedRatio;
    }

    public boolean busy() {
        return ratioFor(slots.get(INPUT)) != null;
    }

    public int work(int budget) {
        int produced = 0;
        int guard = 0;
        while (produced < budget && guard++ < 256) {
            ItemStack input = slots.get(INPUT);
            int[] ratio = ratioFor(input);
            if (ratio == null || input.getCount() < ratio[0]) break;

            StackKey target = wanted.get();
            if (target == null) break;

            ItemStack result = target.stack(ratio[1]);
            if (result.isEmpty() || !store(result, true)) break;

            store(result, false);
            input.shrink(ratio[0]);
            if (input.isEmpty()) slots.set(INPUT, ItemStack.EMPTY);

            produced += ratio[1];
            made += ratio[1];
            last = result.copyWithCount(1);
        }
        if (produced > 0 && changed != null) changed.run();
        return produced;
    }

    public long made() {
        return made;
    }

    public ItemStack last() {
        return last;
    }

    public ItemStack input() {
        return slots.get(INPUT);
    }

    public int waiting() {
        int waiting = 0;
        for (int slot = 1; slot < slots.size(); slot++) waiting += slots.get(slot).getCount();
        return waiting;
    }

    private boolean store(ItemStack stack, boolean simulate) {
        int remaining = stack.getCount();
        for (int slot = 1; slot < slots.size() && remaining > 0; slot++) {
            ItemStack current = slots.get(slot);
            if (current.isEmpty()) {
                int moved = Math.min(remaining, stack.getMaxStackSize());
                if (!simulate) slots.set(slot, stack.copyWithCount(moved));
                remaining -= moved;
            } else if (ItemStack.isSameItemSameComponents(current, stack)) {
                int room = current.getMaxStackSize() - current.getCount();
                if (room > 0) {
                    int moved = Math.min(room, remaining);
                    if (!simulate) current.grow(moved);
                    remaining -= moved;
                }
            }
        }
        return remaining == 0;
    }

    // ---------------------------------------------------------------- SccItemHandler

    @Override public int getSlots() { return slots.size(); }

    @Override public ItemStack getStackInSlot(int slot) {
        return slot >= 0 && slot < slots.size() ? slots.get(slot) : ItemStack.EMPTY;
    }

    @Override public void setStackInSlot(int slot, ItemStack stack) {
        if (slot < 0 || slot >= slots.size()) return;
        slots.set(slot, stack == null ? ItemStack.EMPTY : stack);
        if (changed != null) changed.run();
    }

    @Override public int getSlotLimit(int slot) { return 64; }

    @Override public boolean isItemValid(int slot, ItemStack stack) {
        return slot == INPUT && stack != null && !stack.isEmpty();
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack == null) return ItemStack.EMPTY;
        if (slot != INPUT || stack.isEmpty()) return stack;
        ItemStack current = slots.get(INPUT);
        if (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, stack)) return stack;
        int room = Math.min(64, stack.getMaxStackSize()) - current.getCount();
        if (room <= 0) return stack;
        int moved = Math.min(room, stack.getCount());
        if (!simulate) {
            if (current.isEmpty()) slots.set(INPUT, stack.copyWithCount(moved));
            else current.grow(moved);
            if (changed != null) changed.run();
        }
        return moved >= stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - moved);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0 || slot < 0 || slot >= slots.size()) return ItemStack.EMPTY;
        if (slot == INPUT) {
            int[] ratio = ratioFor(slots.get(INPUT));
            if (ratio != null && slots.get(INPUT).getCount() >= ratio[0]) return ItemStack.EMPTY;
        }
        ItemStack current = slots.get(slot);
        if (current.isEmpty()) return ItemStack.EMPTY;
        int moved = Math.min(amount, current.getCount());
        ItemStack result = current.copyWithCount(moved);
        if (!simulate) {
            current.shrink(moved);
            if (current.isEmpty()) slots.set(slot, ItemStack.EMPTY);
            if (changed != null) changed.run();
        }
        return result;
    }

    public List<ItemStack> drain() {
        List<ItemStack> drained = new ArrayList<>();
        for (int slot = 0; slot < slots.size(); slot++) {
            ItemStack stack = slots.get(slot);
            if (stack.isEmpty()) continue;
            drained.add(stack.copy());
            slots.set(slot, ItemStack.EMPTY);
        }
        return drained;
    }

    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        boolean empty = true;
        for (ItemStack stack : slots) {
            if (!stack.isEmpty()) { empty = false; break; }
        }
        if (empty) return;
        CompoundTag station = new CompoundTag();
        ContainerHelper.saveAllItems(station, slots, true, registries);
        tag.put("chisel", station);
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        slots.clear();
        if (tag.contains("chisel", 10)) {
            ContainerHelper.loadAllItems(tag.getCompound("chisel"), slots, registries);
        }
    }

    // ------------------------------------------------------------ Fabric storage

    private final class Slot extends SingleStackStorage {
        private final int index;

        private Slot(int index) {
            this.index = index;
        }

        @Override protected ItemStack getStack() {
            return slots.get(index);
        }

        @Override protected void setStack(ItemStack stack) {
            slots.set(index, stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack);
        }

        @Override protected boolean canInsert(ItemVariant variant) {
            return index == INPUT;
        }

        @Override protected boolean canExtract(ItemVariant variant) {
            if (index != INPUT) return true;
            int[] ratio = ratioFor(slots.get(INPUT));
            return ratio == null || slots.get(INPUT).getCount() < ratio[0];
        }

        @Override protected int getCapacity(ItemVariant variant) {
            if (variant.isBlank()) return 64;
            return Math.min(64, variant.toStack().getMaxStackSize());
        }

        @Override protected void onFinalCommit() {
            if (changed != null) changed.run();
        }
    }

    private final class StationStorage implements SlottedStorage<ItemVariant> {
        @Override public int getSlotCount() { return slotViews.size(); }

        @Override public net.fabricmc.fabric.api.transfer.v1.storage.base.SingleSlotStorage<ItemVariant>
                getSlot(int slot) {
            return slotViews.get(slot);
        }

        @Override
        public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            long inserted = 0;
            for (Slot slot : slotViews) {
                inserted += slot.insert(resource, maxAmount - inserted, transaction);
                if (inserted >= maxAmount) break;
            }
            return inserted;
        }

        @Override
        public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            long extracted = 0;
            for (Slot slot : slotViews) {
                extracted += slot.extract(resource, maxAmount - extracted, transaction);
                if (extracted >= maxAmount) break;
            }
            return extracted;
        }

        @Override
        public Iterator<StorageView<ItemVariant>> iterator() {
            List<StorageView<ItemVariant>> views = new ArrayList<>(slotViews.size());
            views.addAll(slotViews);
            return views.iterator();
        }
    }
}
