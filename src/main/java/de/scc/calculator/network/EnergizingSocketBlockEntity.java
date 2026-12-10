package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.platform.storage.SccTransactions;
import de.scc.calculator.registry.SccBlockEntities;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.item.InventoryStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import team.reborn.energy.api.EnergyStorage;
import team.reborn.energy.api.base.SimpleEnergyStorage;

/**
 * Fabric port of the Energizing Socket.
 *
 * <p>The original socket was a Powah bridge: eight Energizing Rods set the
 * transfer rate and capacity, and the orb above was charged from the SCC power
 * grid. Powah is not part of this port, so the socket keeps the same machine
 * contract with the Fabric Energy API instead: the eight slots hold any item
 * that exposes {@link EnergyStorage#ITEM}, the socket charges them from the SCC
 * network and also pushes energy into an energy-capable block above. The
 * buffer is transactional and input-only from the outside; the state machine
 * (no rods / no power / warm-up / charging / idle) and beam flag mirror the
 * original.</p>
 */
public final class EnergizingSocketBlockEntity extends SccNetworkBlockEntity implements SccPowerGrid.Consumer {
    public static final int SLOTS = 8;
    public static final int WARMUP = 20;
    public static final int STATE_NO_RODS = 0;
    public static final int STATE_NO_ORB = 1;
    public static final int STATE_IDLE = 2;
    public static final int STATE_NO_POWER = 3;
    public static final int STATE_WARMUP = 4;
    public static final int STATE_CHARGING = 5;

    public static final long CAPACITY = 64_000L;
    public static final long MAX_TRANSFER = 4_000L;
    public static final long RATE_PER_SLOT = 500L;

    private final SccItemStackHandler rods = new SccItemStackHandler(SLOTS) {
        @Override protected void onContentsChanged(int slot) {
            EnergizingSocketBlockEntity.this.rodsChanged = true;
            EnergizingSocketBlockEntity.this.setChanged();
            EnergizingSocketBlockEntity.this.sync();
        }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return chargeable(stack);
        }
        @Override public int getSlotLimit(int slot) { return 1; }
    };
    private final RodContainer rodContainer = new RodContainer();
    private final InventoryStorage rodStorage = InventoryStorage.of(rodContainer, null);
    private final SimpleEnergyStorage energy = new SimpleEnergyStorage(CAPACITY, MAX_TRANSFER, MAX_TRANSFER) {
        @Override protected void onFinalCommit() {
            EnergizingSocketBlockEntity.this.setChanged();
        }
    };
    private final EnergyStorage input = new InputEnergy();
    private final Storage<ItemVariant> automation = new AutomationStorage();

    private int warm;
    private int timer;
    private boolean rodsChanged = true;
    private long rate;
    private int rodCount;
    private int state = STATE_NO_RODS;
    private boolean beaming;
    private int beamHold;
    private long lastSyncedEnergy = -1L;

    public EnergizingSocketBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SCC_ENERGIZING_SOCKET.get(), pos, state);
    }

    public SccItemStackHandler rods() { return rods; }
    public Container rodContainer() { return rodContainer; }
    public Storage<ItemVariant> automationStorage() { return automation; }
    public EnergyStorage energyStorage() { return input; }
    public long energy() { return energy.amount; }
    public long capacity() { return CAPACITY; }
    public int rodCount() { recomputeIfNeeded(); return rodCount; }
    public long rate() { recomputeIfNeeded(); return rate; }
    public int state() { return state; }
    public boolean beaming() { return beaming; }

    /** Original EnergizingSocket power group: machines. */
    @Override
    public String powerGroup() {
        return SccPowerGrid.MACHINES;
    }

    public static boolean chargeable(ItemStack stack) {
        return !stack.isEmpty()
                && EnergyStorage.ITEM.find(stack, ContainerItemContext.withConstant(stack)) != null;
    }

    private void recomputeIfNeeded() {
        if (rodsChanged && (level == null || !level.isClientSide)) recompute();
    }

    private void recompute() {
        rodsChanged = false;
        long newRate = 0L;
        int count = 0;
        for (int i = 0; i < SLOTS; i++) {
            ItemStack stack = rods.getStackInSlot(i);
            if (!chargeable(stack)) continue;
            count++;
            newRate = saturatedAdd(newRate, RATE_PER_SLOT);
        }
        rate = Math.min(MAX_TRANSFER, newRate);
        rodCount = count;
    }

    private static long saturatedAdd(long left, long right) {
        long result = left + right;
        return result < 0L ? Long.MAX_VALUE : result;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  EnergizingSocketBlockEntity socket) {
        if (level.isClientSide) return;
        if (++socket.timer % 20 == 0) socket.rodsChanged = true;
        socket.recomputeIfNeeded();

        SccNetworkView network = SccNetworkCache.view(level, pos);
        long room = CAPACITY - socket.energy.amount;
        if (room > 0L && socket.rate > 0L && network.online()) {
            try (Transaction transaction = SccTransactions.open()) {
                long drawn = network.energyTransferStorage().extract(
                        Math.min(room, socket.rate), transaction);
                if (drawn > 0L) transaction.commit();
                socket.energy.amount += drawn;
            }
        }

        EnergyStorage above = level.isLoaded(pos.above())
                ? EnergyStorage.SIDED.find(level, pos.above(), Direction.DOWN) : null;
        boolean charged = false;
        int nextState;
        if (socket.rodCount == 0 || socket.rate <= 0L) {
            socket.warm = 0;
            nextState = STATE_NO_RODS;
        } else if (socket.energy.amount <= 0L && !network.online()) {
            nextState = STATE_NO_POWER;
        } else {
            boolean hasWork = above != null || socket.hasChargeRoom();
            if (hasWork) socket.warm = Math.min(WARMUP, socket.warm + 1);
            else socket.warm = Math.max(0, socket.warm - 1);

            if (socket.warm >= WARMUP) {
                charged |= socket.pushToAbove(above);
                charged |= socket.chargeItems();
            }
            if (socket.warm < WARMUP) nextState = above == null ? STATE_NO_ORB : STATE_WARMUP;
            else nextState = charged ? STATE_CHARGING : STATE_IDLE;
        }

        if (charged) socket.beamHold = 10;
        else if (socket.beamHold > 0) socket.beamHold--;

        boolean nextBeam = socket.beamHold > 0;
        boolean changed = nextBeam != socket.beaming || nextState != socket.state;
        socket.beaming = nextBeam;
        socket.state = nextState;
        if (socket.timer % 20 == 0 && socket.energy.amount != socket.lastSyncedEnergy) changed = true;
        if (changed) {
            socket.lastSyncedEnergy = socket.energy.amount;
            socket.sync();
        }
    }

    private boolean hasChargeRoom() {
        for (int i = 0; i < SLOTS; i++) {
            ItemStack stack = rods.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            EnergyStorage storage = EnergyStorage.ITEM.find(stack, ContainerItemContext.withConstant(stack));
            if (storage != null && storage.supportsInsertion()
                    && storage.getAmount() < storage.getCapacity()) return true;
        }
        return false;
    }

    private boolean pushToAbove(@Nullable EnergyStorage above) {
        if (above == null || !above.supportsInsertion() || energy.amount <= 0L) return false;
        try (Transaction transaction = SccTransactions.open()) {
            long moved = above.insert(Math.min(energy.amount, rate), transaction);
            if (moved <= 0L) return false;
            long taken = energy.extract(moved, transaction);
            if (taken != moved) return false;
            transaction.commit();
            return true;
        }
    }

    private boolean chargeItems() {
        boolean charged = false;
        for (int i = 0; i < SLOTS && energy.amount > 0L; i++) {
            ItemStack stack = rods.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            ContainerItemContext context = ContainerItemContext.ofSingleSlot(rodStorage.getSlot(i));
            EnergyStorage storage = context.find(EnergyStorage.ITEM);
            if (storage == null || !storage.supportsInsertion()) continue;
            try (Transaction transaction = SccTransactions.open()) {
                long moved = storage.insert(Math.min(energy.amount, RATE_PER_SLOT), transaction);
                if (moved <= 0L) continue;
                long taken = energy.extract(moved, transaction);
                if (taken != moved) continue;
                transaction.commit();
                charged = true;
            }
        }
        return charged;
    }

    public void dropRods(Level level, BlockPos pos) {
        for (int i = 0; i < SLOTS; i++) {
            ItemStack stack = rods.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            net.minecraft.world.level.block.Block.popResource(level, pos, stack.copy());
            rods.setStackInSlot(i, ItemStack.EMPTY);
        }
    }

    @Nullable
    public static EnergizingSocketBlockEntity at(@Nullable net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return level != null && level.getBlockEntity(pos) instanceof EnergizingSocketBlockEntity socket ? socket : null;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Rods", rods.serializeNBT(registries));
        tag.putLong("SocketFE", energy.amount);
        tag.putInt("SocketWarm", warm);
        tag.putInt("SocketState", state);
        tag.putBoolean("SocketBeam", beaming);
        tag.putLong("SocketRate", rate);
        tag.putLong("SocketCap", CAPACITY);
        tag.putInt("SocketRods", rodCount);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Rods")) rods.deserializeNBT(registries, tag.getCompound("Rods"));
        energy.amount = Math.max(0L, Math.min(CAPACITY, tag.getLong("SocketFE")));
        warm = Math.max(0, Math.min(WARMUP, tag.getInt("SocketWarm")));
        state = tag.getInt("SocketState");
        beaming = tag.getBoolean("SocketBeam");
        rate = Math.max(0L, tag.getLong("SocketRate"));
        rodCount = tag.getInt("SocketRods");
        rodsChanged = true;
        timer = 0;
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** Input-only view of the buffer for cables and external machines. */
    private final class InputEnergy implements EnergyStorage {
        @Override public long insert(long maxAmount, TransactionContext transaction) {
            return energy.insert(maxAmount, transaction);
        }
        @Override public long extract(long maxAmount, TransactionContext transaction) { return 0L; }
        @Override public long getAmount() { return energy.amount; }
        @Override public long getCapacity() { return CAPACITY; }
        @Override public boolean supportsExtraction() { return false; }
    }

    /** Insert-only automation view: pipes may fill the rod slots, never pull them. */
    private final class AutomationStorage implements Storage<ItemVariant> {
        @Override
        public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            if (resource == null || resource.isBlank() || maxAmount <= 0L) return 0L;
            long inserted = 0L;
            for (int i = 0; i < SLOTS && inserted < maxAmount; i++) {
                inserted += rodStorage.getSlot(i).insert(resource, maxAmount - inserted, transaction);
            }
            return inserted;
        }

        @Override
        public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            return 0L;
        }

        @Override
        public java.util.Iterator<StorageView<ItemVariant>> iterator() {
            java.util.List<StorageView<ItemVariant>> views = new java.util.ArrayList<>(SLOTS);
            for (int i = 0; i < SLOTS; i++) views.add(new RodView(i));
            return views.iterator();
        }

        private final class RodView implements StorageView<ItemVariant> {
            private final int index;
            private RodView(int index) { this.index = index; }
            @Override public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) { return 0L; }
            @Override public boolean isResourceBlank() { return rods.getStackInSlot(index).isEmpty(); }
            @Override public ItemVariant getResource() {
                ItemStack stack = rods.getStackInSlot(index);
                return stack.isEmpty() ? ItemVariant.blank() : ItemVariant.of(stack);
            }
            @Override public long getAmount() { return rods.getStackInSlot(index).getCount(); }
            @Override public long getCapacity() { return 1L; }
        }
    }

    /** Menu-facing container over the eight rod slots. */
    private final class RodContainer implements Container {
        @Override public int getContainerSize() { return SLOTS; }
        @Override public boolean isEmpty() {
            for (int i = 0; i < SLOTS; i++) if (!rods.getStackInSlot(i).isEmpty()) return false;
            return true;
        }
        @Override public ItemStack getItem(int slot) { return rods.getStackInSlot(slot); }
        @Override public ItemStack removeItem(int slot, int amount) { return rods.extractItem(slot, amount, false); }
        @Override public ItemStack removeItemNoUpdate(int slot) {
            ItemStack stack = rods.getStackInSlot(slot);
            rods.setStackInSlot(slot, ItemStack.EMPTY);
            return stack;
        }
        @Override public void setItem(int slot, ItemStack stack) { rods.setStackInSlot(slot, stack); }
        @Override public void setChanged() { EnergizingSocketBlockEntity.this.setChanged(); }
        @Override public boolean stillValid(Player player) { return true; }
        @Override public void clearContent() {
            for (int i = 0; i < SLOTS; i++) rods.setStackInSlot(i, ItemStack.EMPTY);
        }
        @Override public int getMaxStackSize() { return 1; }
        @Override public boolean canPlaceItem(int slot, ItemStack stack) { return chargeable(stack); }
    }
}
