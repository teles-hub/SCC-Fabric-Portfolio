package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Status menu for the Great Crafter. The original screen lists per-slot jobs;
 * this port exposes the formation state, busy slots and capacity through
 * vanilla data slots, which is the information the Fabric screen can read live.
 */
public final class SccGreatCrafterMenu extends AbstractContainerMenu {
    private static final int COMPLETE = 0;
    private static final int DECKS = 1;
    private static final int PILLARS = 2;
    private static final int BLOCKED = 3;
    private static final int BUSY = 4;
    private static final int FULL = 5;
    private static final int UNITS = 6;
    private static final int UNIT = 7;
    private static final int SPEED = 8;
    private static final int FIRST = 9; // four slots (long)
    private static final int HAS_FIRST = 13;
    private static final int DATA_COUNT = 14;

    private final BlockPos pos;
    @Nullable private final SccGreatCrafterBlockEntity crafter;
    private final SccHostedNetworkPart.MenuData data;

    public SccGreatCrafterMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.GREAT_CRAFTER.get(), containerId);
        this.pos = pos.immutable();
        Level level = inventory.player.level();
        this.crafter = level.getBlockEntity(pos) instanceof SccGreatCrafterBlockEntity value ? value : null;
        this.data = new SccHostedNetworkPart.MenuData(DATA_COUNT, this::addDataSlot);
    }

    public BlockPos pos() { return pos; }

    public SccTier tier() {
        if (crafter != null) return crafter.tier();
        Level level = crafterLevel();
        return level != null && level.getBlockState(pos).getBlock() instanceof SccGreatCrafterBlock great
                ? great.tier() : SccTier.BASIC;
    }

    public boolean complete() { return data.flag(COMPLETE); }
    public int missingDecks() { return data.get(DECKS); }
    public int missingPillars() { return data.get(PILLARS); }
    public boolean blocked() { return data.flag(BLOCKED); }
    public int busySlots() { return data.get(BUSY); }
    public int fullCapacity() { return data.get(FULL); }
    public int units() { return data.get(UNITS); }
    public int unitCapacity() { return data.get(UNIT); }
    public int speed() { return data.get(SPEED); }
    public boolean hasFirstMissing() { return data.flag(HAS_FIRST); }

    @Nullable
    public BlockPos firstMissing() {
        return hasFirstMissing() ? BlockPos.of(data.wideValue(FIRST)) : null;
    }

    @Nullable
    private Level crafterLevel() {
        return crafter == null ? null : crafter.getLevel();
    }

    @Override public void broadcastChanges() {
        if (crafter != null && crafter.getLevel() != null && !crafter.getLevel().isClientSide) {
            data.flag(COMPLETE, crafter.complete());
            data.set(DECKS, crafter.missingDecks());
            data.set(PILLARS, crafter.missingPillars());
            data.flag(BLOCKED, crafter.blocked());
            data.set(BUSY, crafter.busySlots());
            data.set(FULL, crafter.fullCapacity());
            data.set(UNITS, crafter.units());
            data.set(UNIT, crafter.unitCapacity());
            data.set(SPEED, crafter.speed());
            BlockPos first = crafter.firstMissing();
            data.flag(HAS_FIRST, first != null);
            data.wide(FIRST, first == null ? 0L : first.asLong());
        }
        super.broadcastChanges();
    }

    @Override public ItemStack quickMoveStack(Player player, int slotIndex) {
        return ItemStack.EMPTY;
    }

    @Override public boolean stillValid(Player player) {
        return crafter != null
                && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 196.0;
    }
}
