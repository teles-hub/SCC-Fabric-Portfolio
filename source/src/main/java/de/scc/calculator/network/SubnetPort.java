package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.storage.SccFluidHandler;
import de.scc.calculator.platform.storage.SccFluidStack;
import de.scc.calculator.platform.storage.SccItemHandler;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Subnet bridge: exposes the network reachable through an {@link InterfaceBlockEntity}
 * to the storage connector that faces it, so a connector can see the remote subnet
 * as if it were the adjacent inventory/tank.
 *
 * <p>Fabric adaptations from SCC 1.7.1:</p>
 * <ul>
 *   <li>{@code BridgeGuard} has no equivalent in this port, so a private
 *       {@link Bridge} reentrancy counter with the same depth/outward semantics is
 *       nested here. It stops the outward bridge query from recursing into itself.</li>
 *   <li>{@code NetworkView} is {@link SccNetworkView}; {@code InterfaceBlockEntity.network()}
 *       is {@code networkView()} (package-private in the port).</li>
 *   <li>{@code NetworkView.Site(level, pos)} has no port type: the self-reference check
 *       uses {@code view.nodes().contains(pos)} on the same level, and {@link #keyOf}
 *       returns a vanilla {@link GlobalPos} of the first controller.</li>
 *   <li>{@code TerminalBlockEntity.Entry} rows have no port type: the item view is built
 *       from {@link SccNetworkView#stockLookup(long, int)} keyed by {@link StackKey},
 *       keeping the original filters (no fluid/chemical rows, no {@code SubstanceItem}).</li>
 *   <li>{@code IFluidHandler}/{@code IItemHandler} become the project's
 *       {@link SccFluidHandler}/{@link SccItemHandler} (mB) plus the Fabric Transfer
 *       {@link Storage} contract (droplets), so the connector can expose them either way.</li>
 *   <li>{@code FluidAction} becomes the {@code simulate} flag. Sub-mB droplet remainders
 *       are returned to the network after a drain so no fluid is lost in the conversion.</li>
 * </ul>
 */
public final class SubnetPort {
    private SubnetPort() {
    }

    public static boolean edge(@Nullable BlockEntity first, Direction side, @Nullable BlockEntity second) {
        if (first instanceof InterfaceBlockEntity) {
            return faces(second, side.getOpposite());
        }
        return second instanceof InterfaceBlockEntity && faces(first, side);
    }

    private static boolean faces(@Nullable BlockEntity entity, Direction side) {
        return entity instanceof SccCableBusBlockEntity bus ? port(bus.part(side), side) : port(entity, side);
    }

    private static boolean port(@Nullable BlockEntity entity, Direction side) {
        if (entity instanceof SccStorageConnectorBlockEntity connector) {
            return !(connector instanceof SccStorageBlockEntity)
                    && !(connector instanceof CreativeStorageBlockEntity)
                    && connector.facing() == side;
        }
        return entity instanceof TransferCalculatorBlockEntity transfer && transfer.facing() == side;
    }

    @Nullable
    static SccNetworkView remote(SccStorageConnectorBlockEntity connector, InterfaceBlockEntity iface) {
        Level level = connector.getLevel();
        if (level == null || level.isClientSide || iface.isRemoved()) return null;
        if (Bridge.busy()) return null;

        SccNetworkView view;
        Bridge.enterOutward();
        try {
            view = iface.networkView();
        } finally {
            Bridge.leaveOutward();
        }

        if (!view.online() || view.storages().isEmpty()) return null;
        if (sameSite(view, level, connector.getBlockPos())) return null;
        return SccSecurity.mayId(iface.placedBy(), view, SccSecurity.Right.TAKE) ? view : null;
    }

    /** Port substitute for {@code NetworkView.sites().contains(new Site(level, pos))}. */
    private static boolean sameSite(SccNetworkView view, Level level, BlockPos pos) {
        return view.level() == level && view.nodes().contains(pos);
    }

    @Nullable
    static Object keyOf(@Nullable SccNetworkView view) {
        if (view == null) return null;
        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        if (controllers.isEmpty()) return null;
        CalculatorControllerBlockEntity controller = controllers.get(0);
        Level level = controller.getLevel();
        return level == null ? null : GlobalPos.of(level.dimension(), controller.getBlockPos());
    }

    /** Reentrancy guard matching the original {@code BridgeGuard} depth/outward counters. */
    private static final class Bridge {
        private static int depth;
        private static int outward;

        private Bridge() { }

        static boolean busy() { return depth > 0; }

        static boolean outward() { return outward > 0; }

        static void enterOutward() {
            depth++;
            outward++;
        }

        static void leaveOutward() {
            depth = Math.max(0, depth - 1);
            outward = Math.max(0, outward - 1);
        }
    }

    static final class Fluids implements SccFluidHandler, Storage<FluidVariant> {
        private final SccStorageConnectorBlockEntity connector;
        final InterfaceBlockEntity iface;
        private List<Fluid> kinds = List.of();
        private long[] amounts = new long[0];
        private long at = Long.MIN_VALUE;
        @Nullable private SccNetworkView view;

        Fluids(SccStorageConnectorBlockEntity connector, InterfaceBlockEntity iface) {
            this.connector = connector;
            this.iface = iface;
        }

        private void refresh() {
            Level level = this.connector.getLevel();
            if (level == null) return;
            long now = level.getGameTime();
            if (now == this.at) return;
            if (Bridge.busy()) {
                this.kinds = List.of();
                this.amounts = new long[0];
                this.view = null;
                return;
            }
            this.at = now;
            SccNetworkView next = SubnetPort.remote(this.connector, this.iface);
            if (next == null) {
                this.kinds = List.of();
                this.amounts = new long[0];
                this.view = null;
                return;
            }

            Map<Fluid, Long> contents;
            Bridge.enterOutward();
            try {
                contents = next.fluidContents();
            } finally {
                Bridge.leaveOutward();
            }

            this.kinds = new ArrayList<>(contents.keySet());
            this.amounts = new long[this.kinds.size()];
            for (int index = 0; index < this.kinds.size(); index++) {
                this.amounts[index] = contents.get(this.kinds.get(index));
            }
            this.view = next;
        }

        // --- SccFluidHandler (mB) ---------------------------------------

        @Override public int getTanks() {
            refresh();
            return this.view == null ? 0 : this.kinds.size() + 1;
        }

        @Override public SccFluidStack getFluidInTank(int tank) {
            refresh();
            return tank >= 0 && tank < this.kinds.size() && this.amounts[tank] > 0L
                    ? new SccFluidStack(this.kinds.get(tank), (int) Math.min(Integer.MAX_VALUE, this.amounts[tank]))
                    : SccFluidStack.EMPTY;
        }

        @Override public int getTankCapacity(int tank) {
            return Integer.MAX_VALUE;
        }

        @Override public boolean isFluidValid(int tank, SccFluidStack stack) {
            return stack != null && !stack.isEmpty();
        }

        @Override public int fill(SccFluidStack resource, boolean simulate) {
            if (resource == null || resource.isEmpty()) return 0;
            refresh();
            if (this.view == null || Bridge.busy()) return 0;
            Bridge.enterOutward();
            try {
                long moved = insertFluid(resource.toVariant(),
                        (long) resource.getAmount() * SccFluidStack.DROPLETS_PER_MB, simulate);
                int movedMb = (int) Math.min(Integer.MAX_VALUE, moved / SccFluidStack.DROPLETS_PER_MB);
                if (!simulate && movedMb > 0) this.at = Long.MIN_VALUE;
                return movedMb;
            } finally {
                Bridge.leaveOutward();
            }
        }

        @Override public SccFluidStack drain(SccFluidStack resource, boolean simulate) {
            return resource == null || resource.isEmpty()
                    ? SccFluidStack.EMPTY
                    : take(resource.getFluid(), resource.getAmount(), simulate);
        }

        @Override public SccFluidStack drain(int maxDrainMb, boolean simulate) {
            refresh();
            for (Fluid kind : this.kinds) {
                SccFluidStack drained = take(kind, maxDrainMb, simulate);
                if (!drained.isEmpty()) return drained;
            }
            return SccFluidStack.EMPTY;
        }

        private SccFluidStack take(Fluid fluid, int amountMb, boolean simulate) {
            refresh();
            if (this.view == null || amountMb <= 0 || Bridge.busy()) return SccFluidStack.EMPTY;
            Bridge.enterOutward();
            try {
                FluidVariant variant = FluidVariant.of(fluid);
                long moved = extractFluid(variant, (long) amountMb * SccFluidStack.DROPLETS_PER_MB, simulate);
                int movedMb = (int) Math.min(Integer.MAX_VALUE, moved / SccFluidStack.DROPLETS_PER_MB);
                long leftover = moved % SccFluidStack.DROPLETS_PER_MB;
                // The network stores droplets; give back the sub-mB remainder instead of losing it.
                if (!simulate && leftover > 0L) insertFluid(variant, leftover, false);
                if (!simulate && movedMb > 0) this.at = Long.MIN_VALUE;
                return movedMb <= 0 ? SccFluidStack.EMPTY : new SccFluidStack(fluid, movedMb);
            } finally {
                Bridge.leaveOutward();
            }
        }

        private long insertFluid(FluidVariant variant, long droplets, boolean simulate) {
            try (Transaction transaction = SccTransactions.open()) {
                long moved = this.view.fluidTransferStorage().insert(variant, droplets, transaction);
                if (!simulate) transaction.commit();
                return moved;
            }
        }

        private long extractFluid(FluidVariant variant, long droplets, boolean simulate) {
            try (Transaction transaction = SccTransactions.open()) {
                long moved = this.view.fluidTransferStorage().extract(variant, droplets, transaction);
                if (!simulate) transaction.commit();
                return moved;
            }
        }

        // --- Fabric Storage (droplets) ----------------------------------

        @Override public long insert(FluidVariant resource, long maxAmount, TransactionContext transaction) {
            refresh();
            if (this.view == null || resource == null || resource.isBlank() || maxAmount <= 0L || Bridge.busy()) {
                return 0L;
            }
            Bridge.enterOutward();
            try {
                long moved = this.view.fluidTransferStorage().insert(resource, maxAmount, transaction);
                if (moved > 0L) this.at = Long.MIN_VALUE;
                return moved;
            } finally {
                Bridge.leaveOutward();
            }
        }

        @Override public long extract(FluidVariant resource, long maxAmount, TransactionContext transaction) {
            refresh();
            if (this.view == null || resource == null || resource.isBlank() || maxAmount <= 0L || Bridge.busy()) {
                return 0L;
            }
            Bridge.enterOutward();
            try {
                long moved = this.view.fluidTransferStorage().extract(resource, maxAmount, transaction);
                if (moved > 0L) this.at = Long.MIN_VALUE;
                return moved;
            } finally {
                Bridge.leaveOutward();
            }
        }

        @Override public Iterator<StorageView<FluidVariant>> iterator() {
            refresh();
            List<StorageView<FluidVariant>> views = new ArrayList<>(this.kinds.size());
            for (int index = 0; index < this.kinds.size(); index++) {
                if (this.amounts[index] > 0L) views.add(new TankView(this.kinds.get(index), this.amounts[index]));
            }
            return views.iterator();
        }

        private final class TankView implements StorageView<FluidVariant> {
            private final Fluid fluid;
            private final long amountMb;

            private TankView(Fluid fluid, long amountMb) {
                this.fluid = fluid;
                this.amountMb = amountMb;
            }

            @Override public long extract(FluidVariant resource, long maxAmount, TransactionContext transaction) {
                if (resource == null || resource.isBlank() || resource.getFluid() != this.fluid) return 0L;
                return Fluids.this.extract(resource, maxAmount, transaction);
            }

            @Override public boolean isResourceBlank() { return this.fluid == null || this.amountMb <= 0L; }
            @Override public FluidVariant getResource() { return isResourceBlank() ? FluidVariant.blank() : FluidVariant.of(this.fluid); }
            @Override public long getAmount() { return this.amountMb * SccFluidStack.DROPLETS_PER_MB; }
            @Override public long getCapacity() { return Long.MAX_VALUE; }
        }
    }

    static final class Items implements SccItemHandler, Storage<ItemVariant> {
        private final SccStorageConnectorBlockEntity connector;
        final InterfaceBlockEntity iface;
        private List<StackKey> rows = List.of();
        private ItemStack[] shown = new ItemStack[0];
        private long[] counts = new long[0];
        private Map<StackKey, Integer> slotOf = Map.of();
        private long at = Long.MIN_VALUE;
        @Nullable private SccNetworkView view;

        Items(SccStorageConnectorBlockEntity connector, InterfaceBlockEntity iface) {
            this.connector = connector;
            this.iface = iface;
        }

        @Nullable
        Object key() {
            refresh();
            return SubnetPort.keyOf(this.view);
        }

        private void refresh() {
            Level level = this.connector.getLevel();
            if (level == null) return;
            long now = level.getGameTime();
            if (now == this.at) return;
            if (Bridge.busy()) {
                this.rows = List.of();
                this.shown = new ItemStack[0];
                this.view = null;
                return;
            }
            this.at = now;
            SccNetworkView next = SubnetPort.remote(this.connector, this.iface);
            if (next == null) {
                this.rows = List.of();
                this.shown = new ItemStack[0];
                this.view = null;
                return;
            }

            Map<StackKey, Long> stock;
            Bridge.enterOutward();
            try {
                stock = next.stockLookup(now, 0);
            } finally {
                Bridge.leaveOutward();
            }

            List<StackKey> keys = new ArrayList<>(stock.size());
            for (StackKey key : stock.keySet()) {
                if (key == null || key.item() == null || key.item() instanceof SubstanceItem) continue;
                keys.add(key);
            }
            keys.sort(Comparator.<StackKey>comparingLong(key -> -stock.getOrDefault(key, 0L))
                    .thenComparing(StackKey::encode));

            this.rows = keys;
            this.shown = new ItemStack[keys.size()];
            this.counts = new long[keys.size()];
            Map<StackKey, Integer> slots = new HashMap<>(keys.size() * 2);
            for (int index = 0; index < keys.size(); index++) {
                StackKey key = keys.get(index);
                this.counts[index] = stock.getOrDefault(key, 0L);
                slots.putIfAbsent(key, index);
            }
            this.slotOf = slots;
            this.view = next;
        }

        @Nullable private StackKey keyAt(int slot) {
            return slot >= 0 && slot < this.rows.size() ? this.rows.get(slot) : null;
        }

        // --- SccItemHandler --------------------------------------------

        @Override public int getSlots() {
            refresh();
            return this.view == null ? 0 : this.rows.size() + 1;
        }

        @Override public ItemStack getStackInSlot(int slot) {
            refresh();
            StackKey key = keyAt(slot);
            if (key == null) return ItemStack.EMPTY;
            int count = (int) Math.min(Integer.MAX_VALUE, this.counts[slot]);
            if (count <= 0) return ItemStack.EMPTY;
            ItemStack stack = this.shown[slot];
            if (stack == null || stack.getCount() != count) {
                stack = key.display().copyWithCount(count);
                this.shown[slot] = stack;
            }
            return stack;
        }

        /** The original handler is read-only; the port has no non-modifiable sub-interface. */
        @Override public void setStackInSlot(int slot, ItemStack stack) { }

        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (stack == null || stack.isEmpty()) return stack == null ? ItemStack.EMPTY : stack;
            refresh();
            if (this.view == null || Bridge.busy()) return stack;
            Bridge.enterOutward();
            try {
                ItemStack remainder = this.view.insert(stack, simulate);
                if (!simulate && remainder.getCount() != stack.getCount()) {
                    StackKey key = StackKey.of(stack);
                    Integer row = key == null ? null : this.slotOf.get(key);
                    if (row != null) {
                        this.counts[row] += stack.getCount() - remainder.getCount();
                    } else {
                        this.at = Long.MIN_VALUE;
                    }
                }
                return remainder;
            } finally {
                Bridge.leaveOutward();
            }
        }

        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount <= 0) return ItemStack.EMPTY;
            refresh();
            StackKey key = keyAt(slot);
            if (key == null || this.view == null || Bridge.busy()) return ItemStack.EMPTY;
            int wanted = Math.min(amount, Math.max(1, key.display().getMaxStackSize()));
            Bridge.enterOutward();
            try {
                ItemStack moved = this.view.extractFree(key, key.display(), wanted, simulate);
                if (!simulate && !moved.isEmpty()) {
                    this.counts[slot] = Math.max(0L, this.counts[slot] - moved.getCount());
                }
                return moved;
            } finally {
                Bridge.leaveOutward();
            }
        }

        @Override public int getSlotLimit(int slot) {
            refresh();
            StackKey key = keyAt(slot);
            return key == null ? 64 : (int) Math.min(Integer.MAX_VALUE, Math.max(64L, this.counts[slot]));
        }

        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return true;
        }

        // --- Fabric Storage --------------------------------------------

        @Override public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            refresh();
            if (this.view == null || resource == null || resource.isBlank() || maxAmount <= 0L || Bridge.busy()) {
                return 0L;
            }
            Bridge.enterOutward();
            try {
                long moved = this.view.itemTransferStorage().insert(resource, maxAmount, transaction);
                if (moved > 0L) this.at = Long.MIN_VALUE;
                return moved;
            } finally {
                Bridge.leaveOutward();
            }
        }

        @Override public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
            refresh();
            if (this.view == null || resource == null || resource.isBlank() || maxAmount <= 0L || Bridge.busy()) {
                return 0L;
            }
            for (StackKey key : this.rows) {
                if (key != null && key.matches(resource.toStack(1))) {
                    return extractKey(key, maxAmount, transaction);
                }
            }
            return 0L;
        }

        /** Extracts through {@code extractFree} inside a nested transaction so escrow is respected. */
        private long extractKey(StackKey key, long maxAmount, TransactionContext transaction) {
            if (this.view == null) return 0L;
            Bridge.enterOutward();
            try (Transaction nested = Transaction.openNested(transaction)) {
                int wanted = (int) Math.min(maxAmount, Integer.MAX_VALUE);
                ItemStack moved = this.view.extractFree(key, key.display(), wanted, false);
                if (!moved.isEmpty()) nested.commit();
                this.at = Long.MIN_VALUE;
                return moved.getCount();
            } finally {
                Bridge.leaveOutward();
            }
        }

        @Override public Iterator<StorageView<ItemVariant>> iterator() {
            refresh();
            List<StorageView<ItemVariant>> views = new ArrayList<>(this.rows.size());
            for (int index = 0; index < this.rows.size(); index++) views.add(new RowView(index));
            return views.iterator();
        }

        private final class RowView implements StorageView<ItemVariant> {
            private final int index;

            private RowView(int index) {
                this.index = index;
            }

            @Override public long extract(ItemVariant resource, long maxAmount, TransactionContext transaction) {
                StackKey key = keyAt(this.index);
                if (key == null || resource == null || resource.isBlank() || maxAmount <= 0L) return 0L;
                if (!key.matches(resource.toStack(1))) return 0L;
                return extractKey(key, maxAmount, transaction);
            }

            @Override public boolean isResourceBlank() { return keyAt(this.index) == null; }
            @Override public ItemVariant getResource() {
                StackKey key = keyAt(this.index);
                return key == null ? ItemVariant.blank() : ItemVariant.of(key.display());
            }
            @Override public long getAmount() {
                return this.index >= 0 && this.index < Items.this.counts.length ? Items.this.counts[this.index] : 0L;
            }
            @Override public long getCapacity() { return Long.MAX_VALUE; }
        }
    }
}
