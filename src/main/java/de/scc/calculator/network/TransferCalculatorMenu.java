package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Filter and routing editor for the Transfer Calculator, following the
 * original button-id layout so the screen and the server share one contract.
 *
 * <p>Filter aspects (fluid/chemical/source) and filter tags are stored by the
 * block entity and published through data slots. The chemical picker keeps the
 * original id space but {@link #filterChemicalButton} returns -1: the port has
 * no Mekanism registry to number a chemical id (the same degradation as the
 * original without Mekanism). Tags cycle through a menu action because the
 * original's {@code ConnectorFilterPayload} is not part of the Fabric port.</p>
 */
public final class TransferCalculatorMenu extends AbstractContainerMenu {
    public static final int INV_Y = 148;
    public static final int ACTION_MODE = 1;
    public static final int ACTION_REDSTONE = 2;
    public static final int ACTION_BLACKLIST = 3;
    public static final int ACTION_CRAFT_EXPORTS = 6;
    public static final int ACTION_PAGE_IMPORT = 4;
    public static final int ACTION_PAGE_EXPORT = 5;
    public static final int ACTION_ENERGY = 7;
    public static final int ACTION_QUIET = 8;
    public static final int ACTION_SIDE_BASE = 10;
    public static final int ACTION_SIDE_BACK_BASE = 30;
    public static final int ACTION_SIDES_ALL = 50;
    public static final int ACTION_SIDES_OFF = 55;
    public static final int ACTION_SIDES_AUTO = 60;
    public static final int ACTION_FILTER_BASE = 4_000_000;
    public static final int ACTION_FILTER_FLUID_BASE = 3_500_000;
    public static final int ACTION_KEEP_BASE = 2_000_000;
    public static final int ACTION_FILTER_EXACT_BASE = 3_400_000;
    public static final int ACTION_FILTER_DENY_BASE = 3_600_000;
    public static final int ACTION_FILTER_TAG_BASE = 3_700_000;
    public static final int FILTER_STRIDE = 100_000;
    public static final int LIST_STRIDE = 6_400_000;
    public static final int ACTION_FILTER_CHEM_BASE = 100_000_000;
    public static final int CHEM_STRIDE = 100_000;

    private final BlockPos pos;
    private final Player player;
    private final SccHostedNetworkPart.MenuData data;

    private static final int DATA_PRESENT = 0;
    private static final int DATA_PAGE = 1;
    private static final int DATA_MODE = 2;
    private static final int DATA_REDSTONE = 3;
    private static final int DATA_BLACKLIST = 4;
    private static final int DATA_ENERGY = 5;
    private static final int DATA_QUIET = 6;
    private static final int DATA_SIDES = 7;
    private static final int DATA_MANUAL = 25;
    private static final int DATA_FILTER = 26;
    private static final int DATA_KEEP = DATA_FILTER + 2 * TransferCalculatorBlockEntity.FILTER_SLOTS * 2;
    private static final int DATA_DENY = DATA_KEEP + 2 * TransferCalculatorBlockEntity.FILTER_SLOTS;
    private static final int DATA_EXACT = DATA_DENY + 4;
    private static final int DATA_STATUS = DATA_EXACT + 4;
    private static final int STATUS_SLOTS = 16;
    private static final int DATA_CRAFT = DATA_STATUS + STATUS_SLOTS;
    private static final int DATA_ASPECT = DATA_CRAFT + 1;
    private static final int DATA_TAG = DATA_ASPECT + 8;
    private static final int DATA_COUNT = DATA_TAG + 2 * TransferCalculatorBlockEntity.FILTER_SLOTS;

    public TransferCalculatorMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(ProcessingCalculatorRegistry.TRANSFER_MENU.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        this.data = new SccHostedNetworkPart.MenuData(DATA_COUNT, this::addDataSlot);
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, INV_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, INV_Y + 58));
        }
    }

    public BlockPos pos() { return pos; }
    public int page() { return data.get(DATA_PAGE); }

    public TransferCalculatorBlockEntity transfer() {
        if (player == null || player.level() == null) return null;
        return TransferCalculatorBlockEntity.findAt(player.level(), pos);
    }

    // ---- Client view: values published by the server menu -----------------

    public boolean hasTransfer() { return data.flag(DATA_PRESENT); }
    public int mode() { return data.get(DATA_MODE); }
    public int redstone() { return data.get(DATA_REDSTONE); }
    public boolean blacklist() { return data.flag(DATA_BLACKLIST); }
    public boolean energyMode() { return data.flag(DATA_ENERGY); }
    public boolean quiet() { return data.flag(DATA_QUIET); }
    public boolean craftExports() { return data.flag(DATA_CRAFT); }
    public int sideMode(int resource, Direction side) {
        return data.get(DATA_SIDES + resource * 6 + side.ordinal());
    }
    public boolean sidesManual(int resource) {
        return (data.get(DATA_MANUAL) & (1 << resource)) != 0;
    }
    public ItemStack filter(int list, int slot) {
        TransferCalculatorBlockEntity transfer = transfer();
        // Standalone parts still ship their full BlockEntity tag, so keep the
        // exact stack (components included). Hosted parts only sync item ids.
        if (transfer != null && transfer.sccHost() == null) return transfer.filter(list, slot);
        int id = data.joined(DATA_FILTER + (list * TransferCalculatorBlockEntity.FILTER_SLOTS + slot) * 2) - 1;
        return id < 0 ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.byId(id));
    }
    public int keep(int list, int slot) {
        return data.get(DATA_KEEP + list * TransferCalculatorBlockEntity.FILTER_SLOTS + slot);
    }
    public boolean filterDenied(int list, int slot) {
        int bits = data.get(DATA_DENY + list * 2 + (slot < 16 ? 0 : 1));
        return (bits & (1 << (slot & 15))) != 0;
    }
    public boolean filterExact(int list, int slot) {
        int bits = data.get(DATA_EXACT + list * 2 + (slot < 16 ? 0 : 1));
        return (bits & (1 << (slot & 15))) != 0;
    }

    /** 0 = plain item, 1 = fluid, 2 = chemical, 3 = source. */
    public int filterAspect(int list, int slot) {
        TransferCalculatorBlockEntity transfer = transfer();
        if (transfer != null && transfer.sccHost() == null) return transfer.filterAspect(list, slot);
        int base = DATA_ASPECT + list * 4;
        int low = (data.get(base) & 0xFFFF) | (data.get(base + 1) << 16);
        int high = (data.get(base + 2) & 0xFFFF) | (data.get(base + 3) << 16);
        return slot < 16 ? (low >>> (slot * 2)) & 3 : (high >>> ((slot - 16) * 2)) & 3;
    }

    @Nullable public String filterTag(int list, int slot) {
        TransferCalculatorBlockEntity transfer = transfer();
        if (transfer != null && transfer.sccHost() == null) return transfer.filterTag(list, slot);
        int stored = data.get(DATA_TAG + list * TransferCalculatorBlockEntity.FILTER_SLOTS + slot);
        if (stored <= 0) return null;
        List<String> choices = tagChoices(filter(list, slot));
        return stored <= choices.size() ? choices.get(stored - 1) : null;
    }

    @Nullable public String filterChemical(int list, int slot) {
        TransferCalculatorBlockEntity transfer = transfer();
        return transfer != null && transfer.sccHost() == null ? transfer.filterChemical(list, slot) : null;
    }

    public String status() {
        TransferCalculatorBlockEntity transfer = transfer();
        if (transfer != null && transfer.sccHost() == null) return transfer.status();
        return data.text(DATA_STATUS, STATUS_SLOTS);
    }

    @Override public void broadcastChanges() {
        if (player != null && player.level() != null && !player.level().isClientSide) publishData();
        super.broadcastChanges();
    }

    private void publishData() {
        TransferCalculatorBlockEntity transfer = transfer();
        data.flag(DATA_PRESENT, transfer != null);
        if (transfer == null) return;
        data.set(DATA_MODE, transfer.mode());
        data.set(DATA_REDSTONE, transfer.redstone());
        data.flag(DATA_BLACKLIST, transfer.importBlacklist());
        data.flag(DATA_ENERGY, transfer.energyMode());
        data.flag(DATA_QUIET, transfer.quiet());
        data.flag(DATA_CRAFT, transfer.craftExports());
        int manual = 0;
        for (int resource = 0; resource < 3; resource++) {
            if (transfer.sidesManual(resource)) manual |= 1 << resource;
            for (int side = 0; side < 6; side++) {
                data.set(DATA_SIDES + resource * 6 + side, transfer.sideMode(resource, Direction.values()[side]));
            }
        }
        data.set(DATA_MANUAL, manual);
        for (int list = 0; list < 2; list++) {
            int denyLow = 0;
            int denyHigh = 0;
            int exactLow = 0;
            int exactHigh = 0;
            int aspectLow = 0;
            int aspectHigh = 0;
            for (int slot = 0; slot < TransferCalculatorBlockEntity.FILTER_SLOTS; slot++) {
                int index = list * TransferCalculatorBlockEntity.FILTER_SLOTS + slot;
                ItemStack stack = transfer.filter(list, slot);
                data.split(DATA_FILTER + index * 2,
                        stack.isEmpty() ? 0 : BuiltInRegistries.ITEM.getId(stack.getItem()) + 1);
                data.set(DATA_KEEP + index, transfer.keep(list, slot));
                int aspect = transfer.filterAspect(list, slot);
                if (slot < 16) aspectLow |= aspect << (slot * 2);
                else aspectHigh |= aspect << ((slot - 16) * 2);
                String filterTag = transfer.filterTag(list, slot);
                int tagIndex = 0;
                if (filterTag != null) {
                    List<String> choices = tagChoices(stack);
                    tagIndex = choices.indexOf(filterTag) + 1;
                }
                data.set(DATA_TAG + index, tagIndex);
                if (transfer.filterDenied(list, slot)) {
                    if (slot < 16) denyLow |= 1 << slot;
                    else denyHigh |= 1 << (slot - 16);
                }
                if (transfer.filterIsExact(list, slot)) {
                    if (slot < 16) exactLow |= 1 << slot;
                    else exactHigh |= 1 << (slot - 16);
                }
            }
            data.set(DATA_DENY + list * 2, denyLow);
            data.set(DATA_DENY + list * 2 + 1, denyHigh);
            data.set(DATA_EXACT + list * 2, exactLow);
            data.set(DATA_EXACT + list * 2 + 1, exactHigh);
            // Data slots carry 16 bits over the wire: each 32-bit aspect mask
            // becomes two short-safe slots.
            data.set(DATA_ASPECT + list * 4, aspectLow & 0xFFFF);
            data.set(DATA_ASPECT + list * 4 + 1, (aspectLow >>> 16) & 0xFFFF);
            data.set(DATA_ASPECT + list * 4 + 2, aspectHigh & 0xFFFF);
            data.set(DATA_ASPECT + list * 4 + 3, (aspectHigh >>> 16) & 0xFFFF);
        }
        data.text(DATA_STATUS, STATUS_SLOTS, transfer.status());
    }

    public static int sideAction(int resource, Direction side, boolean backwards) {
        return (backwards ? ACTION_SIDE_BACK_BASE : ACTION_SIDE_BASE) + resource * 6 + side.ordinal();
    }

    public static int keepButton(int list, int slot, int value) {
        return ACTION_KEEP_BASE + (list * 64 + slot) * 10_000 + Math.max(0, Math.min(TransferCalculatorBlockEntity.KEEP_MAX, value));
    }

    public static int filterButton(int list, int slot, Item item) {
        int id = item == null ? 0 : BuiltInRegistries.ITEM.getId(item);
        if (id < 0 || id >= FILTER_STRIDE) id = 0;
        return ACTION_FILTER_BASE + list * LIST_STRIDE + slot * FILTER_STRIDE + id;
    }

    public static int exactAction(int list, int slot) {
        return ACTION_FILTER_EXACT_BASE + list * 64 + slot;
    }

    public static int denyAction(int list, int slot) {
        return ACTION_FILTER_DENY_BASE + list * 64 + slot;
    }

    public static int filterFluidButton(int list, int slot) {
        return ACTION_FILTER_FLUID_BASE + list * 64 + slot;
    }

    /** Alt-scroll tag choice: 0 clears the tag, {@code choice} indexes {@link #tagChoices}. */
    public static int tagAction(int list, int slot, int choice) {
        return ACTION_FILTER_TAG_BASE + (list * 64 + slot) * 100 + Math.max(0, Math.min(99, choice));
    }

    public static List<String> tagChoices(ItemStack stack) {
        return stack == null || stack.isEmpty() ? List.of() : ItemFilter.tagsOf(stack.getItem());
    }

    /**
     * Chemical selector of the original, which packed the Mekanism registry
     * number of the chemical. The Fabric port has no chemical registry (ids are
     * registry-independent strings in the long stores), so there is no stable
     * number to pack and -1 means "send nothing", exactly like the original
     * without Mekanism.
     */
    public static int filterChemicalButton(int list, int slot, String chemical) {
        return -1;
    }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) return true;
        TransferCalculatorBlockEntity transfer = transfer();
        if (transfer == null || !stillValid(player)) return false;
        if (id == ACTION_MODE) {
            transfer.setMode(transfer.mode() + 1);
            if (transfer.mode() == TransferCalculatorBlockEntity.MODE_IMPORT) data.set(DATA_PAGE, 0);
            if (transfer.mode() == TransferCalculatorBlockEntity.MODE_EXPORT) data.set(DATA_PAGE, 1);
            return true;
        }
        if (id == ACTION_REDSTONE) { transfer.setRedstone(transfer.redstone() + 1); return true; }
        if (id == ACTION_BLACKLIST) { transfer.setImportBlacklist(!transfer.importBlacklist()); return true; }
        if (id == ACTION_ENERGY) { transfer.setEnergyMode(!transfer.energyMode()); return true; }
        if (id == ACTION_CRAFT_EXPORTS) { transfer.setCraftExports(!transfer.craftExports()); return true; }
        if (id == ACTION_QUIET) { transfer.toggleQuiet(); return true; }
        if (id == ACTION_PAGE_IMPORT || id == ACTION_PAGE_EXPORT) {
            data.set(DATA_PAGE, id == ACTION_PAGE_IMPORT ? 0 : 1);
            return true;
        }
        if (id >= ACTION_SIDE_BASE && id < ACTION_SIDE_BASE + 18) {
            int packed = id - ACTION_SIDE_BASE;
            transfer.cycleSide(packed / 6, Direction.values()[packed % 6], false);
            return true;
        }
        if (id >= ACTION_SIDE_BACK_BASE && id < ACTION_SIDE_BACK_BASE + 18) {
            int packed = id - ACTION_SIDE_BACK_BASE;
            transfer.cycleSide(packed / 6, Direction.values()[packed % 6], true);
            return true;
        }
        if (id >= ACTION_SIDES_ALL && id < ACTION_SIDES_ALL + 3) { transfer.cycleAllSides(id - ACTION_SIDES_ALL); return true; }
        if (id >= ACTION_SIDES_OFF && id < ACTION_SIDES_OFF + 3) { transfer.sidesOff(id - ACTION_SIDES_OFF); return true; }
        if (id >= ACTION_SIDES_AUTO && id < ACTION_SIDES_AUTO + 3) { transfer.sidesAuto(id - ACTION_SIDES_AUTO); return true; }
        if (id >= ACTION_KEEP_BASE && id < ACTION_KEEP_BASE + 128 * 10_000) {
            int packed = id - ACTION_KEEP_BASE;
            int index = packed / 10_000;
            transfer.setKeep(index / 64, index % 64, packed % 10_000);
            return true;
        }
        if (id >= ACTION_FILTER_EXACT_BASE && id < ACTION_FILTER_EXACT_BASE + 128) {
            int packed = id - ACTION_FILTER_EXACT_BASE;
            transfer.toggleFilterExact(packed / 64, packed % 64);
            return true;
        }
        if (id >= ACTION_FILTER_DENY_BASE && id < ACTION_FILTER_DENY_BASE + 128) {
            int packed = id - ACTION_FILTER_DENY_BASE;
            transfer.toggleFilterDeny(packed / 64, packed % 64);
            return true;
        }
        if (id >= ACTION_FILTER_TAG_BASE && id < ACTION_FILTER_TAG_BASE + 128 * 100) {
            int packed = id - ACTION_FILTER_TAG_BASE;
            int index = packed / 100;
            int choice = packed % 100;
            int list = index / 64;
            int slot = index % 64;
            if (slot >= TransferCalculatorBlockEntity.FILTER_SLOTS) return false;
            List<String> choices = tagChoices(transfer.filter(list, slot));
            transfer.setFilterTag(list, slot, choice <= 0 || choice > choices.size() ? null : choices.get(choice - 1));
            return true;
        }
        if (id >= ACTION_FILTER_FLUID_BASE && id < ACTION_FILTER_FLUID_BASE + 128) {
            int packed = id - ACTION_FILTER_FLUID_BASE;
            transfer.toggleFilterFluid(packed / 64, packed % 64);
            return true;
        }
        if (id < ACTION_FILTER_BASE) return false;
        int packed = id - ACTION_FILTER_BASE;
        int list = packed / LIST_STRIDE;
        int rest = packed % LIST_STRIDE;
        int slot = rest / FILTER_STRIDE;
        int itemId = rest % FILTER_STRIDE;
        if (list < 0 || list > 1 || slot < 0 || slot >= TransferCalculatorBlockEntity.FILTER_SLOTS) return false;
        if (itemId == 0) {
            transfer.setFilter(list, slot, ItemStack.EMPTY);
        } else if (!getCarried().isEmpty() && BuiltInRegistries.ITEM.getId(getCarried().getItem()) == itemId) {
            transfer.setFilter(list, slot, getCarried());
        } else {
            transfer.setFilter(list, slot, new ItemStack((ItemLike) BuiltInRegistries.ITEM.byId(itemId)));
        }
        return true;
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        Level level = player.level();
        if (!level.isClientSide && transfer() != null) transfer().addFilter(page(), slot.getItem());
        return ItemStack.EMPTY;
    }

    @Override public boolean stillValid(Player player) {
        return transfer() != null && player.blockPosition().distSqr(pos) <= 64.0D;
    }
}
