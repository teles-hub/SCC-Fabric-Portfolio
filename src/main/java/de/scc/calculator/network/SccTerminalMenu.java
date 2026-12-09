package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Server-authoritative menu for wired, cable-bus hosted and wireless SCC terminals.
 *
 * <p>The original 1.6.5 menu carries the resizable storage geometry in the menu
 * opening data, so both sides create identical player-inventory slots before the
 * first frame. Resizing persists the per-player rows/cols and reopens the menu,
 * exactly like the original {@code TerminalLayoutPayload} flow.</p>
 */
public final class SccTerminalMenu extends AbstractContainerMenu implements SccTerminalView {
    private final BlockPos pos;
    @org.jetbrains.annotations.Nullable private final ResourceKey<Level> remoteDimension;
    private final boolean wireless;
    private final boolean wirelessCrafting;
    private final int rows;
    private final int cols;
    private final int shift;

    public SccTerminalMenu(int containerId, Inventory playerInventory, TerminalMenuOpenData openingData) {
        this(containerId, playerInventory, openingData.pos(), openingData.dimension(),
                openingData.wireless(), openingData.wirelessCrafting(),
                openingData.rows(), openingData.cols());
    }

    /** Compatibility constructor for direct/local menu creation in production code. */
    public SccTerminalMenu(int containerId, Inventory playerInventory, BlockPos pos) {
        this(containerId, playerInventory, pos, null, false, false,
                SccTerminalLayouts.DEFAULT_ROWS, SccTerminalLayouts.DEFAULT_COLS);
    }

    public SccTerminalMenu(int containerId, Inventory playerInventory, BlockPos pos,
                           @org.jetbrains.annotations.Nullable ResourceKey<Level> dimension,
                           boolean wireless) {
        this(containerId, playerInventory, pos, dimension, wireless, false,
                SccTerminalLayouts.DEFAULT_ROWS, SccTerminalLayouts.DEFAULT_COLS);
    }

    public SccTerminalMenu(int containerId, Inventory playerInventory, BlockPos pos,
                           @org.jetbrains.annotations.Nullable ResourceKey<Level> dimension,
                           boolean wireless, boolean wirelessCrafting) {
        this(containerId, playerInventory, pos, dimension, wireless, wirelessCrafting,
                SccTerminalLayouts.DEFAULT_ROWS, SccTerminalLayouts.DEFAULT_COLS);
    }

    public SccTerminalMenu(int containerId, Inventory playerInventory, BlockPos pos,
                           @org.jetbrains.annotations.Nullable ResourceKey<Level> dimension,
                           boolean wireless, boolean wirelessCrafting, int rows, int cols) {
        super(SccMenus.TERMINAL.get(), containerId);
        this.pos = pos.immutable();
        this.remoteDimension = dimension;
        this.wireless = wireless;
        this.wirelessCrafting = wirelessCrafting;
        this.rows = SccTerminalLayouts.clampRows(rows);
        this.cols = SccTerminalLayouts.clampCols(cols);
        this.shift = (this.rows - 6) * 18;
        addPlayerInventory(playerInventory);
    }

    public BlockPos pos() { return pos; }
    @org.jetbrains.annotations.Nullable public ResourceKey<Level> remoteDimension() { return remoteDimension; }
    public boolean wireless() { return wireless; }
    public boolean wirelessCrafting() { return wirelessCrafting; }

    public int rows() { return rows; }
    public int cols() { return cols; }
    public int shift() { return shift; }

    public static int widthOf(int cols) {
        return 8 + SccTerminalLayouts.clampCols(cols) * 18 + 24;
    }

    public static int invX(int cols) {
        return 8 + (SccTerminalLayouts.clampCols(cols) - 9) * 18 / 2;
    }

    private void addPlayerInventory(Inventory inventory) {
        int inventoryX = invX(cols);
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        inventoryX + column * 18, 146 + shift + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column,
                    inventoryX + column * 18, 146 + shift + 58));
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        if (!source.hasItem()) return ItemStack.EMPTY;
        // The original terminal routes shift-clicks from the player inventory
        // straight into the network storage instead of reshuffling the inventory.
        if (player.level().isClientSide || !(player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)) {
            return ItemStack.EMPTY;
        }
        if (wireless && WirelessAccess.refuseOwnTerminal(player, source.getItem(), pos, remoteDimension)) {
            return ItemStack.EMPTY;
        }
        net.minecraft.server.level.ServerLevel level = WirelessAccess.networkLevel(serverPlayer, pos);
        if (level == null || !level.hasChunkAt(pos)) return ItemStack.EMPTY;
        SccNetworkView view = SccNetworkCache.view(level, pos);
        if (view.truncated()) return ItemStack.EMPTY;
        ItemStack remainder = view.insert(source.getItem().copy(), false);
        source.set(remainder);
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        if (wireless) {
            return player instanceof net.minecraft.server.level.ServerPlayer serverPlayer
                    && remoteDimension != null
                    && WirelessAccess.stillValid(serverPlayer, pos, remoteDimension, wirelessCrafting);
        }
        if (!player.level().hasChunkAt(pos)) return false;
        boolean localRange = player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D;
        if (!localRange) return false;
        var state = player.level().getBlockState(pos);
        if (state.is(de.scc.calculator.registry.SccNetworkBlocks.NETWORK_ANTENNA.get())) {
            return player instanceof net.minecraft.server.level.ServerPlayer serverPlayer
                    && WirelessAccess.ownerCanAccess(serverPlayer, pos, player.level().dimension());
        }
        if (state.is(de.scc.calculator.registry.SccNetworkBlocks.TERMINAL.get())) return true;
        if (player.level().getBlockEntity(pos) instanceof SccCableBusBlockEntity bus) {
            return bus.parts().stream().anyMatch(SccTerminalBlockEntity.class::isInstance);
        }
        return false;
    }
}
