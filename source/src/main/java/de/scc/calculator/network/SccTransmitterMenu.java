package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.UUID;

/**
 * Reach-upgrade and status menu for the wireless transmitter.
 *
 * <p>The original transmitter was a standalone panel driven by
 * {@code TransmitterActionPayload}; the Fabric port keeps the same three
 * virtual upgrade slots and power readout in a compact container menu and
 * carries the panel actions as menu buttons so upgrade, default-toggle and
 * relink clicks stay server-authoritative.</p>
 */
public final class SccTransmitterMenu extends AbstractContainerMenu implements ModuleSlots.Menu {
    public static final int UPGRADE_SLOTS = 3;
    public static final int ACTION_TOGGLE_DEFAULT = 1;
    public static final int ACTION_RELINK = 2;
    private static final int DATA_POWER_LO = 0;
    private static final int DATA_POWER_HI = 1;
    private static final int DATA_RECEIVERS = 2;
    private static final int DATA_DEFAULT = 3;
    private static final int DATA_MOVABLE = 4;
    private static final int DATA_UNKNOWN = 5;
    private static final int DATA_CONFIGURE = 6;
    private static final int DATA_COUNT = 7;
    private final BlockPos pos;
    private final ContainerData data;
    private long receiverTick = Long.MIN_VALUE;
    private Map<GlobalPos, SccWirelessDirectory.Rx> receiverSnapshot = Map.of();

    public SccTransmitterMenu(int syncId, Inventory inventory, BlockPos pos) {
        super(SccMenus.TRANSMITTER.get(), syncId);
        this.pos = pos.immutable();
        Level level = inventory.player.level();
        Player player = inventory.player;
        this.data = level.isClientSide ? new SimpleContainerData(DATA_COUNT) : new ContainerData() {
            @Override public int get(int index) {
                if (!(level.getBlockEntity(pos) instanceof SccWirelessTransmitterBlockEntity transmitter)) return 0;
                int power = SccPower.costOf(transmitter);
                return switch (index) {
                    case DATA_POWER_LO -> power & 0xFFFF;
                    case DATA_POWER_HI -> (power >>> 16) & 0xFFFF;
                    case DATA_RECEIVERS -> transmitter.receiverCount();
                    case DATA_DEFAULT -> isDefault(level, player, pos) ? 1 : 0;
                    case DATA_MOVABLE -> movable(level, player, pos);
                    case DATA_UNKNOWN -> unknown(level, pos);
                    case DATA_CONFIGURE -> WirelessAccess.canConfigure(player, transmitter) ? 1 : 0;
                    default -> 0;
                };
            }

            @Override public void set(int index, int value) { }

            @Override public int getCount() { return DATA_COUNT; }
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

    /** Server-resolved configuration right, synced so the client buttons match the ACL. */
    public boolean canConfigure() { return data.get(DATA_CONFIGURE) != 0; }

    public int powerHundredths() {
        return (data.get(DATA_POWER_LO) & 0xFFFF) | ((data.get(DATA_POWER_HI) & 0xFFFF) << 16);
    }

    public int receiverCount() {
        return data.get(DATA_RECEIVERS);
    }

    public boolean isDefault() {
        return data.get(DATA_DEFAULT) != 0;
    }

    public int movable() {
        return data.get(DATA_MOVABLE);
    }

    public int unknown() {
        return data.get(DATA_UNKNOWN);
    }

    private static boolean isDefault(Level level, Player player, BlockPos pos) {
        MinecraftServer server = level.getServer();
        return server != null && SccWirelessDirectory.get(server).isDefault(player.getUUID(), level.dimension(), pos);
    }

    /** One directory snapshot per tick: the three panel data slots are polled together. */
    private Map<GlobalPos, SccWirelessDirectory.Rx> receivers(Level level) {
        long now = level.getGameTime();
        if (now != receiverTick) {
            receiverTick = now;
            MinecraftServer server = level.getServer();
            receiverSnapshot = server == null ? Map.of() : SccWirelessDirectory.get(server).receivers();
        }
        return receiverSnapshot;
    }

    private int movable(Level level, Player player, BlockPos pos) {
        MinecraftServer server = level.getServer();
        if (server == null) return 0;
        SccWirelessDirectory directory = SccWirelessDirectory.get(server);
        GlobalPos target = GlobalPos.of(level.dimension(), pos);
        int count = 0;
        for (Map.Entry<GlobalPos, SccWirelessDirectory.Rx> entry : receivers(level).entrySet()) {
            SccWirelessDirectory.Rx rx = entry.getValue();
            if (target.equals(rx.link()) || directory.pendingTo(entry.getKey(), target)) continue;
            if (player.getUUID().equals(rx.owner())) count++;
        }
        return count;
    }

    private int unknown(Level level, BlockPos pos) {
        MinecraftServer server = level.getServer();
        if (server == null) return 0;
        SccWirelessDirectory directory = SccWirelessDirectory.get(server);
        GlobalPos target = GlobalPos.of(level.dimension(), pos);
        int count = 0;
        for (Map.Entry<GlobalPos, SccWirelessDirectory.Rx> entry : receivers(level).entrySet()) {
            SccWirelessDirectory.Rx rx = entry.getValue();
            if (target.equals(rx.link()) || directory.pendingTo(entry.getKey(), target)) continue;
            if (rx.owner() == null && rx.link() != null) count++;
        }
        return count;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) return true;
        if (id != ACTION_TOGGLE_DEFAULT && id != ACTION_RELINK) return false;
        if (!(player.level().getBlockEntity(pos) instanceof SccWirelessTransmitterBlockEntity transmitter)) return false;
        if (!stillValid(player)) return false;
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        SccWirelessDirectory directory = SccWirelessDirectory.get(server);
        GlobalPos target = GlobalPos.of(player.level().dimension(), pos);
        if (id == ACTION_TOGGLE_DEFAULT) {
            if (target.equals(directory.defaultOf(player.getUUID()))) {
                directory.clearDefault(player.getUUID());
                SccNotices.say(player, Component.translatable("scc.msg.transmitter.default.off"));
            } else if (WirelessAccess.canConfigure(player, transmitter)) {
                directory.setDefault(player.getUUID(), target);
                SccNotices.say(player, Component.translatable("scc.msg.transmitter.default.on",
                        pos.getX(), pos.getY(), pos.getZ()));
            }
        } else {
            relink(player, server, directory, target);
        }
        broadcastChanges();
        return true;
    }

    /**
     * Port of {@code TransmitterPanel.relinkAll}: moves every receiver owned by
     * the player to this transmitter, queues unloaded chunks and forgets dead
     * entries. The original result rows go back through a payload that this
     * port does not have, so only the chat notice and the updated menu data
     * remain.
     */
    private static void relink(Player player, MinecraftServer server, SccWirelessDirectory directory, GlobalPos target) {
        int moved = 0;
        int later = 0;
        int skipped = 0;
        for (Map.Entry<GlobalPos, SccWirelessDirectory.Rx> entry : directory.receivers().entrySet()) {
            GlobalPos receiverPos = entry.getKey();
            SccWirelessDirectory.Rx rx = entry.getValue();
            if (target.equals(rx.link()) || directory.pendingTo(receiverPos, target)) continue;
            UUID owner = rx.owner();
            if (owner == null) {
                if (rx.link() != null) skipped++;
                continue;
            }
            if (!owner.equals(player.getUUID())) continue;
            ServerLevel receiverLevel = server.getLevel(receiverPos.dimension());
            if (receiverLevel == null) {
                directory.forget(receiverPos.dimension(), receiverPos.pos());
                skipped++;
            } else if (!receiverLevel.isLoaded(receiverPos.pos())) {
                directory.putPending(receiverPos, target);
                later++;
            } else if (receiverLevel.getBlockEntity(receiverPos.pos()) instanceof SccWirelessReceiverBlockEntity receiver) {
                if (receiver.owner() == null) receiver.setOwner(player.getUUID());
                receiver.link(target.pos(), target.dimension());
                moved++;
            } else {
                directory.forget(receiverPos.dimension(), receiverPos.pos());
                skipped++;
            }
        }
        directory.setDefault(player.getUUID(), target);
        SccNotices.say(player, Component.translatable("scc.msg.transmitter.relinked", moved, later, skipped));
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
