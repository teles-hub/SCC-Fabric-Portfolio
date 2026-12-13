package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Server-authoritative configuration menu for a Storage Connector. */
public final class SccStorageConnectorMenu extends AbstractContainerMenu {
    private static final int LOCK_CURRENT = 0;
    private static final int CLEAR_LOCK = 1;
    private static final int LOCK_FROM_CARRIED = 2;
    private static final int CYCLE_FLOW = 3;
    private static final int CYCLE_VOID_MODE = 4;
    private static final int CLEAR_EXTRACT_PRIORITY = 5;
    private static final int FILTER_READS = 7;
    private static final int TOGGLE_BLACKLIST = 8;
    private static final int RESET_PRIORITY = 9;
    private static final int PRIORITY_BASE = 100;
    private static final int EXTRACT_PRIORITY_BASE = 2000;
    private static final int FLUID_ID_BASE = 10_000_000;
    /** Sets the first free filter slot to the item with this registry id. */
    public static final int PATTERN_ITEM_BASE = 20_000_000;
    /** Copies the carried stack (one item) into {@code base + slot}. */
    public static final int FILTER_SET_FROM_CARRIED_BASE = 30_000_000;
    /** Clears the filter slot {@code base + slot}. */
    public static final int FILTER_CLEAR_BASE = 40_000_000;

    // Server-published snapshot, read by the screen instead of the hosted
    // part's client BlockEntity (which is only a shell on a Cable Bus).
    private static final int DATA_PRESENT = 0;
    private static final int DATA_LOCAL_STORAGE = 1;
    private static final int DATA_FLOW = 2;
    private static final int DATA_VOID_MODE = 3;
    private static final int DATA_BLACKLIST = 4;
    private static final int DATA_FILTER_READS = 5;
    private static final int DATA_PRIORITY = 6;
    private static final int DATA_EXTRACT_PRIORITY = 7;
    private static final int DATA_OWN_EXTRACT = 8;
    private static final int DATA_LOCKED_FLUID = 9;
    private static final int DATA_VOIDED_ITEMS = 11;
    private static final int DATA_VOIDED_FLUID = 15;
    private static final int DATA_FILL_USED = 19;
    private static final int DATA_FILL_TOTAL = 23;
    private static final int DATA_FILTER_EMPTY = 27;
    private static final int DATA_COUNT = 28;

    private final BlockPos pos;
    private final Player player;
    private final Direction selectedSide;
    private final FilterContainer filter;
    private final SccHostedNetworkPart.MenuData data;
    /** The original only offers the filter grid for item and fluid storage. */
    private final boolean filterUsable;

    public SccStorageConnectorMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.STORAGE_CONNECTOR.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        BlockEntity menuHost = player.level().getBlockEntity(pos);
        this.selectedSide = menuHost instanceof SccCableBusBlockEntity bus ? bus.lastMenuSide() : null;
        SccStorageConnectorBlockEntity hosted = findHosted(player, pos, selectedSide);
        this.filter = new FilterContainer(hosted);
        this.filterUsable = supportsFilter(hosted);
        this.data = new SccHostedNetworkPart.MenuData(DATA_COUNT, this::addDataSlot);
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                int slot = column + row * 9;
                addSlot(new Slot(filter, slot, 8 + column * 18, 126 + row * 18) {
                    @Override public int getMaxStackSize() { return 1; }
                    @Override public boolean isActive() { return filterUsable; }
                });
            }
        }
        addPlayerInventory(inventory);
    }

    private static boolean supportsFilter(@Nullable SccStorageConnectorBlockEntity connector) {
        return !(connector instanceof SccStorageBlockEntity storage)
                || storage.kind() == SccStorageBlock.Kind.ITEM
                || storage.kind() == SccStorageBlock.Kind.FLUID;
    }

    public BlockPos pos() { return pos; }
    public SccStorageConnectorBlockEntity connector() { return findHosted(player, pos, selectedSide); }

    // ---- Client view: values published by the server menu -----------------

    public boolean hasConnector() { return data.flag(DATA_PRESENT); }
    public boolean localStorage() { return data.flag(DATA_LOCAL_STORAGE); }

    public SccStorageConnectorBlockEntity.Flow flow() {
        SccStorageConnectorBlockEntity.Flow[] values = SccStorageConnectorBlockEntity.Flow.values();
        int ordinal = data.get(DATA_FLOW);
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : SccStorageConnectorBlockEntity.Flow.BOTH;
    }

    public boolean voidPerKind() { return data.get(DATA_VOID_MODE) == 2; }
    public boolean voidOverflow() { return data.get(DATA_VOID_MODE) == 1; }
    public boolean blacklist() { return data.flag(DATA_BLACKLIST); }
    public boolean filterReads() { return data.flag(DATA_FILTER_READS); }
    public int priority() { return data.get(DATA_PRIORITY); }
    public int extractPriority() { return data.get(DATA_EXTRACT_PRIORITY); }
    public boolean hasOwnExtractPriority() { return data.flag(DATA_OWN_EXTRACT); }

    @Nullable public Fluid lockedFluid() {
        int id = data.joined(DATA_LOCKED_FLUID) - 1;
        return id < 0 ? null : BuiltInRegistries.FLUID.byId(id);
    }

    public long voidedItems() { return data.wideValue(DATA_VOIDED_ITEMS); }
    public long voidedFluid() { return data.wideValue(DATA_VOIDED_FLUID); }
    public long fillUsed() { return data.wideValue(DATA_FILL_USED); }
    public long fillTotal() { return data.wideValue(DATA_FILL_TOTAL); }
    public boolean filterEmpty() { return data.flag(DATA_FILTER_EMPTY); }

    /** Menu-button id that locks the connector to a fluid, mirroring the original helper. */
    public static int lockFluidButton(Fluid fluid) {
        return FLUID_ID_BASE + Math.max(0, BuiltInRegistries.FLUID.getId(fluid));
    }

    @Override public void broadcastChanges() {
        if (player != null && player.level() != null && !player.level().isClientSide) publishData();
        super.broadcastChanges();
    }

    private void publishData() {
        SccStorageConnectorBlockEntity connector = connector();
        data.flag(DATA_PRESENT, connector != null);
        if (connector == null) return;
        data.flag(DATA_LOCAL_STORAGE, connector instanceof SccStorageBlockEntity);
        data.set(DATA_FLOW, connector.flow().ordinal());
        data.set(DATA_VOID_MODE, connector.voidPerKind() ? 2 : connector.voidOverflow() ? 1 : 0);
        data.flag(DATA_BLACKLIST, connector.blacklist());
        data.flag(DATA_FILTER_READS, connector.filterReads());
        data.set(DATA_PRIORITY, connector.priority());
        data.set(DATA_EXTRACT_PRIORITY, connector.extractPriority());
        data.flag(DATA_OWN_EXTRACT, connector.hasOwnExtractPriority());
        Fluid locked = connector.lockedFluid();
        data.split(DATA_LOCKED_FLUID, locked == null ? 0 : BuiltInRegistries.FLUID.getId(locked) + 1);
        data.wide(DATA_VOIDED_ITEMS, connector.voidedItems());
        data.wide(DATA_VOIDED_FLUID, connector.voidedFluid());
        if (connector instanceof SccStorageBlockEntity storage) {
            data.wide(DATA_FILL_USED, storage.fillUsed());
            data.wide(DATA_FILL_TOTAL, storage.fillTotal());
        } else {
            data.wide(DATA_FILL_USED, 0L);
            data.wide(DATA_FILL_TOTAL, 0L);
        }
        data.flag(DATA_FILTER_EMPTY, connector.filterEmpty() && connector.fluidFilterEmpty());
    }

    private static SccStorageConnectorBlockEntity findHosted(Player player, BlockPos pos, Direction selectedSide) {
        BlockEntity entity = player.level().getBlockEntity(pos);
        if (entity instanceof SccStorageConnectorBlockEntity connector) return connector;
        if (entity instanceof SccCableBusBlockEntity bus) {
            if (selectedSide != null && bus.part(selectedSide) instanceof SccStorageConnectorBlockEntity connector) {
                return connector;
            }
            for (BlockEntity part : bus.parts()) {
                if (part instanceof SccStorageConnectorBlockEntity connector) return connector;
            }
        }
        return null;
    }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) return true;
        SccStorageConnectorBlockEntity connector = findHosted(player, pos, selectedSide);
        if (connector == null || !stillValid(player)) return false;

        if (id >= FILTER_CLEAR_BASE) {
            int slot = id - FILTER_CLEAR_BASE;
            if (slot < 0 || slot >= filter.getContainerSize()) return false;
            filter.setItem(slot, ItemStack.EMPTY);
            return true;
        }
        if (id >= FILTER_SET_FROM_CARRIED_BASE) {
            int slot = id - FILTER_SET_FROM_CARRIED_BASE;
            if (slot < 0 || slot >= filter.getContainerSize()) return false;
            ItemStack carried = getCarried();
            if (!carried.isEmpty()) filter.setItem(slot, carried.copyWithCount(1));
            return true;
        }
        if (id >= PATTERN_ITEM_BASE) {
            Item item = BuiltInRegistries.ITEM.byId(id - PATTERN_ITEM_BASE);
            if (item == null || item == Items.AIR) return false;
            for (int slot = 0; slot < filter.getContainerSize(); slot++) {
                if (filter.getItem(slot).isEmpty()) {
                    filter.setItem(slot, new ItemStack(item));
                    break;
                }
            }
            return true;
        }
        if (id >= FLUID_ID_BASE) {
            var fluid = BuiltInRegistries.FLUID.byId(id - FLUID_ID_BASE);
            if (fluid != null && fluid != Fluids.EMPTY) connector.setLockedFluid(fluid);
            return true;
        }
        if (id >= EXTRACT_PRIORITY_BASE) {
            int delta = id - EXTRACT_PRIORITY_BASE - 500;
            connector.setExtractPriority(clamped(connector.extractPriority(), delta));
            return true;
        }
        if (id >= PRIORITY_BASE) {
            int delta = id - PRIORITY_BASE - 500;
            connector.setPriority(clamped(connector.priority(), delta));
            return true;
        }

        switch (id) {
            case LOCK_CURRENT -> connector.lockToCurrent();
            case CLEAR_LOCK -> connector.clearFluidLock();
            case LOCK_FROM_CARRIED -> lockFromCarried(player, connector);
            case CYCLE_FLOW -> connector.cycleFlow();
            case CYCLE_VOID_MODE -> connector.cycleVoidMode();
            case CLEAR_EXTRACT_PRIORITY -> connector.clearExtractPriority();
            case 6 -> { if (connector instanceof SccStorageBlockEntity storage) storage.drainIntoNetwork(); else return false; }
            case FILTER_READS -> connector.setFilterReads(!connector.filterReads());
            case TOGGLE_BLACKLIST -> connector.setBlacklist(!connector.blacklist());
            case RESET_PRIORITY -> connector.setPriority(0);
            default -> { return false; }
        }
        return true;
    }

    /** Adds a button delta in long space so it cannot overflow before the setter clamps it. */
    private static int clamped(int value, int delta) {
        long next = (long) value + delta;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, next));
    }

    private void lockFromCarried(Player player, SccStorageConnectorBlockEntity connector) {
        Storage<FluidVariant> carried = ContainerItemContext.ofPlayerCursor(player, this).find(FluidStorage.ITEM);
        if (carried == null) return;
        for (StorageView<FluidVariant> view : carried) {
            if (!view.isResourceBlank() && view.getAmount() > 0L) {
                connector.setLockedFluid(view.getResource().getFluid());
                return;
            }
        }
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        if (!source.hasItem()) return ItemStack.EMPTY;
        ItemStack sourceStack = source.getItem();
        ItemStack original = sourceStack.copy();
        if (index < 27) {
            if (!moveItemStackTo(sourceStack, 27, 63, true)) return ItemStack.EMPTY;
        } else if (!this.filterUsable) {
            return ItemStack.EMPTY;
        } else if (!moveItemStackTo(sourceStack, 0, 27, false)) {
            return ItemStack.EMPTY;
        }
        if (sourceStack.isEmpty()) source.set(ItemStack.EMPTY); else source.setChanged();
        return original;
    }

    @Override public boolean stillValid(Player player) {
        return player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D
                && findHosted(player, pos, selectedSide) != null;
    }

    private void addPlayerInventory(Inventory inventory) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        8 + column * 18, 188 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, 246));
        }
    }

    private static final class FilterContainer extends SimpleContainer {
        private final SccStorageConnectorBlockEntity owner;
        private boolean loading = true;

        private FilterContainer(SccStorageConnectorBlockEntity owner) {
            super(27);
            this.owner = owner;
            if (owner != null) {
                for (int i = 0; i < 27; i++) super.setItem(i, owner.filterEntry(i));
            }
            loading = false;
        }

        @Override public void setItem(int slot, ItemStack stack) {
            if (slot < 0 || slot >= getContainerSize()) return;
            ItemStack normalized = stack == null || stack.isEmpty()
                    ? ItemStack.EMPTY : stack.copyWithCount(1);
            super.setItem(slot, normalized);
        }

        @Override public void setChanged() {
            super.setChanged();
            if (loading || owner == null) return;
            List<ItemStack> snapshot = new ArrayList<>(getContainerSize());
            for (int slot = 0; slot < getContainerSize(); slot++) {
                snapshot.add(getItem(slot));
            }
            owner.setFilterEntries(snapshot);
        }
    }
}
