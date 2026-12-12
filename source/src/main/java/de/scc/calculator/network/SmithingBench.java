package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccItemHandler;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Virtual smithing-table inventory of the Processing Calculator.
 *
 * <p>Faithful port of SCC 1.7.1 {@code SmithingBench}. Three input slots
 * (template, base, addition) feed up to eight output slots; every real
 * insertion or output extraction re-runs matching vanilla smithing recipes in
 * batches of at most 64. The original implemented NeoForge's
 * {@code IItemHandler}; the port implements the loader-neutral
 * {@link SccItemHandler}, which is this project's direct equivalent. No
 * NeoForge capability is involved, so the class stays a plain handler and the
 * integration owner decides where it is exposed.</p>
 *
 * <p>The port's handler contract also declares {@code setStackInSlot} (it
 * merges NeoForge's {@code IItemHandlerModifiable}). The original had no direct
 * slot write, so the added method keeps the input contract: non-empty writes to
 * slots 0-2 must still pass {@link #fits(int, ItemStack)}, and every accepted
 * write re-runs {@link #craft()} so stored outputs never disagree with the
 * inputs.</p>
 */
public final class SmithingBench implements SccItemHandler {
    private static final int TEMPLATE = 0;
    private static final int BASE = 1;
    private static final int ADDITION = 2;
    private static final int INPUTS = 3;
    private static final int OUTPUTS = 8;
    private final NonNullList<ItemStack> slots = NonNullList.withSize(INPUTS + OUTPUTS, ItemStack.EMPTY);
    private final Supplier<Level> level;
    private final Runnable changed;

    public SmithingBench(Supplier<Level> level, Runnable changed) {
        this.level = level;
        this.changed = changed;
    }

    private List<RecipeHolder<SmithingRecipe>> recipes() {
        Level current = this.level.get();
        return current == null ? List.of() : current.getRecipeManager().getAllRecipesFor(RecipeType.SMITHING);
    }

    private boolean fits(int slot, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        for (RecipeHolder<SmithingRecipe> holder : this.recipes()) {
            SmithingRecipe recipe = holder.value();
            boolean match = switch (slot) {
                case TEMPLATE -> recipe.isTemplateIngredient(stack);
                case BASE -> recipe.isBaseIngredient(stack);
                case ADDITION -> recipe.isAdditionIngredient(stack);
                default -> false;
            };
            if (match) {
                return true;
            }
        }
        return false;
    }

    private void craft() {
        Level current = this.level.get();
        if (current == null) {
            return;
        }
        int guard = 0;
        while (guard++ < 64) {
            ItemStack template = this.slots.get(TEMPLATE);
            ItemStack base = this.slots.get(BASE);
            ItemStack addition = this.slots.get(ADDITION);
            if (template.isEmpty() || base.isEmpty() || addition.isEmpty()) {
                return;
            }
            SmithingRecipeInput input = new SmithingRecipeInput(template, base, addition);
            RecipeHolder<SmithingRecipe> holder = current.getRecipeManager()
                    .getRecipeFor(RecipeType.SMITHING, input, current).orElse(null);
            if (holder == null) {
                return;
            }
            ItemStack result = holder.value().assemble(input, current.registryAccess());
            if (result.isEmpty()) {
                return;
            }
            if (!this.store(result, true)) {
                return;
            }
            this.store(result, false);
            template.shrink(1);
            base.shrink(1);
            addition.shrink(1);
            this.changed.run();
        }
    }

    private boolean store(ItemStack stack, boolean simulate) {
        ItemStack remaining = stack.copy();
        for (int slot = INPUTS; slot < this.slots.size() && !remaining.isEmpty(); slot++) {
            ItemStack existing = this.slots.get(slot);
            if (existing.isEmpty()) {
                if (!simulate) {
                    this.slots.set(slot, remaining);
                }
                return true;
            }
            if (ItemStack.isSameItemSameComponents(existing, remaining)) {
                int room = Math.min(existing.getMaxStackSize(), this.getSlotLimit(slot)) - existing.getCount();
                if (room > 0) {
                    int moved = Math.min(room, remaining.getCount());
                    if (!simulate) {
                        existing.grow(moved);
                    }
                    remaining.shrink(moved);
                }
            }
        }
        return remaining.isEmpty();
    }

    @Override
    public int getSlots() {
        return this.slots.size();
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return slot >= 0 && slot < this.slots.size() ? this.slots.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public void setStackInSlot(int slot, ItemStack stack) {
        if (slot < 0 || slot >= this.slots.size()) {
            return;
        }
        ItemStack next = stack == null ? ItemStack.EMPTY : stack.copy();
        if (!next.isEmpty()) {
            next.setCount(Math.min(next.getCount(), this.getSlotLimit(slot)));
            if (slot < INPUTS && !this.fits(slot, next)) {
                return;
            }
        }
        this.slots.set(slot, next);
        this.craft();
        this.changed.run();
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || slot < 0 || slot >= INPUTS) {
            return stack;
        }
        if (!this.fits(slot, stack)) {
            return stack;
        }
        ItemStack existing = this.slots.get(slot);
        if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, stack)) {
            return stack;
        }
        int limit = Math.min(stack.getMaxStackSize(), this.getSlotLimit(slot));
        int room = limit - existing.getCount();
        if (room <= 0) {
            return stack;
        }
        int moved = Math.min(room, stack.getCount());
        ItemStack remainder = stack.copy();
        remainder.shrink(moved);
        if (!simulate) {
            if (existing.isEmpty()) {
                ItemStack inserted = stack.copy();
                inserted.setCount(moved);
                this.slots.set(slot, inserted);
            } else {
                existing.grow(moved);
            }
            this.craft();
            this.changed.run();
        }
        return remainder;
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0 || slot < 0 || slot >= this.slots.size()) {
            return ItemStack.EMPTY;
        }
        ItemStack existing = this.slots.get(slot);
        if (existing.isEmpty()) {
            return ItemStack.EMPTY;
        }
        int moved = Math.min(amount, existing.getCount());
        ItemStack extracted = existing.copy();
        extracted.setCount(moved);
        if (!simulate) {
            existing.shrink(moved);
            if (existing.isEmpty()) {
                this.slots.set(slot, ItemStack.EMPTY);
            }
            this.changed.run();
            if (slot >= INPUTS) {
                this.craft();
            }
        }
        return extracted;
    }

    @Override
    public int getSlotLimit(int slot) {
        return 64;
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        return slot >= 0 && slot < INPUTS && this.fits(slot, stack);
    }

    public boolean isEmpty() {
        for (ItemStack stack : this.slots) {
            if (!stack.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    public List<ItemStack> drain() {
        List<ItemStack> drained = new ArrayList<>();
        for (int slot = 0; slot < this.slots.size(); slot++) {
            if (!this.slots.get(slot).isEmpty()) {
                drained.add(this.slots.get(slot));
            }
            this.slots.set(slot, ItemStack.EMPTY);
        }
        return drained;
    }

    public void save(CompoundTag tag, Provider registries) {
        if (this.isEmpty()) {
            return;
        }
        CompoundTag bench = new CompoundTag();
        ContainerHelper.saveAllItems(bench, this.slots, true, registries);
        tag.put("bench", bench);
    }

    public void load(CompoundTag tag, Provider registries) {
        this.slots.clear();
        if (tag.contains("bench", 10)) {
            ContainerHelper.loadAllItems(tag.getCompound("bench"), this.slots, registries);
        }
    }

    public static boolean isTable(@Nullable BlockState state) {
        return state != null && state.getBlock() instanceof SmithingTableBlock;
    }
}
