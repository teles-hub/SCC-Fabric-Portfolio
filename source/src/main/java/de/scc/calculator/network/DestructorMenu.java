package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Server-authoritative Destructor menu: one tool slot plus the player
 * inventory. Filter entries are edited through menu buttons using the held
 * item, mirroring the Requester port's interaction model.
 */
public final class DestructorMenu extends AbstractContainerMenu {
    public static final int TOOL_X = 14;
    public static final int TOOL_Y = 32;
    public static final int INV_Y = 122;
    public static final int ACTION_LIST = 3;
    public static final int ACTION_TURN = 10;
    public static final int ACTION_TURN_BACK = 11;
    public static final int ACTION_EVERY = 2000;
    public static final int ACTION_FILTER_SET = 3000;
    public static final int ACTION_FILTER_CLEAR = 3100;
    public static final int ACTION_TAG = 3200;
    public static final int ACTION_FILTER_ITEM = 4000;
    private static final int FILTER_STRIDE = 100_000;

    private final BlockPos pos;
    private final Player player;

    public DestructorMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.DESTRUCTOR.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        DestructorBlockEntity destructor = destructor();
        addSlot(new ToolSlot(destructor == null
                ? new SccItemStackHandler(1) : destructor.toolSlot(), TOOL_X, TOOL_Y));
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, INV_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, 180));
        }
    }

    public BlockPos pos() { return pos; }

    public DestructorBlockEntity destructor() {
        return ConstructorTurn.partAt(player, pos, DestructorBlockEntity.class);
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

    /** Cycles the slot's entry through the item's tags; {@code next} follows the wheel direction. */
    public static int tagButton(int slot, boolean next) {
        return ACTION_TAG + Math.max(0, slot) * 2 + (next ? 1 : 0);
    }

    @Override
    public boolean clickMenuButton(Player clicker, int id) {
        if (clicker.level().isClientSide) return true;
        DestructorBlockEntity destructor = destructor();
        if (destructor == null || !stillValid(clicker)) return false;
        if (id == ACTION_TURN || id == ACTION_TURN_BACK) {
            return ConstructorTurn.turn(clicker.level(), pos, clicker, id == ACTION_TURN_BACK);
        }
        if (id >= ACTION_EVERY && id < ACTION_EVERY + 1000) {
            destructor.setEvery(id - ACTION_EVERY);
            return true;
        }
        if (id >= ACTION_FILTER_CLEAR && id < ACTION_FILTER_CLEAR + ConstructorFilter.SLOTS) {
            destructor.setFilterEntry(id - ACTION_FILTER_CLEAR, null);
            return true;
        }
        if (id >= ACTION_FILTER_SET && id < ACTION_FILTER_SET + ConstructorFilter.SLOTS) {
            ItemStack held = getCarried();
            if (held.isEmpty()) held = clicker.getMainHandItem();
            if (held.isEmpty()) held = clicker.getOffhandItem();
            if (held.isEmpty()) return false;
            destructor.setFilterEntry(id - ACTION_FILTER_SET, ConstructorFilter.itemEntry(held.getItem()));
            return true;
        }
        if (id == ACTION_LIST) {
            destructor.setBlacklist(!destructor.filter().blacklist());
            return true;
        }
        if (id >= ACTION_TAG && id < ACTION_TAG + ConstructorFilter.SLOTS * 2) {
            int packed = id - ACTION_TAG;
            return cycleTag(destructor, packed / 2, packed % 2 == 0 ? -1 : 1);
        }
        if (id >= ACTION_FILTER_ITEM) {
            int packed = id - ACTION_FILTER_ITEM;
            int slot = packed / FILTER_STRIDE;
            Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.byId(packed % FILTER_STRIDE);
            if (slot < 0 || slot >= ConstructorFilter.SLOTS || item == net.minecraft.world.item.Items.AIR) return false;
            destructor.setFilterEntry(slot, ConstructorFilter.itemEntry(item));
            return true;
        }
        return false;
    }

    /** Mirrors the original screen's scroll handler against the server-side filter. */
    private static boolean cycleTag(DestructorBlockEntity destructor, int slot, int step) {
        String entry = destructor.filter().entry(slot);
        Item icon = ConstructorFilter.iconOf(entry);
        if (entry == null || icon == null) return false;
        java.util.List<String> tags = ConstructorFilter.tagsOf(icon);
        if (tags.isEmpty()) return false;
        String tag = ConstructorFilter.tagOf(entry);
        int index = tag == null ? -1 : tags.indexOf(tag);
        int next = index + step;
        if (next < -1) next = tags.size() - 1;
        if (next >= tags.size()) next = -1;
        destructor.setFilterEntry(slot, next < 0
                ? ConstructorFilter.itemEntry(icon) : ConstructorFilter.tagEntry(tags.get(next), icon));
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        if (index == 0) {
            if (!moveItemStackTo(stack, 1, slots.size(), true)) return ItemStack.EMPTY;
            slot.setChanged();
            return ItemStack.EMPTY;
        }
        if (stack.getItem() instanceof BlockItem) {
            DestructorBlockEntity destructor = destructor();
            if (destructor != null && !player.level().isClientSide) destructor.addFilter(stack);
            return ItemStack.EMPTY;
        }
        if (!moveItemStackTo(stack, 0, 1, false)) return ItemStack.EMPTY;
        slot.setChanged();
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return destructor() != null
                && player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D;
    }

    /** Slot view over the block entity's single-slot tool handler. */
    private static final class ToolSlot extends Slot {
        private final SccItemStackHandler handler;

        ToolSlot(SccItemStackHandler handler, int x, int y) {
            super(new SimpleContainer(1), 0, x, y);
            this.handler = handler;
        }

        @Override public ItemStack getItem() { return handler.getStackInSlot(0); }
        @Override public boolean hasItem() { return !handler.getStackInSlot(0).isEmpty(); }
        @Override public void set(ItemStack stack) { handler.setStackInSlot(0, stack); }
        @Override public ItemStack remove(int amount) { return handler.extractItem(0, amount, false); }
        @Override public boolean mayPlace(ItemStack stack) { return handler.isItemValid(0, stack); }
        @Override public int getMaxStackSize() { return 1; }
        @Override public void setChanged() { }
    }
}
