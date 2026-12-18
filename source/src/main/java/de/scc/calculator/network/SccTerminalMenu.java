package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageUtil;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Server-authoritative menu for wired, cable-bus hosted and wireless SCC terminals.
 *
 * <p>The original 1.7.1 menu carries the resizable storage geometry in the menu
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

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (wireless && player instanceof ServerPlayer serverPlayer) WirelessPose.clear(serverPlayer);
    }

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
        int before = source.getItem().getCount();
        ItemStack remainder = view.insert(source.getItem().copy(), false);
        source.set(remainder);
        if (remainder.getCount() < before) SccAdvancements.itemStored(serverPlayer);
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

    /** Original terminal stop action (tab and jobs panel): cancel the owner's craft jobs. */
    public static final int ACTION_STOP_CRAFT = 2_000_008;

    /** Original {@code TerminalMenu.drainAction}: drain carried fluid into the network. */
    public static final int ACTION_DRAIN_CARRIED = 2_000_009;
    public static final int ACTION_DRAIN_CARRIED_ONE = 2_000_015;
    public static final int ACTION_DRAIN_CARRIED_STORE = 2_000_016;

    public static int drainAction(boolean one, boolean store) {
        return store ? ACTION_DRAIN_CARRIED_STORE : (one ? ACTION_DRAIN_CARRIED_ONE : ACTION_DRAIN_CARRIED);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id == ACTION_STOP_CRAFT) {
            if (!(player instanceof ServerPlayer serverPlayer) || !stillValid(player)) return false;
            ServerLevel level = WirelessAccess.networkLevel(serverPlayer, pos);
            if (level == null || !level.hasChunkAt(pos)) return false;
            int stopped = stopOwnCraftJobs(level, SccNetworkCache.view(level, pos), serverPlayer, pos);
            SccNotices.say(player, Component.translatable("scc.msg.craft.stopped", stopped));
            return true;
        }
        if (id != ACTION_DRAIN_CARRIED && id != ACTION_DRAIN_CARRIED_ONE && id != ACTION_DRAIN_CARRIED_STORE) {
            return false;
        }
        if (!(player instanceof ServerPlayer serverPlayer) || !stillValid(player)) return false;
        ServerLevel level = WirelessAccess.networkLevel(serverPlayer, pos);
        if (level == null || !level.hasChunkAt(pos)) return false;
        SccNetworkView view = SccNetworkCache.view(level, pos);
        if (!SccSecurity.check(serverPlayer, view, SccSecurity.Right.PUT)) return true;
        Storage<FluidVariant> target = view.fluidTransferStorage();
        if (target == null) return false;
        Storage<FluidVariant> source = ContainerItemContext.ofPlayerCursor(serverPlayer, this)
                .find(FluidStorage.ITEM);
        if (source == null) return false;
        long limit = id == ACTION_DRAIN_CARRIED_ONE ? FluidBuckets.BUCKET : Long.MAX_VALUE;
        long moved = 0L;
        try (Transaction transaction = SccTransactions.open()) {
            moved = StorageUtil.move(source, target, variant -> true, limit, transaction);
            if (moved > 0L) transaction.commit();
        } catch (RuntimeException ignored) {
            moved = 0L;
        }
        if (moved <= 0L) return false;
        if (id == ACTION_DRAIN_CARRIED_STORE) {
            ItemStack result = getCarried();
            if (!result.isEmpty()) setCarried(view.insert(result, false));
        }
        broadcastChanges();
        return true;
    }

    /**
     * Cancels the player's queued plans on every terminal reachable through the
     * network; shared by the stop button of both terminal menus.
     */
    static int stopOwnCraftJobs(Level level, SccNetworkView view, Player player, BlockPos pos) {
        long gameTime = level.getGameTime();
        int stopped = 0;
        List<BlockPos> terminals = view.terminals();
        if (terminals.isEmpty()) terminals = List.of(pos);
        for (BlockPos terminalPos : terminals) {
            // Hosted terminals share the bus position, so resolve through findAt().
            SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, terminalPos);
            if (terminal == null) continue;
            for (SccCraftJobQueue.Job job : terminal.craftJobs().jobs()) {
                if (job.terminal() || !player.getUUID().toString().equals(job.owner())) continue;
                if (terminal.craftJobs().cancel(job.id(), player.getUUID(), gameTime)) {
                    terminal.setChanged();
                    stopped++;
                }
            }
        }
        return stopped;
    }
}
