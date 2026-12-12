package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccItemHandler;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.function.BiFunction;

/**
 * Nine-slot Interface buffer with long counts per slot (up to the configured
 * amount), exposed both as an {@link SccItemHandler} for SCC menus and as a
 * transactional Fabric {@link Storage} for pipes and hoppers.
 *
 * <p>The persisted shape follows the original BigSlots payload: an "Items"
 * list where each entry keeps the one-item prototype, its "slot" and the real
 * long-ish count under "n".</p>
 */
public final class InterfaceBuffer extends SnapshotParticipant<InterfaceBuffer.Snapshot>
        implements SccItemHandler, Container, Storage<ItemVariant> {
    public record Snapshot(ItemStack[] stacks) { }

    private final ItemStack[] stacks;
    private final BiFunction<Integer, ItemStack, Integer> limit;
    private final Runnable changed;

    public InterfaceBuffer(int size, BiFunction<Integer, ItemStack, Integer> limit, Runnable changed) {
        this.stacks = new ItemStack[Math.max(1, size)];
        Arrays.fill(this.stacks, ItemStack.EMPTY);
        this.limit = limit;
        this.changed = changed;
    }

    private boolean valid(int slot) {
        return slot >= 0 && slot < stacks.length;
    }

    public ItemStack prototype(int slot) {
        return valid(slot) && !stacks[slot].isEmpty() ? stacks[slot].copyWithCount(1) : ItemStack.EMPTY;
    }

    public int amount(int slot) {
        return valid(slot) ? stacks[slot].getCount() : 0;
    }

    public int add(int slot, ItemStack stack, int max) {
        if (!valid(slot) || stack == null || stack.isEmpty() || max <= 0) return 0;
        if (!stacks[slot].isEmpty() && !ItemStack.isSameItemSameComponents(stacks[slot], stack)) return 0;
        int room = limit.apply(slot, stack) - stacks[slot].getCount();
        if (room <= 0) return 0;
        int moved = Math.min(room, max);
        if (stacks[slot].isEmpty()) stacks[slot] = stack.copyWithCount(moved);
        else stacks[slot].grow(moved);
        changed.run();
        return moved;
    }

    public ItemStack take(int slot, int max) {
        if (!valid(slot) || max <= 0 || stacks[slot].isEmpty()) return ItemStack.EMPTY;
        int moved = Math.min(max, stacks[slot].getCount());
        ItemStack out = stacks[slot].copyWithCount(moved);
        stacks[slot].shrink(moved);
        if (stacks[slot].isEmpty()) stacks[slot] = ItemStack.EMPTY;
        changed.run();
        return out;
    }

    // --- SccItemHandler -------------------------------------------------

    @Override public int getSlots() { return stacks.length; }
    @Override public ItemStack getStackInSlot(int slot) { return valid(slot) ? stacks[slot] : ItemStack.EMPTY; }

    @Override public void setStackInSlot(int slot, ItemStack stack) {
        if (!valid(slot)) return;
        stacks[slot] = stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack;
        changed.run();
    }

    @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack == null || stack.isEmpty() || !valid(slot)) return stack;
        if (!stacks[slot].isEmpty() && !ItemStack.isSameItemSameComponents(stacks[slot], stack)) return stack;
        int room = limit.apply(slot, stack) - stacks[slot].getCount();
        int moved = Math.min(Math.max(0, room), stack.getCount());
        if (moved <= 0) return stack;
        if (!simulate) {
            if (stacks[slot].isEmpty()) stacks[slot] = stack.copyWithCount(moved);
            else stacks[slot].grow(moved);
            changed.run();
        }
        return moved >= stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - moved);
    }

    @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (!valid(slot) || amount <= 0 || stacks[slot].isEmpty()) return ItemStack.EMPTY;
        int max = Math.min(Math.min(amount, stacks[slot].getCount()),
                Math.max(1, stacks[slot].getMaxStackSize()));
        ItemStack out = stacks[slot].copyWithCount(max);
        if (!simulate) {
            stacks[slot].shrink(max);
            if (stacks[slot].isEmpty()) stacks[slot] = ItemStack.EMPTY;
            changed.run();
        }
        return out;
    }

    @Override public int getSlotLimit(int slot) {
        return valid(slot) ? limit.apply(slot, stacks[slot]) : 0;
    }

    @Override public boolean isItemValid(int slot, ItemStack stack) {
        if (!valid(slot) || stack == null || stack.isEmpty()) return false;
        return stacks[slot].isEmpty() || ItemStack.isSameItemSameComponents(stacks[slot], stack);
    }

    /** View handed to other mods: big counts are clamped to the vanilla stack size. */
    public SccItemHandler outside() {
        return new SccItemHandler() {
            @Override public int getSlots() { return InterfaceBuffer.this.getSlots(); }
            @Override public ItemStack getStackInSlot(int slot) {
                ItemStack stack = InterfaceBuffer.this.getStackInSlot(slot);
                return stack.isEmpty() ? ItemStack.EMPTY
                        : stack.copyWithCount(Math.min(stack.getCount(), Math.max(1, stack.getMaxStackSize())));
            }
            @Override public void setStackInSlot(int slot, ItemStack stack) {
                InterfaceBuffer.this.setStackInSlot(slot, stack);
            }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                return InterfaceBuffer.this.insertItem(slot, stack, simulate);
            }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                return InterfaceBuffer.this.extractItem(slot, amount, simulate);
            }
            @Override public int getSlotLimit(int slot) { return InterfaceBuffer.this.getSlotLimit(slot); }
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                return InterfaceBuffer.this.isItemValid(slot, stack);
            }
        };
    }

    // --- Container (menu slots) ----------------------------------------

    @Override public int getContainerSize() { return stacks.length; }
    @Override public boolean isEmpty() {
        for (ItemStack stack : stacks) if (!stack.isEmpty()) return false;
        return true;
    }
    @Override public ItemStack getItem(int slot) { return getStackInSlot(slot); }
    @Override public ItemStack removeItem(int slot, int amount) { return take(slot, amount); }
    @Override public ItemStack removeItemNoUpdate(int slot) {
        if (!valid(slot)) return ItemStack.EMPTY;
        ItemStack stack = stacks[slot];
        stacks[slot] = ItemStack.EMPTY;
        return stack;
    }
    @Override public void setItem(int slot, ItemStack stack) { setStackInSlot(slot, stack); }
    @Override public void setChanged() { changed.run(); }
    @Override public boolean stillValid(Player player) { return true; }
    @Override public void clearContent() { Arrays.fill(stacks, ItemStack.EMPTY); changed.run(); }

    // --- Fabric Storage ------------------------------------------------

    @Override public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
        if (resource == null || resource.isBlank() || maxAmount <= 0L) return 0L;
        long inserted = 0L;
        for (int slot = 0; slot < stacks.length && inserted < maxAmount; slot++) {
            ItemStack current = stacks[slot];
            if (!current.isEmpty() && !resource.matches(current)) continue;
            int room = limit.apply(slot, resource.toStack()) - current.getCount();
            if (room <= 0) continue;
            int moved = (int) Math.min(room, maxAmount - inserted);
            updateSnapshots(transaction);
            if (current.isEmpty()) stacks[slot] = resource.toStack(moved);
            else current.grow(moved);
            inserted += moved;
        }
        if (inserted > 0) changed.run();
        return inserted;
    }

    @Override public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
        if (resource == null || resource.isBlank() || maxAmount <= 0L) return 0L;
        long extracted = 0L;
        for (int slot = 0; slot < stacks.length && extracted < maxAmount; slot++) {
            ItemStack current = stacks[slot];
            if (current.isEmpty() || !resource.matches(current)) continue;
            int moved = (int) Math.min(current.getCount(), maxAmount - extracted);
            updateSnapshots(transaction);
            current.shrink(moved);
            if (current.isEmpty()) stacks[slot] = ItemStack.EMPTY;
            extracted += moved;
        }
        if (extracted > 0) changed.run();
        return extracted;
    }

    @Override public Iterator<StorageView<ItemVariant>> iterator() {
        List<StorageView<ItemVariant>> views = new ArrayList<>();
        for (int slot = 0; slot < stacks.length; slot++) {
            if (!stacks[slot].isEmpty()) views.add(new SlotView(slot));
        }
        return views.iterator();
    }

    // --- persistence ---------------------------------------------------

    public CompoundTag save(HolderLookup.Provider registries) {
        ListTag items = new ListTag();
        for (int slot = 0; slot < stacks.length; slot++) {
            if (stacks[slot].isEmpty()) continue;
            CompoundTag entry = (CompoundTag) stacks[slot].copyWithCount(1).save(registries, new CompoundTag());
            entry.putInt("count", 1);
            entry.putInt("slot", slot);
            entry.putInt("n", stacks[slot].getCount());
            items.add(entry);
        }
        CompoundTag tag = new CompoundTag();
        tag.put("Items", items);
        tag.putInt("Size", stacks.length);
        return tag;
    }

    public void load(HolderLookup.Provider registries, CompoundTag tag) {
        Arrays.fill(stacks, ItemStack.EMPTY);
        ListTag items = tag.getList("Items", 10);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            int slot = entry.getInt("slot");
            if (!valid(slot)) continue;
            ItemStack stack = ItemStack.parse(registries, entry).orElse(ItemStack.EMPTY);
            if (stack.isEmpty()) continue;
            int count = entry.getInt("n");
            if (count <= 0) count = stack.getCount();
            int max = Math.max(1, limit.apply(slot, stack));
            stacks[slot] = stack.copyWithCount(Math.max(1, Math.min(max, count)));
        }
        changed.run();
    }

    // --- transactions --------------------------------------------------

    @Override protected Snapshot createSnapshot() {
        ItemStack[] copy = new ItemStack[stacks.length];
        for (int i = 0; i < stacks.length; i++) copy[i] = stacks[i].copy();
        return new Snapshot(copy);
    }

    @Override protected void readSnapshot(Snapshot snapshot) {
        for (int i = 0; i < stacks.length; i++) {
            stacks[i] = snapshot.stacks()[i].copy();
        }
    }

    private final class SlotView implements StorageView<ItemVariant> {
        private final int slot;

        private SlotView(int slot) {
            this.slot = slot;
        }

        @Override public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            if (!resource.matches(stacks[slot]) || maxAmount <= 0L) return 0L;
            int moved = (int) Math.min(stacks[slot].getCount(), maxAmount);
            updateSnapshots(transaction);
            stacks[slot].shrink(moved);
            if (stacks[slot].isEmpty()) stacks[slot] = ItemStack.EMPTY;
            changed.run();
            return moved;
        }
        @Override public boolean isResourceBlank() { return stacks[slot].isEmpty(); }
        @Override public ItemVariant getResource() { return ItemVariant.of(stacks[slot]); }
        @Override public long getAmount() { return stacks[slot].getCount(); }
        @Override public long getCapacity() { return limit.apply(slot, stacks[slot]); }
    }
}
