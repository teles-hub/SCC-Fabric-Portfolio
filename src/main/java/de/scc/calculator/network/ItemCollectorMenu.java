package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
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

    private final BlockPos pos;
    private final Player player;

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

    @Override
    public boolean clickMenuButton(Player clicker, int id) {
        if (clicker.level().isClientSide) return true;
        ItemCollectorBlockEntity collector = collector();
        if (collector == null || !stillValid(clicker)) return false;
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

    @Override public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override public boolean stillValid(Player player) {
        return collector() != null
                && player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D;
    }
}
