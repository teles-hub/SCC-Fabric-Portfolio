package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Reach-upgrade and status menu for the wireless transmitter.
 *
 * <p>The original transmitter was a standalone panel; the Fabric port keeps
 * the same three virtual upgrade slots and power readout in a compact
 * container menu so upgrade clicks stay server-authoritative.</p>
 */
public final class SccTransmitterMenu extends AbstractContainerMenu implements ModuleSlots.Menu {
    public static final int UPGRADE_SLOTS = 3;
    private final BlockPos pos;
    private final ContainerData data;

    public SccTransmitterMenu(int syncId, Inventory inventory, BlockPos pos) {
        super(SccMenus.TRANSMITTER.get(), syncId);
        this.pos = pos.immutable();
        Level level = inventory.player.level();
        this.data = level.isClientSide ? new SimpleContainerData(3) : new ContainerData() {
            @Override public int get(int index) {
                if (!(level.getBlockEntity(pos) instanceof SccWirelessTransmitterBlockEntity transmitter)) return 0;
                int power = SccPower.costOf(transmitter);
                return switch (index) {
                    case 0 -> power & 0xFFFF;
                    case 1 -> (power >>> 16) & 0xFFFF;
                    default -> transmitter.receiverCount();
                };
            }

            @Override public void set(int index, int value) { }

            @Override public int getCount() { return 3; }
        };
        addDataSlots(data);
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

    public int powerHundredths() {
        return (data.get(0) & 0xFFFF) | ((data.get(1) & 0xFFFF) << 16);
    }

    public int receiverCount() {
        return data.get(2);
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        // The menu only carries the player inventory; virtual upgrade slots are payload-driven.
        return ItemStack.EMPTY;
    }

    @Override public BlockPos moduleHostPos() { return pos; }

    @Override public int moduleSlotOf(int index) {
        return index < 0 && index >= -UPGRADE_SLOTS ? -1 - index : -1;
    }

    @Override
    public boolean stillValid(Player player) {
        if (!player.level().hasChunkAt(pos)
                || !(player.level().getBlockEntity(pos) instanceof SccWirelessTransmitterBlockEntity transmitter)) {
            return false;
        }
        return player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D
                && WirelessAccess.canConfigure(player, transmitter);
    }
}
