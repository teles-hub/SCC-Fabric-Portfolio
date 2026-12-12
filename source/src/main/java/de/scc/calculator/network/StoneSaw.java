package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.storage.SccItemHandler;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.item.base.SingleStackStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.SlottedStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleSlotStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleItemRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Internal "saw" machine of the Processing Calculator: one input slot and six
 * output slots, cutting the input on demand into the wanted output.
 *
 * <p>This is a faithful port of SCC 1.7.1 {@code StoneSaw}. The original
 * implemented NeoForge's {@code IItemHandler}; the Fabric port has no NeoForge
 * capability, so the slot contract is kept as {@link SccItemHandler} and the
 * same seven slots are exposed transactionally as a
 * {@link SlottedStorage} through {@link #storage()} (the same bridge pattern
 * used by the port's {@code ChiselStation}). Only the input slot accepts
 * insertions and the input cannot be pulled out while a cut of it is pending.</p>
 *
 * <p>The original also recognised the optional Sawmill mod by its
 * {@code sawmill:sawmill} block and {@code sawmill:woodcutting} recipe type.
 * The Fabric port has no Sawmill integration, so those lookups stay purely
 * registry-ID based: when the mod is absent the saw behaves exactly like a
 * vanilla stonecutter, and nothing links against Sawmill classes.</p>
 *
 * <p>As in the original, {@link #nudge()} must be called from the server tick
 * while the saw exists. Direct {@link SccItemHandler} mutations also cut
 * synchronously, but mutations made through {@link #storage()} only mark the
 * block entity dirty; the next {@code nudge()} performs the cut.</p>
 */
public final class StoneSaw implements SccItemHandler {
    private static final int INPUT = 0;
    private static final int OUTPUTS = 6;
    private static final ResourceLocation SAWMILL = ResourceLocation.fromNamespaceAndPath("sawmill", "sawmill");
    private static final ResourceLocation WOODCUTTING = ResourceLocation.fromNamespaceAndPath("sawmill", "woodcutting");
    private static final Map<Class<?>, Optional<Method>> INPUT_COUNT = new ConcurrentHashMap<>();

    private final NonNullList<ItemStack> slots = NonNullList.withSize(1 + OUTPUTS, ItemStack.EMPTY);
    private final List<Slot> slotViews = new ArrayList<>(1 + OUTPUTS);
    private final Supplier<Level> level;
    private final Supplier<StackKey> wanted;
    private final Runnable changed;
    @Nullable private RecipeHolder<? extends SingleItemRecipe> cached;
    @Nullable private Item cachedFor;
    @Nullable private StackKey cachedWanted;
    @Nullable private SawStorage storage;
    private boolean sawmill;

    public StoneSaw(Supplier<Level> level, Supplier<StackKey> wanted, Runnable changed) {
        this.level = level;
        this.wanted = wanted;
        this.changed = changed;
        for (int slot = 0; slot < this.slots.size(); slot++) this.slotViews.add(new Slot(slot));
    }

    /** True for a vanilla stonecutter or for the optional Sawmill block. */
    public static boolean isSaw(@Nullable BlockState state) {
        return state != null && (state.getBlock() instanceof StonecutterBlock || isSawmill(state));
    }

    private static boolean isSawmill(BlockState state) {
        return SAWMILL.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    /** Rebinds the saw to the station in front, dropping cached recipes when the kind changes. */
    public StoneSaw at(BlockState state) {
        boolean next = isSawmill(state);
        if (next != this.sawmill) {
            this.sawmill = next;
            this.cached = null;
            this.cachedFor = null;
            this.cachedWanted = null;
        }
        return this;
    }

    /** Transactional Fabric view over the seven slots, for the processing pipeline. */
    public SlottedStorage<ItemVariant> storage() {
        if (this.storage == null) this.storage = new SawStorage();
        return this.storage;
    }

    @SuppressWarnings("unchecked")
    private List<RecipeHolder<? extends SingleItemRecipe>> recipes() {
        Level world = this.level.get();
        if (world == null) return List.of();

        List<RecipeHolder<? extends SingleItemRecipe>> stonecutting = new ArrayList<>();
        stonecutting.addAll(world.getRecipeManager().getAllRecipesFor(RecipeType.STONECUTTING));
        if (!this.sawmill) return stonecutting;

        RecipeType<?> woodcutting = BuiltInRegistries.RECIPE_TYPE.get(WOODCUTTING);
        if (woodcutting == null) return stonecutting;

        List<RecipeHolder<? extends SingleItemRecipe>> sawmillRecipes = new ArrayList<>();
        for (RecipeHolder<?> holder : world.getRecipeManager().getRecipes()) {
            if (holder.value().getType() == woodcutting && holder.value() instanceof SingleItemRecipe) {
                sawmillRecipes.add((RecipeHolder<? extends SingleItemRecipe>) holder);
            }
        }
        sawmillRecipes.addAll(stonecutting);
        return sawmillRecipes;
    }

    /**
     * How many input items one cut consumes. Stonecutting is always one; other
     * single-item recipe types may expose a {@code getInputCount()} method,
     * which is read reflectively exactly like the original did.
     */
    static int inputCount(SingleItemRecipe recipe) {
        if (recipe.getType() == RecipeType.STONECUTTING) return 1;
        Optional<Method> method = INPUT_COUNT.computeIfAbsent(recipe.getClass(), type -> {
            try {
                return Optional.of(type.getMethod("getInputCount"));
            } catch (ReflectiveOperationException missing) {
                return Optional.empty();
            }
        });
        if (method.isEmpty()) return 1;
        try {
            return Math.max(1, ((Number) method.get().invoke(recipe)).intValue());
        } catch (ReflectiveOperationException | RuntimeException error) {
            return 1;
        }
    }

    @Nullable
    private RecipeHolder<? extends SingleItemRecipe> recipeFor(ItemStack stack) {
        StackKey target = this.wanted.get();
        if (target == null || stack.isEmpty()) return null;
        Level world = this.level.get();
        if (world == null) return null;

        if (this.cached != null && stack.getItem() == this.cachedFor && target.equals(this.cachedWanted)) {
            return this.cached;
        }
        this.cached = null;
        this.cachedFor = stack.getItem();
        this.cachedWanted = target;
        SingleRecipeInput input = new SingleRecipeInput(stack.copyWithCount(Math.max(64, stack.getCount())));

        for (RecipeHolder<? extends SingleItemRecipe> holder : recipes()) {
            SingleItemRecipe recipe = holder.value();
            if (!recipe.matches(input, world)) continue;
            ItemStack result = recipe.assemble(input, world.registryAccess());
            if (!result.isEmpty() && target.equals(StackKey.of(result))) {
                this.cached = holder;
                return holder;
            }
        }
        return null;
    }

    private void cut() {
        Level world = this.level.get();
        if (world == null) return;
        for (int round = 0; round < 64; round++) {
            ItemStack input = this.slots.get(INPUT);
            if (input.isEmpty()) return;

            RecipeHolder<? extends SingleItemRecipe> holder = recipeFor(input);
            if (holder == null) return;

            int count = inputCount(holder.value());
            if (input.getCount() < count) return;

            SingleRecipeInput recipeInput = new SingleRecipeInput(input);
            ItemStack result = holder.value().assemble(recipeInput, world.registryAccess()).copy();
            if (result.isEmpty()) return;
            if (!store(result, true)) return;

            store(result, false);
            input.shrink(count);
            if (input.isEmpty()) this.slots.set(INPUT, ItemStack.EMPTY);
            this.changed.run();
        }
    }

    private boolean store(ItemStack stack, boolean simulate) {
        int remaining = stack.getCount();
        for (int slot = 1; slot < this.slots.size() && remaining > 0; slot++) {
            ItemStack current = this.slots.get(slot);
            if (current.isEmpty()) {
                if (!simulate) this.slots.set(slot, stack.copyWithCount(remaining));
                remaining = 0;
                break;
            }
            if (ItemStack.isSameItemSameComponents(current, stack)) {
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

    @Override public int getSlots() {
        return this.slots.size();
    }

    @Override public ItemStack getStackInSlot(int slot) {
        return slot >= 0 && slot < this.slots.size() ? this.slots.get(slot) : ItemStack.EMPTY;
    }

    @Override public void setStackInSlot(int slot, ItemStack stack) {
        if (slot < 0 || slot >= this.slots.size()) return;
        this.slots.set(slot, stack == null ? ItemStack.EMPTY : stack);
        this.changed.run();
        if (slot == INPUT) this.cut();
    }

    @Override public int getSlotLimit(int slot) {
        return 64;
    }

    @Override public boolean isItemValid(int slot, ItemStack stack) {
        return slot == INPUT && stack != null && !stack.isEmpty();
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (slot != INPUT || stack == null || stack.isEmpty()) return stack;
        ItemStack current = this.slots.get(INPUT);
        if (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, stack)) return stack;

        int room = Math.min(64, stack.getMaxStackSize()) - current.getCount();
        if (room <= 0) return stack;
        int moved = Math.min(room, stack.getCount());
        if (!simulate) {
            if (current.isEmpty()) this.slots.set(INPUT, stack.copyWithCount(moved));
            else current.grow(moved);
            this.changed.run();
            this.cut();
        }
        return moved >= stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - moved);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0 || slot < 0 || slot >= this.slots.size()) return ItemStack.EMPTY;
        if (slot == INPUT && recipeFor(this.slots.get(INPUT)) != null) return ItemStack.EMPTY;

        ItemStack current = this.slots.get(slot);
        if (current.isEmpty()) return ItemStack.EMPTY;
        int moved = Math.min(amount, current.getCount());
        ItemStack result = current.copyWithCount(moved);
        if (!simulate) {
            current.shrink(moved);
            if (current.isEmpty()) this.slots.set(slot, ItemStack.EMPTY);
            this.changed.run();
            if (slot != INPUT) this.cut();
        }
        return result;
    }

    public List<ItemStack> drain() {
        List<ItemStack> drained = new ArrayList<>();
        for (int slot = 0; slot < this.slots.size(); slot++) {
            ItemStack stack = this.slots.get(slot);
            if (stack.isEmpty()) continue;
            drained.add(stack.copy());
            this.slots.set(slot, ItemStack.EMPTY);
        }
        return drained;
    }

    public void nudge() {
        this.cut();
    }

    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        boolean empty = true;
        for (ItemStack stack : this.slots) {
            if (!stack.isEmpty()) {
                empty = false;
                break;
            }
        }
        if (empty) return;
        CompoundTag saw = new CompoundTag();
        ContainerHelper.saveAllItems(saw, this.slots, true, registries);
        tag.put("saw", saw);
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        this.slots.clear();
        if (tag.contains("saw", 10)) {
            ContainerHelper.loadAllItems(tag.getCompound("saw"), this.slots, registries);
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
            return index != INPUT || recipeFor(slots.get(INPUT)) == null;
        }

        @Override protected int getCapacity(ItemVariant variant) {
            if (variant.isBlank()) return 64;
            return Math.min(64, variant.toStack().getMaxStackSize());
        }

        @Override protected void onFinalCommit() {
            // Cutting is not started inside the closing callback: the next tick's
            // nudge() performs it, exactly like the original server tick did.
            if (changed != null) changed.run();
        }
    }

    private final class SawStorage implements SlottedStorage<ItemVariant> {
        @Override public int getSlotCount() {
            return slotViews.size();
        }

        @Override public SingleSlotStorage<ItemVariant> getSlot(int slot) {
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

        @Override public Iterator<StorageView<ItemVariant>> iterator() {
            List<StorageView<ItemVariant>> views = new ArrayList<>(slotViews.size());
            views.addAll(slotViews);
            return views.iterator();
        }
    }
}
