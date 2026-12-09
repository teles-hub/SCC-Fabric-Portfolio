package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Server-authoritative link/unlink slot and reach-upgrade slots for a network antenna.
 *
 * <p>The three upgrade icons on the antenna screen are virtual slots, exactly like the
 * original {@code ModuleSlots}: clicking one is a menu button, validated here on the server.
 * A plain click moves one upgrade, Shift moves as many as fit (or takes everything out).
 * Nothing is applied while merely opening the screen - applying an upgrade and opening the
 * interface stay separate actions.</p>
 */
public final class SccAntennaMenu extends AbstractContainerMenu implements ModuleSlots.Menu {
    public static final int ACTION_LINK = 0;
    public static final int ACTION_UNLINK = 1;

    /** Upgrade button ids: {@code ACTION_UPGRADE_BASE + slot * UPGRADE_MODES + mode}. */
    public static final int ACTION_UPGRADE_BASE = 10;
    public static final int UPGRADE_MODES = 4;
    public static final int UPGRADE_INSERT = 0;
    public static final int UPGRADE_INSERT_ALL = 1;
    public static final int UPGRADE_EXTRACT = 2;
    public static final int UPGRADE_EXTRACT_ALL = 3;

    private final BlockPos pos;
    private final SimpleContainer linkSlot = new SimpleContainer(1);
    private final ContainerData power;

    public SccAntennaMenu(int syncId, Inventory inventory, BlockPos pos) {
        super(SccMenus.ANTENNA.get(), syncId);
        this.pos = pos.immutable();
        Level level = inventory.player.level();
        this.power = level.isClientSide ? new SimpleContainerData(2) : new ContainerData() {
            @Override public int get(int index) {
                int cost = level.getBlockEntity(pos) instanceof SccNetworkAntennaBlockEntity antenna
                        ? SccPower.costOf(antenna) : 0;
                return index == 0 ? cost & 0xFFFF : (cost >>> 16) & 0xFFFF;
            }

            @Override public void set(int index, int value) { }

            @Override public int getCount() { return 2; }
        };
        addDataSlots(power);
        addSlot(new Slot(linkSlot, 0, 80, 34) {
            @Override public boolean mayPlace(ItemStack stack) {
                return stack.getItem() instanceof WirelessTerminalItem;
            }
        });
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        8 + column * 18, 106 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, 164));
        }
    }

    public BlockPos pos() { return pos; }
    public ItemStack linkStack() { return linkSlot.getItem(0); }

    /** Energy cost in hundredths of an FE/t, split across two data slots. */
    public int powerHundredths() {
        return (power.get(0) & 0xFFFF) | ((power.get(1) & 0xFFFF) << 16);
    }

    @Override public BlockPos moduleHostPos() { return pos; }

    /** Virtual module indices are {@code -1 - slot}, as in the original antenna menu. */
    @Override public int moduleSlotOf(int index) {
        return index < 0 && index >= -SccNetworkAntennaBlockEntity.UPGRADE_SLOTS ? -1 - index : -1;
    }

    public static int upgradeAction(int slot, int mode) {
        return ACTION_UPGRADE_BASE + slot * UPGRADE_MODES + mode;
    }

    public static int upgradeSlotOf(int action) {
        int packed = action - ACTION_UPGRADE_BASE;
        return packed < 0 || packed >= SccNetworkAntennaBlockEntity.UPGRADE_SLOTS * UPGRADE_MODES
                ? -1 : packed / UPGRADE_MODES;
    }

    public static int upgradeModeOf(int action) {
        int packed = action - ACTION_UPGRADE_BASE;
        return packed < 0 || packed >= SccNetworkAntennaBlockEntity.UPGRADE_SLOTS * UPGRADE_MODES
                ? -1 : packed % UPGRADE_MODES;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) return true;
        if (id >= ACTION_UPGRADE_BASE
                && id < ACTION_UPGRADE_BASE + SccNetworkAntennaBlockEntity.UPGRADE_SLOTS * UPGRADE_MODES) {
            return upgrade(player, upgradeSlotOf(id), upgradeModeOf(id));
        }
        if (id != ACTION_LINK && id != ACTION_UNLINK) return false;
        if (!player.level().hasChunkAt(pos)
                || !(player.level().getBlockEntity(pos) instanceof SccNetworkAntennaBlockEntity antenna)) {
            return false;
        }
        if (!WirelessAccess.canConfigure(player, antenna)) {
            player.displayClientMessage(Component.translatable("scc.msg.wireless.permission"), true);
            return true;
        }
        ItemStack stack = linkSlot.getItem(0);
        if (stack.isEmpty()) {
            player.displayClientMessage(Component.translatable("scc.msg.antenna.empty"), true);
            return true;
        }
        if (!(stack.getItem() instanceof WirelessTerminalItem)) {
            player.displayClientMessage(Component.translatable("scc.msg.antenna.unsupported", stack.getHoverName()), true);
            return true;
        }
        if (id == ACTION_LINK) {
            WirelessAccess.link(stack, pos, player.level().dimension());
            player.displayClientMessage(Component.translatable("scc.msg.antenna.linked", stack.getHoverName()), true);
        } else {
            WirelessAccess.unlink(stack);
            player.displayClientMessage(Component.translatable("scc.msg.antenna.unlinked", stack.getHoverName()), true);
        }
        broadcastChanges();
        return true;
    }

    /**
     * One upgrade per plain click, the whole slot per Shift-click. Inserting takes the
     * upgrade from the cursor (then the inventory, then creative); extracting gives it
     * back to the player. It never runs in a loop over the level limit.
     */
    private boolean upgrade(Player player, int slot, int mode) {
        Level level = player.level();
        if (!level.hasChunkAt(pos)
                || !(level.getBlockEntity(pos) instanceof SccNetworkAntennaBlockEntity antenna)) {
            return false;
        }
        if (!WirelessAccess.canConfigure(player, antenna)) {
            player.displayClientMessage(Component.translatable("scc.msg.wireless.permission"), true);
            return true;
        }
        Item upgrade = SccRangeUpgradeItem.itemFor(slot);
        if (upgrade == null) return false;
        boolean inserting = mode == UPGRADE_INSERT || mode == UPGRADE_INSERT_ALL;
        int limit = mode == UPGRADE_INSERT_ALL || mode == UPGRADE_EXTRACT_ALL
                ? Integer.MAX_VALUE : 1;

        if (inserting) {
            ItemStack carried = getCarried();
            if (!carried.isEmpty() && !carried.is(upgrade)) return true;
            if (antenna.upgradeRoom(slot) <= 0) {
                player.displayClientMessage(Component.translatable("scc.msg.antenna.full"), true);
                return true;
            }
            boolean creative = player.getAbilities().instabuild;
            int moved = 0;
            while (moved < limit) {
                ItemStack source = findUpgrade(player, upgrade);
                if (source.isEmpty() && !creative) break;
                if (!antenna.insertUpgrade(slot)) break;
                if (!source.isEmpty()) {
                    if (source == getCarried()) {
                        // Replace the carried stack instead of shrinking it in place:
                        // the server compares the object to decide whether to resync it.
                        int left = source.getCount() - 1;
                        setCarried(left <= 0 ? ItemStack.EMPTY : source.copyWithCount(left));
                    } else {
                        source.shrink(1);
                    }
                }
                moved++;
            }
        } else {
            if (antenna.upgradeCount(slot) <= 0) {
                player.displayClientMessage(Component.translatable("scc.msg.antenna.empty"), true);
                return true;
            }
            for (int moved = 0; moved < limit && antenna.extractUpgrade(slot); moved++) {
                ItemStack taken = new ItemStack(upgrade);
                if (!player.getInventory().add(taken)) player.drop(taken, false);
            }
        }
        if (player.containerMenu == this) broadcastChanges();
        return true;
    }

    /**
     * Cursor first, then the player inventory - but only while the cursor is empty
     * (a different item on the cursor must not silently pull something else in).
     */
    private ItemStack findUpgrade(Player player, Item upgrade) {
        ItemStack carried = getCarried();
        if (!carried.isEmpty()) return carried.is(upgrade) ? carried : ItemStack.EMPTY;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(upgrade)) return stack;
        }
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        if (!source.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = source.getItem();
        ItemStack original = stack.copy();
        if (index == 0) {
            if (!moveItemStackTo(stack, 1, slots.size(), true)) return ItemStack.EMPTY;
        } else if (source.mayPlace(stack)) {
            if (!moveItemStackTo(stack, 0, 1, false)) return ItemStack.EMPTY;
        } else if (index < 28) {
            if (!moveItemStackTo(stack, 28, 37, false)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, 1, 28, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) source.set(ItemStack.EMPTY);
        else source.setChanged();
        return original;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!player.level().isClientSide) {
            ItemStack stack = linkSlot.removeItemNoUpdate(0);
            if (!stack.isEmpty() && !player.getInventory().add(stack)) player.drop(stack, false);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        if (!player.level().hasChunkAt(pos)
                || !(player.level().getBlockEntity(pos) instanceof SccNetworkAntennaBlockEntity antenna)
                || player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) > 64.0D) {
            return false;
        }
        return WirelessAccess.canConfigure(player, antenna);
    }
}
