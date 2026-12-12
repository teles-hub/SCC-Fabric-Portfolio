package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Server-authoritative Item Collector menu. Range, interval, filter entries
 * and the whitelist/blacklist flag are edited through integer menu buttons.
 */
public final class ItemCollectorMenu extends AbstractContainerMenu {
    public static final int INV_Y = 138;
    public static final int ACTION_RANGE = 1000;
    public static final int ACTION_EVERY = 2000;
    public static final int ACTION_FILTER_SET = 3000;
    public static final int ACTION_FILTER_CLEAR = 3100;
    public static final int ACTION_BLACKLIST = 3200;
    /** Flips {@code base + slot} between allow and deny. */
    public static final int ACTION_FILTER_FLIP = 3300;
    /** Cycles the tag of {@code base + slot * 2 + (forward ? 1 : 0)}. */
    public static final int ACTION_FILTER_TAG = 3400;
    /** Sets a slot to an item: {@code base + slot * ITEM_STRIDE + registry id} (id 0 clears). */
    public static final int ACTION_FILTER_ITEM = 10_000_000;
    /**
     * Raw tag/glob pattern transfer, mirroring the original
     * {@code ConnectorFilterPayload}: {@code ACTION_PATTERN + slot} starts it,
     * one {@code ACTION_PATTERN_CHAR + UTF-16 unit} follows per character and
     * {@code ACTION_PATTERN_END} stores {@code t:<pattern>} in that slot.
     */
    public static final int ACTION_PATTERN = 4000;
    public static final int ACTION_PATTERN_CHAR = 100_000;
    public static final int ACTION_PATTERN_END = 200_000;
    private static final int ITEM_STRIDE = 1_000_000;

    private final BlockPos pos;
    private final Player player;
    private int patternSlot = -1;
    private final StringBuilder pattern = new StringBuilder();

    public ItemCollectorMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.ITEM_COLLECTOR.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, INV_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, 196));
        }
    }

    public BlockPos pos() { return pos; }

    @Nullable
    public ItemCollectorBlockEntity collector() {
        return ConstructorTurn.partAt(player, pos, ItemCollectorBlockEntity.class);
    }

    public static int rangeButton(int range) {
        return ACTION_RANGE + Math.max(0, Math.min(999, range));
    }

    public static int everyButton(int every) {
        return ACTION_EVERY + Math.max(0, Math.min(999, every));
    }

    /** Sets {@code slot} to {@code item}; a null item clears the slot. */
    public static int filterItemButton(int slot, @Nullable Item item) {
        int id = item == null ? 0 : Math.max(0, BuiltInRegistries.ITEM.getId(item));
        return ACTION_FILTER_ITEM + slot * ITEM_STRIDE + id;
    }

    public static int tagButton(int slot, boolean forward) {
        return ACTION_FILTER_TAG + slot * 2 + (forward ? 1 : 0);
    }

    @Override
    public boolean clickMenuButton(Player clicker, int id) {
        if (clicker.level().isClientSide) return true;
        ItemCollectorBlockEntity collector = collector();
        if (collector == null || !stillValid(clicker)) return false;
        if (id >= ACTION_PATTERN && id < ACTION_PATTERN + ConstructorFilter.SLOTS) {
            patternSlot = id - ACTION_PATTERN;
            pattern.setLength(0);
            return true;
        }
        if (id >= ACTION_PATTERN_CHAR && id < ACTION_PATTERN_CHAR + 0x10000) {
            if (patternSlot < 0 || pattern.length() >= ConstructorFilter.MAX_LENGTH) return false;
            pattern.append((char) (id - ACTION_PATTERN_CHAR));
            return true;
        }
        if (id == ACTION_PATTERN_END) {
            if (patternSlot < 0) return false;
            collector.setFilterEntry(patternSlot, ConstructorFilter.tagEntry(pattern.toString(), null));
            patternSlot = -1;
            pattern.setLength(0);
            return true;
        }
        if (id >= ACTION_FILTER_ITEM) {
            int packed = id - ACTION_FILTER_ITEM;
            int slot = packed / ITEM_STRIDE;
            int itemId = packed % ITEM_STRIDE;
            if (slot >= ConstructorFilter.SLOTS) return false;
            Item item = BuiltInRegistries.ITEM.byId(itemId);
            collector.setFilterEntry(slot, item == null || item == Items.AIR ? null : ConstructorFilter.itemEntry(item));
            return true;
        }
        if (id >= ACTION_FILTER_TAG && id < ACTION_FILTER_TAG + ConstructorFilter.SLOTS * 2) {
            int packed = id - ACTION_FILTER_TAG;
            return cycleTag(collector, packed / 2, packed % 2 == 0 ? -1 : 1);
        }
        if (id >= ACTION_FILTER_FLIP && id < ACTION_FILTER_FLIP + ConstructorFilter.SLOTS) {
            int slot = id - ACTION_FILTER_FLIP;
            collector.setFilterEntry(slot, ConstructorFilter.flip(collector.filter().entry(slot)));
            return true;
        }
        if (id >= ACTION_RANGE && id < ACTION_RANGE + 1000) {
            collector.setRange(id - ACTION_RANGE);
            return true;
        }
        if (id >= ACTION_EVERY && id < ACTION_EVERY + 1000) {
            collector.setEvery(id - ACTION_EVERY);
            return true;
        }
        if (id == ACTION_BLACKLIST) {
            collector.setFilterBlacklist(!collector.filter().blacklist());
            return true;
        }
        if (id >= ACTION_FILTER_CLEAR && id < ACTION_FILTER_CLEAR + ConstructorFilter.SLOTS) {
            collector.setFilterEntry(id - ACTION_FILTER_CLEAR, null);
            return true;
        }
        if (id >= ACTION_FILTER_SET && id < ACTION_FILTER_SET + ConstructorFilter.SLOTS) {
            ItemStack held = getCarried();
            if (held.isEmpty()) held = clicker.getMainHandItem();
            if (held.isEmpty()) held = clicker.getOffhandItem();
            if (held.isEmpty()) return false;
            collector.setFilterEntry(id - ACTION_FILTER_SET, ConstructorFilter.itemEntry(held.getItem()));
            return true;
        }
        return false;
    }

    /** Server-side mirror of the screen's original scroll-to-cycle-tag gesture. */
    private static boolean cycleTag(ItemCollectorBlockEntity collector, int slot, int direction) {
        String entry = collector.filter().entry(slot);
        Item icon = ConstructorFilter.iconOf(entry);
        if (entry == null || icon == null) return false;
        List<String> tags = ConstructorFilter.tagsOf(icon);
        if (tags.isEmpty()) return false;
        String current = ConstructorFilter.tagOf(entry);
        int index = current == null ? -1 : tags.indexOf(current);
        int next = index + direction;
        if (next < -1) next = tags.size() - 1;
        if (next >= tags.size()) next = -1;
        collector.setFilterEntry(slot, next < 0
                ? ConstructorFilter.itemEntry(icon)
                : ConstructorFilter.tagEntry(tags.get(next), icon));
        return true;
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override public boolean stillValid(Player player) {
        return collector() != null
                && player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D;
    }
}
