package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccItemHandler;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.SlottedStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.StoragePreconditions;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleSlotStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;

/**
 * Composter automation of the Processing Calculator.
 *
 * <p>Ported from SCC 1.7.1 {@code ComposterStation}. Slot 0 feeds anything
 * compostable into the composter one item at a time; slot 1 exposes the bone
 * meal once the composter is full. The two slots behave exactly like the
 * original: nothing can be pulled out of the input and nothing can be pushed
 * into the output.</p>
 *
 * <p><b>Adaptations:</b> NeoForge's {@code IItemHandler} becomes
 * {@link SccItemHandler} (the port's loader-neutral equivalent). Since the
 * Processing Calculator pipeline drives machines through
 * {@link ProcessingCalculatorMachine}, the same slots are additionally
 * exposed as a transactional Fabric {@link SlottedStorage} via
 * {@link #storage()}. Unlike the original handler, the storage view can only
 * perform real work on the server, because it mutates the world; simulated
 * calls mutate and roll back through {@link SnapshotParticipant}. The
 * compostable check reads {@code ComposterBlock.COMPOSTABLES}, the same table
 * vanilla's {@code ComposterBlock.getValue} reads - the field is what the rest
 * of this port already uses.</p>
 */
public final class ComposterStation implements SccItemHandler {
    public static final int INPUT = 0;
    public static final int OUTPUT = 1;
    private static final int READY = 8;
    private static final int MAX_LEVEL = 7;

    private final Supplier<Level> level;
    private final Supplier<BlockPos> pos;
    private final List<Slot> slots = List.of(new Slot(INPUT), new Slot(OUTPUT));
    private final SlottedStorage<ItemVariant> storage = new StationStorage();

    public ComposterStation(Supplier<Level> level, Supplier<BlockPos> pos) {
        this.level = level;
        this.pos = pos;
    }

    public static boolean isComposter(@Nullable BlockState state) {
        return state != null && state.getBlock() instanceof ComposterBlock
                && state.hasProperty(ComposterBlock.LEVEL);
    }

    public static boolean compostable(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && ComposterBlock.COMPOSTABLES.getFloat(stack.getItem()) > 0.0F;
    }

    @Nullable
    private BlockState state() {
        Level level = this.level.get();
        if (level == null) return null;
        BlockPos pos = this.pos.get();
        if (!level.isLoaded(pos)) return null;
        BlockState state = level.getBlockState(pos);
        return isComposter(state) ? state : null;
    }

    private int fill() {
        BlockState state = state();
        return state == null ? -1 : state.getValue(ComposterBlock.LEVEL);
    }

    /** The same two slots as a transactional Fabric storage. */
    public SlottedStorage<ItemVariant> storage() {
        return storage;
    }

    // ---------------------------------------------------------------- SccItemHandler

    @Override public int getSlots() {
        return 2;
    }

    @Override public ItemStack getStackInSlot(int slot) {
        return slot == OUTPUT && fill() == READY ? new ItemStack(Items.BONE_MEAL) : ItemStack.EMPTY;
    }

    @Override public void setStackInSlot(int slot, ItemStack stack) {
        // The original was a plain IItemHandler, never IItemHandlerModifiable.
        throw new UnsupportedOperationException("Composter station only supports validated insert/extract");
    }

    @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        Slot target = slot(slot);
        if (target == null) return stack;
        try (Transaction transaction = SccTransactions.open()) {
            long inserted = target.insert(ItemVariant.of(stack), stack.getCount(), transaction);
            if (!simulate) transaction.commit();
            return inserted <= 0L ? stack : stack.copyWithCount(stack.getCount() - (int) inserted);
        }
    }

    @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0) return ItemStack.EMPTY;
        Slot target = slot(slot);
        if (target == null) return ItemStack.EMPTY;
        try (Transaction transaction = SccTransactions.open()) {
            long extracted = target.extract(ItemVariant.of(new ItemStack(Items.BONE_MEAL)),
                    amount, transaction);
            if (!simulate) transaction.commit();
            return extracted <= 0L ? ItemStack.EMPTY : new ItemStack(Items.BONE_MEAL, (int) extracted);
        }
    }

    @Override public int getSlotLimit(int slot) {
        return slot == INPUT ? 64 : 1;
    }

    @Override public boolean isItemValid(int slot, ItemStack stack) {
        return slot == INPUT && compostable(stack);
    }

    @Nullable
    private Slot slot(int slot) {
        return slot == INPUT ? slots.get(INPUT) : slot == OUTPUT ? slots.get(OUTPUT) : null;
    }

    // ------------------------------------------------------------ Fabric storage

    /**
     * One slot of the station. Mutations of the composter are world mutations, so
     * the slot is a {@link SnapshotParticipant}: a rolled-back transaction (or a
     * simulated call, which never commits) restores the previous block state.
     */
    private final class Slot extends SnapshotParticipant<SlotSnapshot>
            implements SingleSlotStorage<ItemVariant> {
        private final int index;
        private int pendingEvent = -1;
        private boolean pendingEmpty;

        private Slot(int index) {
            this.index = index;
        }

        @Override
        public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            StoragePreconditions.notBlankNotNegative(resource, maxAmount);
            if (index != INPUT || maxAmount <= 0L) return 0L;
            ItemStack stack = resource.toStack(1);
            if (!compostable(stack)) return 0L;
            BlockState state = state();
            if (state == null || state.getValue(ComposterBlock.LEVEL) >= MAX_LEVEL) return 0L;
            Level level = ComposterStation.this.level.get();
            if (!(level instanceof ServerLevel server)) return 0L;
            BlockPos pos = ComposterStation.this.pos.get();
            updateSnapshots(transaction);
            BlockState next = ComposterBlock.insertItem(null, state, server, stack, pos);
            pendingEvent = Math.max(pendingEvent, next != state ? 1 : 0);
            return 1L;
        }

        @Override
        public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            StoragePreconditions.notBlankNotNegative(resource, maxAmount);
            if (index != OUTPUT || maxAmount <= 0L
                    || !resource.matches(new ItemStack(Items.BONE_MEAL))) return 0L;
            BlockState state = state();
            if (state == null || state.getValue(ComposterBlock.LEVEL) != READY) return 0L;
            Level level = ComposterStation.this.level.get();
            if (!(level instanceof ServerLevel server)) return 0L;
            BlockPos pos = ComposterStation.this.pos.get();
            updateSnapshots(transaction);
            server.setBlock(pos, state.setValue(ComposterBlock.LEVEL, 0), 3);
            pendingEmpty = true;
            return 1L;
        }

        @Override public ItemVariant getResource() {
            return index == OUTPUT && fill() == READY
                    ? ItemVariant.of(new ItemStack(Items.BONE_MEAL)) : ItemVariant.blank();
        }

        @Override public long getAmount() {
            return index == OUTPUT && fill() == READY ? 1L : 0L;
        }

        @Override public long getCapacity() {
            return index == INPUT ? 64L : 1L;
        }

        @Override public boolean isResourceBlank() {
            return getResource().isBlank();
        }

        @Override protected SlotSnapshot createSnapshot() {
            return new SlotSnapshot(state(), pendingEvent, pendingEmpty);
        }

        @Override protected void readSnapshot(SlotSnapshot snapshot) {
            if (snapshot.state() != null) {
                Level level = ComposterStation.this.level.get();
                if (level != null) level.setBlock(ComposterStation.this.pos.get(), snapshot.state(), 3);
            }
            pendingEvent = snapshot.event();
            pendingEmpty = snapshot.empty();
        }

        @Override protected void onFinalCommit() {
            Level level = ComposterStation.this.level.get();
            BlockPos pos = ComposterStation.this.pos.get();
            if (level != null && pendingEvent >= 0) level.levelEvent(1500, pos, pendingEvent);
            if (level != null && pendingEmpty) {
                level.gameEvent(GameEvent.BLOCK_CHANGE, pos,
                        GameEvent.Context.of(null, level.getBlockState(pos)));
                level.playSound(null, pos, SoundEvents.COMPOSTER_EMPTY, SoundSource.BLOCKS, 1.0F, 1.0F);
            }
            pendingEvent = -1;
            pendingEmpty = false;
        }
    }

    private record SlotSnapshot(@Nullable BlockState state, int event, boolean empty) {
    }

    private final class StationStorage implements SlottedStorage<ItemVariant> {
        @Override public int getSlotCount() {
            return slots.size();
        }

        @Override public SingleSlotStorage<ItemVariant> getSlot(int slot) {
            return slots.get(slot);
        }

        @Override
        public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            StoragePreconditions.notBlankNotNegative(resource, maxAmount);
            long inserted = 0L;
            for (Slot slot : slots) {
                inserted += slot.insert(resource, maxAmount - inserted, transaction);
                if (inserted >= maxAmount) break;
            }
            return inserted;
        }

        @Override
        public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            StoragePreconditions.notBlankNotNegative(resource, maxAmount);
            long extracted = 0L;
            for (Slot slot : slots) {
                extracted += slot.extract(resource, maxAmount - extracted, transaction);
                if (extracted >= maxAmount) break;
            }
            return extracted;
        }

        @Override public Iterator<StorageView<ItemVariant>> iterator() {
            List<StorageView<ItemVariant>> views = new ArrayList<>(slots.size());
            views.addAll(slots);
            return views.iterator();
        }
    }
}
