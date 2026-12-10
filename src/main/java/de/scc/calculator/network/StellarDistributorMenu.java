package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Stellar Distributor menu: four real upgrade slots plus the status values the
 * screen reads through {@link #value(int)}.
 *
 * <p>Fabric port of SCC 1.6.5 {@code StellarDistributorMenu}. The original
 * {@code SlotItemHandler}-backed {@code DirtySlot} became a vanilla slot over a
 * {@link Container} that writes through {@link SccItemStackHandler}.</p>
 */
public final class StellarDistributorMenu extends AbstractContainerMenu implements ModuleSlots.Menu {
    public static final int SLOT_Y = 20;
    public static final int[] SLOT_X = new int[]{8, 32, 50, 68};
    public static final int INV_Y = 140;
    public static final int ACTION_MODE = 0;
    public static final int ACTION_BATTERIES = 1;
    public static final int ACTION_RESERVE = 2;
    public static final int ACTION_CLEAR_LINKS = 3;
    public static final int ACTION_REFILL = 4;
    public static final int ACTION_UNLINK = 268435456;
    public static final int ACTION_EXCLUDE = 134217728;
    public static final int D_DELIVERED = 0;
    public static final int D_DRAWN = 1;
    public static final int D_TARGETS = 2;
    public static final int D_SOURCES = 3;
    public static final int D_PLAYERS = 4;
    public static final int D_STATE = 5;
    public static final int D_MAX = 6;
    public static final int D_RATE = 7;
    public static final int D_COST = 8;
    public static final int D_SKIPPED = 9;
    private static final int VALUES = 10;
    private final BlockPos pos;
    private final ContainerData data;

    public static int excludeAction(int index, int check) {
        return ACTION_EXCLUDE + ((index & 2047) << 16 | check & 65535);
    }

    public static int unlinkAction(int index, int check) {
        return ACTION_UNLINK + ((index & 2047) << 16 | check & 65535);
    }

    public StellarDistributorMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.STELLAR_DISTRIBUTOR.get(), containerId);
        this.pos = pos.immutable();
        Level level = inventory.player.level();
        StellarDistributorBlockEntity distributor =
                level.getBlockEntity(pos) instanceof StellarDistributorBlockEntity found ? found : null;
        SccItemStackHandler upgrades = distributor != null
                ? distributor.upgrades() : new SccItemStackHandler(StellarDistributorBlockEntity.SLOTS);
        Container container = container(upgrades, distributor);

        for (int index = 0; index < StellarDistributorBlockEntity.SLOTS; index++) {
            final int slot = index;
            this.addSlot(new DirtySlot(container, index, SLOT_X[index], SLOT_Y, distributor == null
                    ? null : distributor::upgradesChanged) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return StellarDistributorBlockEntity.fits(slot, stack);
                }

                @Override
                public int getMaxStackSize() {
                    return upgrades.getSlotLimit(slot);
                }
            });
        }

        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                this.addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, INV_Y + row * 18));
            }
        }

        for (int column = 0; column < 9; column++) {
            this.addSlot(new Slot(inventory, column, 8 + column * 18, 198));
        }

        this.data = !level.isClientSide && distributor != null
                ? serverData(distributor) : new SimpleContainerData(VALUES * 2);
        this.addDataSlots(this.data);
    }

    private static Container container(SccItemStackHandler handler, StellarDistributorBlockEntity distributor) {
        return new Container() {
            @Override
            public int getContainerSize() {
                return handler.getSlots();
            }

            @Override
            public boolean isEmpty() {
                for (int slot = 0; slot < handler.getSlots(); slot++) {
                    if (!handler.getStackInSlot(slot).isEmpty()) {
                        return false;
                    }
                }
                return true;
            }

            @Override
            public ItemStack getItem(int slot) {
                return handler.getStackInSlot(slot);
            }

            @Override
            public ItemStack removeItem(int slot, int amount) {
                return handler.extractItem(slot, amount, false);
            }

            @Override
            public ItemStack removeItemNoUpdate(int slot) {
                ItemStack stack = handler.getStackInSlot(slot);
                handler.setStackInSlot(slot, ItemStack.EMPTY);
                return stack;
            }

            @Override
            public void setItem(int slot, ItemStack stack) {
                handler.setStackInSlot(slot, stack);
            }

            @Override
            public void setChanged() {
                if (distributor != null) {
                    distributor.setChanged();
                }
            }

            @Override
            public boolean stillValid(Player player) {
                return true;
            }

            @Override
            public void clearContent() {
                for (int slot = 0; slot < handler.getSlots(); slot++) {
                    handler.setStackInSlot(slot, ItemStack.EMPTY);
                }
            }

            @Override
            public int getMaxStackSize() {
                return 8;
            }
        };
    }

    private static ContainerData serverData(final StellarDistributorBlockEntity distributor) {
        return new ContainerData() {
            @Override
            public int get(int index) {
                int value = StellarDistributorMenu.valueOf(distributor, index / 2);
                return index % 2 == 0 ? value & 65535 : value >>> 16 & 65535;
            }

            @Override
            public void set(int index, int value) {
            }

            @Override
            public int getCount() {
                return VALUES * 2;
            }
        };
    }

    private static int valueOf(StellarDistributorBlockEntity distributor, int index) {
        long value = switch (index) {
            case D_DELIVERED -> distributor.deliveredPerTick();
            case D_DRAWN -> distributor.drawnPerTick();
            case D_TARGETS -> distributor.feTargets();
            case D_SOURCES -> distributor.sourceCount();
            case D_PLAYERS -> distributor.playersCharged();
            case D_STATE -> distributor.state();
            case D_MAX -> distributor.maxTargets();
            case D_RATE -> distributor.rate() == Long.MAX_VALUE ? 0L : distributor.rate();
            case D_COST -> SccPower.costOf(distributor);
            case D_SKIPPED -> distributor.skippedCount();
            default -> 0L;
        };
        return (int) Math.max(0L, Math.min(2147483647L, value));
    }

    public int value(int index) {
        return this.data.get(index * 2) & 65535 | (this.data.get(index * 2 + 1) & 65535) << 16;
    }

    public BlockPos pos() {
        return this.pos;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        Level level = player.level();
        if (level.isClientSide) {
            return true;
        }
        if (!(level.getBlockEntity(this.pos) instanceof StellarDistributorBlockEntity distributor)) {
            return false;
        }
        if (id >= ACTION_UNLINK && id < ACTION_UNLINK + ACTION_EXCLUDE) {
            int packed = id - ACTION_UNLINK;
            return distributor.unlink(packed >>> 16, packed & 65535);
        }
        if (id >= ACTION_EXCLUDE && id < ACTION_UNLINK) {
            int packed = id - ACTION_EXCLUDE;
            return distributor.toggleExcluded(packed >>> 16, packed & 65535);
        }
        switch (id) {
            case ACTION_MODE -> distributor.setLinked(!distributor.linked());
            case ACTION_BATTERIES -> distributor.setBatteries(!distributor.batteries());
            case ACTION_RESERVE -> distributor.cycleReserve();
            case ACTION_CLEAR_LINKS -> distributor.clearLinks();
            case ACTION_REFILL -> distributor.setRefillTanks(!distributor.refillTanks());
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        int moduleSlots = StellarDistributorBlockEntity.SLOTS;
        if (index < moduleSlots) {
            if (!this.moveItemStackTo(stack, moduleSlots, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else {
            boolean moved = false;
            for (int target = 0; target < moduleSlots && !moved; target++) {
                if (StellarDistributorBlockEntity.fits(target, stack)) {
                    moved = this.moveItemStackTo(stack, target, target + 1, false);
                }
            }
            if (!moved) {
                return ItemStack.EMPTY;
            }
        }

        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        Level level = player.level();
        return level.getBlockEntity(this.pos) instanceof StellarDistributorBlockEntity
                && player.distanceToSqr(this.pos.getX() + 0.5, this.pos.getY() + 0.5, this.pos.getZ() + 0.5) <= 64.0;
    }

    @Override
    public BlockPos moduleHostPos() {
        return this.pos;
    }

    @Override
    public int moduleSlotOf(int index) {
        return index >= 0 && index < StellarDistributorBlockEntity.SLOTS ? index : -1;
    }
}
