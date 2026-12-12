package de.scc.calculator.network;

import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.List;

/**
 * Nine Interface templates. A template is the one-item prototype shown in the
 * ghost slots; when that item carries a fluid (bucket, tank item...) the same
 * slot also acts as a fluid template, exactly like the original ItemFilter
 * entries that were created by dragging a fluid from JEI.
 */
public final class InterfaceFilter implements Container {
    private final ItemStack[] entries;
    private final FluidVariant[] fluids;
    private final Runnable changed;

    public InterfaceFilter(int size, Runnable changed) {
        this.entries = new ItemStack[Math.max(1, size)];
        this.fluids = new FluidVariant[this.entries.length];
        for (int i = 0; i < this.entries.length; i++) {
            this.entries[i] = ItemStack.EMPTY;
            this.fluids[i] = FluidVariant.blank();
        }
        this.changed = changed;
    }

    private boolean valid(int slot) {
        return slot >= 0 && slot < entries.length;
    }

    public ItemStack entry(int slot) {
        return valid(slot) ? entries[slot] : ItemStack.EMPTY;
    }

    public FluidVariant fluidEntry(int slot) {
        return valid(slot) ? fluids[slot] : FluidVariant.blank();
    }

    public List<Fluid> exportedFluids() {
        List<Fluid> result = new ArrayList<>(2);
        for (FluidVariant variant : fluids) {
            if (variant.isBlank()) continue;
            Fluid fluid = variant.getFluid();
            if (fluid != Fluids.EMPTY && !result.contains(fluid)) result.add(fluid);
        }
        return result;
    }

    @Override public int getContainerSize() { return entries.length; }
    @Override public boolean isEmpty() {
        for (ItemStack entry : entries) if (!entry.isEmpty()) return false;
        return true;
    }

    @Override public ItemStack getItem(int slot) {
        return entry(slot);
    }

    @Override public void setItem(int slot, ItemStack stack) {
        if (!valid(slot)) return;
        ItemStack normalized = stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        entries[slot] = normalized;
        fluids[slot] = fluidOf(normalized);
        changed.run();
    }

    private static FluidVariant fluidOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return FluidVariant.blank();
        Storage<FluidVariant> storage = ContainerItemContext.withConstant(stack).find(FluidStorage.ITEM);
        if (storage == null) return FluidVariant.blank();
        for (StorageView<FluidVariant> view : storage) {
            if (!view.isResourceBlank() && view.getAmount() > 0L) return view.getResource();
        }
        return FluidVariant.blank();
    }

    @Override public ItemStack removeItem(int slot, int amount) {
        if (!valid(slot) || amount <= 0 || entries[slot].isEmpty()) return ItemStack.EMPTY;
        ItemStack removed = entries[slot];
        entries[slot] = ItemStack.EMPTY;
        fluids[slot] = FluidVariant.blank();
        changed.run();
        return removed;
    }

    @Override public ItemStack removeItemNoUpdate(int slot) {
        if (!valid(slot)) return ItemStack.EMPTY;
        ItemStack removed = entries[slot];
        entries[slot] = ItemStack.EMPTY;
        fluids[slot] = FluidVariant.blank();
        return removed;
    }

    @Override public void setChanged() { changed.run(); }
    @Override public boolean stillValid(Player player) { return true; }
    @Override public void clearContent() {
        for (int i = 0; i < entries.length; i++) {
            entries[i] = ItemStack.EMPTY;
            fluids[i] = FluidVariant.blank();
        }
        changed.run();
    }

    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (int i = 0; i < entries.length; i++) {
            if (entries[i].isEmpty()) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("slot", i);
            entry.put("stack", entries[i].save(registries, new CompoundTag()));
            list.add(entry);
        }
        if (!list.isEmpty()) tag.put("filter", list);
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        for (int i = 0; i < entries.length; i++) {
            entries[i] = ItemStack.EMPTY;
            fluids[i] = FluidVariant.blank();
        }
        ListTag list = tag.getList("filter", 10);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int slot = entry.getInt("slot");
            if (!valid(slot)) continue;
            ItemStack stack = ItemStack.parse(registries, entry.getCompound("stack")).orElse(ItemStack.EMPTY);
            if (stack.isEmpty()) continue;
            entries[slot] = stack.copyWithCount(1);
            fluids[slot] = fluidOf(entries[slot]);
        }
        changed.run();
    }
}
