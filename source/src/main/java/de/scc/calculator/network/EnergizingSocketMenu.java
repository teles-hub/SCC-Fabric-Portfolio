package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Eight-slot charging menu for the Energizing Socket. Slots are backed by the
 * block entity's rod container so every change is written through the same
 * transactional storage the charger uses.
 */
public final class EnergizingSocketMenu extends AbstractContainerMenu {
    public static final int ROD_X = 14;
    public static final int ROD_X_RIGHT = 128;
    public static final int ROD_Y = 22;
    public static final int INV_Y = 108;
    public static final int SLOTS = EnergizingSocketBlockEntity.SLOTS;

    private static final int DATA_PRESENT = 0;
    private static final int DATA_STATE = 1;
    private static final int DATA_ENERGY = 2;
    private static final int DATA_CAPACITY = 6;
    private static final int DATA_RODS = 10;
    private static final int DATA_COUNT = 11;

    private final BlockPos pos;
    private final Player player;
    private final SccHostedNetworkPart.MenuData data;

    public EnergizingSocketMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.ENERGIZING_SOCKET.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        this.data = new SccHostedNetworkPart.MenuData(DATA_COUNT, this::addDataSlot);
        EnergizingSocketBlockEntity socket = socket();
        Container container = socket == null ? new SimpleContainer(SLOTS) : socket.rodContainer();
        for (int i = 0; i < SLOTS; i++) {
            addSlot(new Slot(container, i, rodX(i), rodY(i)) {
                @Override public int getMaxStackSize() { return 1; }
                @Override public boolean mayPlace(ItemStack stack) {
                    return EnergizingSocketBlockEntity.chargeable(stack);
                }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, INV_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, 166));
        }
    }

    public BlockPos pos() { return pos; }

    public EnergizingSocketBlockEntity socket() {
        return ConstructorTurn.partAt(player, pos, EnergizingSocketBlockEntity.class);
    }

    // ---- Client view: values published by the server menu -----------------

    public boolean hasSocket() { return data.flag(DATA_PRESENT); }
    public int state() { return data.get(DATA_STATE); }
    public long energy() { return data.wideValue(DATA_ENERGY); }
    public long capacity() { return data.wideValue(DATA_CAPACITY); }
    public int rodCount() { return data.get(DATA_RODS); }

    @Override public void broadcastChanges() {
        if (player != null && player.level() != null && !player.level().isClientSide) publishData();
        super.broadcastChanges();
    }

    private void publishData() {
        EnergizingSocketBlockEntity socket = socket();
        data.flag(DATA_PRESENT, socket != null);
        if (socket == null) return;
        data.set(DATA_STATE, socket.state());
        data.wide(DATA_ENERGY, socket.energy());
        data.wide(DATA_CAPACITY, socket.capacity());
        data.set(DATA_RODS, socket.rodCount());
    }

    public static int rodX(int index) {
        return (index < 4 ? ROD_X : ROD_X_RIGHT) + index % 2 * 18;
    }

    public static int rodY(int index) {
        return ROD_Y + index % 4 / 2 * 18;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        if (index < SLOTS) {
            if (!moveItemStackTo(stack, SLOTS, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            if (!EnergizingSocketBlockEntity.chargeable(stack)) return ItemStack.EMPTY;
            if (!moveItemStackTo(stack, 0, SLOTS, false)) return ItemStack.EMPTY;
        }
        slot.setChanged();
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return socket() != null
                && player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D;
    }
}
