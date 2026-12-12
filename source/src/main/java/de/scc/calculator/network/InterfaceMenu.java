package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Server-authoritative Interface menu: nine ghost template slots, nine buffer
 * slots and the player inventory. Amount changes travel as integer menu
 * buttons ({@code slot * 100000 + amount}), exactly like the original.
 */
public final class InterfaceMenu extends AbstractContainerMenu {
    public static final int TEMPLATE_Y = 31;
    public static final int BUFFER_Y = 74;
    public static final int SLOT_X = 8;
    public static final int AMOUNT_STRIDE = 100_000;
    public static final int SOUL_MODE_BUTTON = 900_001;
    /** First menu-button id that clears a template slot ({@code + slot}). */
    public static final int FILTER_CLEAR_BASE = 1_000_000;
    /** First menu-button id that sets a template slot ({@code + slot * FILTER_ITEM_STRIDE + item id}). */
    public static final int FILTER_ITEM_BASE = 2_000_000;
    private static final int FILTER_ITEM_STRIDE = 100_000;

    private static final int TEMPLATES = 9;
    private static final int BUFFER_END = TEMPLATES + 9;

    private final BlockPos pos;
    private final Player player;
    private final Container templates;
    private final Container buffer;
    private final SccHostedNetworkPart.MenuData data;

    // Server-published values the client shell BlockEntity cannot provide.
    private static final int DATA_PRESENT = 0;
    private static final int DATA_SOUL = 1;
    private static final int DATA_AMOUNT = 2;
    private static final int DATA_HELD = DATA_AMOUNT + InterfaceBlockEntity.SLOTS * 2;
    private static final int DATA_FLUID = DATA_HELD + InterfaceBlockEntity.SLOTS * 2;
    private static final int DATA_COUNT = DATA_FLUID + 1;

    public InterfaceMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.INTERFACE.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        InterfaceBlockEntity iface = find(inventory.player, this.pos);
        this.templates = iface != null ? iface.filter() : new SimpleContainer(TEMPLATES);
        this.buffer = iface != null ? iface.buffer() : new SimpleContainer(9);
        this.data = new SccHostedNetworkPart.MenuData(DATA_COUNT, this::addDataSlot);

        for (int i = 0; i < TEMPLATES; i++) {
            addSlot(new Slot(templates, i, SLOT_X + i * 18, TEMPLATE_Y) {
                @Override public int getMaxStackSize() { return 1; }
            });
        }
        for (int i = 0; i < 9; i++) {
            addSlot(new Slot(buffer, i, SLOT_X + i * 18, BUFFER_Y));
        }
        int invY = invY();
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        SLOT_X + column * 18, invY + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, SLOT_X + column * 18, invY + 58));
        }
    }

    public static int invY() {
        return 108;
    }

    public BlockPos pos() {
        return pos;
    }

    @Nullable
    public InterfaceBlockEntity iface() {
        return find(player, pos);
    }

    // ---- Client view: values published by the server menu -----------------

    public boolean present() { return data.flag(DATA_PRESENT); }
    public int soulMode() { return data.get(DATA_SOUL); }

    public int amount(int slot) {
        return slot >= 0 && slot < InterfaceBlockEntity.SLOTS ? data.joined(DATA_AMOUNT + slot * 2) : 0;
    }

    public int held(int slot) {
        return slot >= 0 && slot < InterfaceBlockEntity.SLOTS ? data.joined(DATA_HELD + slot * 2) : 0;
    }

    public boolean templateFluid(int slot) {
        return slot >= 0 && slot < InterfaceBlockEntity.SLOTS && (data.get(DATA_FLUID) & (1 << slot)) != 0;
    }

    /** Template stack is a real menu slot, so vanilla slot sync already carries it. */
    public ItemStack template(int slot) {
        return slot >= 0 && slot < InterfaceBlockEntity.SLOTS ? slots.get(slot).getItem() : ItemStack.EMPTY;
    }

    @Override
    public void broadcastChanges() {
        if (player != null && player.level() != null && !player.level().isClientSide) publishData();
        super.broadcastChanges();
    }

    private void publishData() {
        InterfaceBlockEntity iface = iface();
        data.flag(DATA_PRESENT, iface != null);
        if (iface == null) return;
        data.set(DATA_SOUL, iface.soulMode());
        int fluid = 0;
        for (int slot = 0; slot < InterfaceBlockEntity.SLOTS; slot++) {
            data.split(DATA_AMOUNT + slot * 2, iface.amount(slot));
            data.split(DATA_HELD + slot * 2, iface.held(slot));
            if (!iface.filter().fluidEntry(slot).isBlank()) fluid |= 1 << slot;
        }
        data.set(DATA_FLUID, fluid);
    }

    private static InterfaceBlockEntity find(Player player, BlockPos pos) {
        Level level = player.level();
        var entity = level.getBlockEntity(pos);
        if (entity instanceof InterfaceBlockEntity iface) return iface;
        if (entity instanceof SccCableBusBlockEntity bus) {
            for (var part : bus.parts()) {
                if (part instanceof InterfaceBlockEntity iface) return iface;
            }
        }
        return null;
    }

    public static int amountAction(int slot, int amount) {
        int bounded = Math.max(0, Math.min(InterfaceBlockEntity.MAX_AMOUNT, amount));
        return slot * AMOUNT_STRIDE + bounded;
    }

    /**
     * Template edits of the screen (the port has no {@code ConnectorFilterPayload}).
     * The template entry is a single item, so the registry id is enough.
     */
    public static int filterClear(int slot) {
        return FILTER_CLEAR_BASE + Math.max(0, Math.min(InterfaceBlockEntity.SLOTS - 1, slot));
    }

    public static int filterItem(int slot, @Nullable Item item) {
        int id = item == null ? 0 : Math.max(0, BuiltInRegistries.ITEM.getId(item));
        return FILTER_ITEM_BASE
                + Math.max(0, Math.min(InterfaceBlockEntity.SLOTS - 1, slot)) * FILTER_ITEM_STRIDE + id;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) return true;
        InterfaceBlockEntity iface = iface();
        if (iface == null || !stillValid(player)) return false;
        if (id == SOUL_MODE_BUTTON) {
            iface.cycleSoulMode();
            return true;
        }
        if (id >= FILTER_ITEM_BASE) {
            int code = id - FILTER_ITEM_BASE;
            int slot = code / FILTER_ITEM_STRIDE;
            int itemId = code % FILTER_ITEM_STRIDE;
            if (slot >= InterfaceBlockEntity.SLOTS) return false;
            Item item = BuiltInRegistries.ITEM.byId(itemId);
            iface.filter().setItem(slot, item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item));
            return true;
        }
        if (id >= FILTER_CLEAR_BASE && id < FILTER_CLEAR_BASE + InterfaceBlockEntity.SLOTS) {
            iface.filter().setItem(id - FILTER_CLEAR_BASE, ItemStack.EMPTY);
            return true;
        }
        if (id < 0) return false;
        int slot = id / AMOUNT_STRIDE;
        if (slot < 0 || slot >= InterfaceBlockEntity.SLOTS) return false;
        iface.setAmount(slot, id % AMOUNT_STRIDE);
        return true;
    }

    @Override
    public void clicked(int slotId, int button, ClickType type, Player player) {
        // Move oversized buffer stacks into an empty hotbar slot instead of
        // letting the vanilla swap clamp them to one stack.
        if (type == ClickType.SWAP && slotId >= TEMPLATES && slotId < BUFFER_END && !player.level().isClientSide) {
            int index = slotId - TEMPLATES;
            ItemStack current = buffer.getItem(index);
            if (!current.isEmpty() && current.getCount() > current.getMaxStackSize()) {
                InterfaceBlockEntity iface = iface();
                if (iface != null) {
                    ItemStack moved = iface.buffer().extractItem(index, current.getMaxStackSize(), false);
                    if (!moved.isEmpty()) {
                        Inventory inventory = player.getInventory();
                        int target = button == 40 ? 40 : button;
                        if (target >= 0 && target < inventory.getContainerSize()
                                && inventory.getItem(target).isEmpty()) {
                            inventory.setItem(target, moved);
                        } else if (!inventory.add(moved)) {
                            player.drop(moved, false);
                        }
                    }
                    return;
                }
            }
        }
        super.clicked(slotId, button, type, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        if (!source.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = source.getItem();
        ItemStack original = stack.copy();
        if (index < TEMPLATES) {
            return ItemStack.EMPTY;
        }
        if (index < BUFFER_END) {
            if (!moveItemStackTo(stack, BUFFER_END, slots.size(), true)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, TEMPLATES, BUFFER_END, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) source.set(ItemStack.EMPTY);
        else source.setChanged();
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return find(player, pos) != null && player.blockPosition().distSqr(pos) <= 64.0D;
    }
}
