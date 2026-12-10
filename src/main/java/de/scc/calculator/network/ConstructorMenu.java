package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Server-authoritative Constructor menu.
 *
 * <p>The original screen edited the nine filter slots through a custom
 * payload. Everything is an integer menu button here: the item is taken from
 * the player's held stack, exactly like the Requester port.</p>
 */
public final class ConstructorMenu extends AbstractContainerMenu {
    public static final int INV_Y = 108;
    public static final int ACTION_MODE = 1;
    public static final int ACTION_ORDER = 2;
    public static final int ACTION_TURN = 10;
    public static final int ACTION_TURN_BACK = 11;
    public static final int ACTION_EVERY = 2000;
    public static final int ACTION_FILTER_SET = 3000;
    public static final int ACTION_FILTER_CLEAR = 3100;
    public static final int ACTION_FILTER_ITEM = 4000;
    private static final int FILTER_STRIDE = 100_000;

    private static final int DATA_PRESENT = 0;
    private static final int DATA_MODE = 1;
    private static final int DATA_ORDER = 2;
    private static final int DATA_EVERY = 3;
    private static final int DATA_PLACED = 4;
    private static final int DATA_FILTER = 8;
    private static final int DATA_COUNT = 8 + ConstructorFilter.SLOTS * 2;

    private final BlockPos pos;
    private final Player player;
    private final SccHostedNetworkPart.MenuData data;

    public ConstructorMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.CONSTRUCTOR.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        this.data = new SccHostedNetworkPart.MenuData(DATA_COUNT, this::addDataSlot);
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

    public ConstructorBlockEntity constructor() {
        return ConstructorTurn.partAt(player, pos, ConstructorBlockEntity.class);
    }

    // ---- Client view: values published by the server menu -----------------

    public boolean hasConstructor() { return data.flag(DATA_PRESENT); }

    public ConstructorBlockEntity.Mode mode() {
        ConstructorBlockEntity.Mode[] values = ConstructorBlockEntity.Mode.values();
        int ordinal = data.get(DATA_MODE);
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : ConstructorBlockEntity.Mode.PLACE;
    }

    public ConstructorBlockEntity.Order order() {
        ConstructorBlockEntity.Order[] values = ConstructorBlockEntity.Order.values();
        int ordinal = data.get(DATA_ORDER);
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : ConstructorBlockEntity.Order.FIRST;
    }

    public int every() { return data.get(DATA_EVERY); }
    public long placed() { return data.wideValue(DATA_PLACED); }

    @Nullable public Item filterIcon(int slot) {
        if (slot < 0 || slot >= ConstructorFilter.SLOTS) return null;
        int id = data.joined(DATA_FILTER + slot * 2) - 1;
        return id < 0 ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.byId(id);
    }

    @Override public void broadcastChanges() {
        if (player != null && player.level() != null && !player.level().isClientSide) publishData();
        super.broadcastChanges();
    }

    private void publishData() {
        ConstructorBlockEntity constructor = constructor();
        data.flag(DATA_PRESENT, constructor != null);
        if (constructor == null) return;
        data.set(DATA_MODE, constructor.mode().ordinal());
        data.set(DATA_ORDER, constructor.order().ordinal());
        data.set(DATA_EVERY, constructor.every());
        data.wide(DATA_PLACED, constructor.placed());
        for (int slot = 0; slot < ConstructorFilter.SLOTS; slot++) {
            Item icon = ConstructorFilter.iconOf(constructor.filter().entry(slot));
            data.split(DATA_FILTER + slot * 2, icon == null ? 0
                    : net.minecraft.core.registries.BuiltInRegistries.ITEM.getId(icon) + 1);
        }
    }

    public static int everyButton(int every) {
        return ACTION_EVERY + Math.max(0, Math.min(999, every));
    }

    /** Packs one concrete item into a button id so ghost slots can set any stack. */
    public static int filterItem(int slot, Item item) {
        int id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getId(item);
        return ACTION_FILTER_ITEM + Math.max(0, slot) * FILTER_STRIDE
                + Math.max(0, Math.min(FILTER_STRIDE - 1, id));
    }

    @Override
    public boolean clickMenuButton(Player clicker, int id) {
        if (clicker.level().isClientSide) return true;
        ConstructorBlockEntity constructor = constructor();
        if (constructor == null || !stillValid(clicker)) return false;
        if (id == ACTION_MODE) { constructor.cycleMode(); return true; }
        if (id == ACTION_ORDER) { constructor.cycleOrder(); return true; }
        if (id == ACTION_TURN || id == ACTION_TURN_BACK) {
            return ConstructorTurn.turn(clicker.level(), pos, clicker, id == ACTION_TURN_BACK);
        }
        if (id >= ACTION_EVERY && id < ACTION_EVERY + 1000) {
            constructor.setEvery(id - ACTION_EVERY);
            return true;
        }
        if (id >= ACTION_FILTER_CLEAR && id < ACTION_FILTER_CLEAR + ConstructorFilter.SLOTS) {
            constructor.setFilterEntry(id - ACTION_FILTER_CLEAR, null);
            return true;
        }
        if (id >= ACTION_FILTER_SET && id < ACTION_FILTER_SET + ConstructorFilter.SLOTS) {
            ItemStack held = getCarried();
            if (held.isEmpty()) held = clicker.getMainHandItem();
            if (held.isEmpty()) held = clicker.getOffhandItem();
            if (held.isEmpty()) return false;
            constructor.setFilterEntry(id - ACTION_FILTER_SET, ConstructorFilter.itemEntry(held.getItem()));
            return true;
        }
        if (id >= ACTION_FILTER_ITEM) {
            int packed = id - ACTION_FILTER_ITEM;
            int slot = packed / FILTER_STRIDE;
            Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.byId(packed % FILTER_STRIDE);
            if (slot < 0 || slot >= ConstructorFilter.SLOTS || item == net.minecraft.world.item.Items.AIR) return false;
            constructor.setFilterEntry(slot, ConstructorFilter.itemEntry(item));
            return true;
        }
        return false;
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override public boolean stillValid(Player player) {
        return constructor() != null
                && player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D;
    }
}
