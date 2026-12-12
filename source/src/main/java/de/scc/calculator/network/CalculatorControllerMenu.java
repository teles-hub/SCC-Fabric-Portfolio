package de.scc.calculator.network;

import de.scc.calculator.network.payload.ControllerRemotePayload;
import de.scc.calculator.platform.PlatformNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;

/**
 * Server-authoritative configuration menu of the Calculator Controller.
 *
 * <p>Ported from the original {@code CalculatorControllerMenu}. The original
 * carried no item slots; the Fabric port adds vanilla data slots so the screen
 * can read the live buffer, rate and upgrade counters even when the controller
 * is hosted on a Cable Bus. Remote terminals keep the original chunk ticket and
 * periodic {@link ControllerRemotePayload} resync.</p>
 */
public final class CalculatorControllerMenu extends AbstractContainerMenu {
    public static final int DATA_ENERGY = 0;      // 4 slots (long)
    public static final int DATA_CAPACITY = 4;    // 4 slots (long)
    public static final int DATA_RATE = 8;        // 2 slots (hundredths of FE/t)
    public static final int DATA_NODES = 10;
    public static final int DATA_ONLINE = 11;
    public static final int DATA_UPGRADE_TARGET = 12;
    public static final int DATA_UPGRADE_DONE = 13;
    public static final int DATA_UPGRADE_TOTAL = 14;
    public static final int DATA_UPGRADE_ACTIVE = 15;
    public static final int DATA_COUNT = 16;

    public static final int ACTION_POWER_TOGGLE = 1;
    public static final int ACTION_POWER_RESET = 2;
    public static final int ACTION_UPGRADE_STOP = 3;

    private static final TicketType<ChunkPos> KEEP =
            TicketType.create("scc_remote_controller", Comparator.comparingLong(ChunkPos::toLong), 200);

    private final BlockPos pos;
    private final boolean remote;
    private final boolean crafting;
    @Nullable private ResourceKey<Level> controllerDim;
    @Nullable private BlockPos antennaPos;
    @Nullable private ResourceKey<Level> antennaDim;
    @Nullable private final Player player;
    private final SccHostedNetworkPart.MenuData data;
    private int syncTimer;

    /**
     * Opening data of the controller menu: the controller position plus the
     * remote-session flags the original {@code writeOpen} wrote. Antenna and
     * controller dimensions stay server-side and are not sent.
     */
    public record OpenData(BlockPos pos, boolean remote, boolean crafting) {
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenData> STREAM_CODEC =
                StreamCodec.of(OpenData::encode, OpenData::decode);

        public OpenData {
            if (pos == null) throw new IllegalArgumentException("Missing controller position");
            pos = pos.immutable();
        }

        public static OpenData local(BlockPos pos) {
            return new OpenData(pos, false, false);
        }

        private static void encode(RegistryFriendlyByteBuf buffer, OpenData data) {
            buffer.writeBlockPos(data.pos());
            buffer.writeBoolean(data.remote());
            buffer.writeBoolean(data.crafting());
        }

        private static OpenData decode(RegistryFriendlyByteBuf buffer) {
            BlockPos pos = buffer.readBlockPos();
            boolean remote = buffer.readBoolean();
            boolean crafting = buffer.readBoolean();
            return new OpenData(pos, remote, crafting);
        }
    }

    public CalculatorControllerMenu(int containerId, Inventory inventory, BlockPos pos) {
        this(containerId, inventory, pos, false, false);
    }

    public CalculatorControllerMenu(int containerId, Inventory inventory, BlockPos pos,
                                    boolean remote, boolean crafting) {
        super(ControllerRegistry.CONTROLLER_MENU.get(), containerId);
        this.pos = pos.immutable();
        this.remote = remote;
        this.crafting = crafting;
        this.player = inventory.player;
        this.data = new SccHostedNetworkPart.MenuData(DATA_COUNT, this::addDataSlot);
    }

    public static CalculatorControllerMenu read(int containerId, Inventory inventory, OpenData data) {
        return data.remote()
                ? new CalculatorControllerMenu(containerId, inventory, data.pos(), true, data.crafting())
                : new CalculatorControllerMenu(containerId, inventory, data.pos());
    }

    public static CalculatorControllerMenu remote(int containerId, Inventory inventory, BlockPos pos,
                                                  ResourceKey<Level> controllerDim, BlockPos antennaPos,
                                                  ResourceKey<Level> antennaDim, boolean crafting) {
        CalculatorControllerMenu menu = new CalculatorControllerMenu(containerId, inventory, pos, true, crafting);
        menu.controllerDim = controllerDim;
        menu.antennaPos = antennaPos;
        menu.antennaDim = antennaDim;
        return menu;
    }

    public BlockPos pos() { return pos; }
    public boolean remote() { return remote; }
    public boolean crafting() { return crafting; }

    /** The controller level while this menu is a remote session, otherwise null. */
    @Nullable
    public static ServerLevel remoteOpen(@Nullable ServerPlayer player, @Nullable BlockPos pos) {
        if (player == null || pos == null || player.getServer() == null) return null;
        if (!(player.containerMenu instanceof CalculatorControllerMenu menu) || !menu.remote) return null;
        return menu.pos.equals(pos) && menu.controllerDim != null
                ? player.getServer().getLevel(menu.controllerDim) : null;
    }

    /** Keeps the controller's chunk loaded while a remote terminal watches it. */
    public static void keep(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos)) return;
        ChunkPos chunk = new ChunkPos(pos);
        level.getChunkSource().addRegionTicket(KEEP, chunk, 2, chunk);
        if (!level.isLoaded(pos)) level.getChunk(chunk.x, chunk.z);
    }

    @Nullable
    public CalculatorControllerBlockEntity controller() {
        if (player == null || player.level() == null) return null;
        return CalculatorControllerBlockEntity.findAt(player.level(), pos);
    }

    public long energy() { return data.wideValue(DATA_ENERGY); }
    public long capacity() { return data.wideValue(DATA_CAPACITY); }
    public int rateHundredths() { return data.joined(DATA_RATE); }
    public int nodes() { return data.get(DATA_NODES); }
    public boolean online() { return data.flag(DATA_ONLINE); }

    @Nullable
    public SccTier upgradeTarget() {
        int ordinal = data.get(DATA_UPGRADE_TARGET) - 1;
        SccTier[] tiers = SccTier.values();
        return ordinal < 0 || ordinal >= tiers.length ? null : tiers[ordinal];
    }

    public int upgradeDone() { return data.get(DATA_UPGRADE_DONE); }
    public int upgradeTotal() { return data.get(DATA_UPGRADE_TOTAL); }
    public boolean upgradeActive() { return data.flag(DATA_UPGRADE_ACTIVE); }

    @Override
    public void broadcastChanges() {
        if (player != null && player.level() != null && !player.level().isClientSide) {
            CalculatorControllerBlockEntity controller = controller();
            if (controller != null) publish(controller);
        }
        super.broadcastChanges();

        if (remote && player instanceof ServerPlayer serverPlayer
                && controllerDim != null && serverPlayer.getServer() != null) {
            if (syncTimer-- <= 0) {
                syncTimer = 20;
                ServerLevel level = serverPlayer.getServer().getLevel(controllerDim);
                if (level != null) {
                    keep(level, pos);
                    if (level.getBlockEntity(pos) instanceof CalculatorControllerBlockEntity controller) {
                        PlatformNetwork.sendToPlayer(serverPlayer,
                                new ControllerRemotePayload(pos, controller.getUpdateTag(level.registryAccess())));
                    }
                }
            }
        }
    }

    private void publish(CalculatorControllerBlockEntity controller) {
        data.wide(DATA_ENERGY, controller.stored());
        data.wide(DATA_CAPACITY, controller.capacity());
        data.split(DATA_RATE, (int) Math.min(Integer.MAX_VALUE, controller.ratePerTick()));
        data.set(DATA_NODES, controller.nodeCount());
        data.flag(DATA_ONLINE, controller.online());
        data.set(DATA_UPGRADE_TARGET,
                controller.upgradeTarget() == null ? 0 : controller.upgradeTarget().ordinal() + 1);
        data.set(DATA_UPGRADE_DONE, controller.upgradeDone());
        data.set(DATA_UPGRADE_TOTAL, controller.upgradeTotal());
        data.flag(DATA_UPGRADE_ACTIVE, controller.upgradeTarget() != null);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) return true;
        CalculatorControllerBlockEntity controller = controller();
        if (controller == null || !stillValid(player)) return false;
        if (!controller.may(player, SecurityTerminalAcl.Right.BUILD)) return false;
        switch (id) {
            case ACTION_POWER_TOGGLE -> {
                controller.applyPower(controller.ledger().enabled() ? "off" : "on");
                return true;
            }
            case ACTION_POWER_RESET -> {
                controller.applyPower("reset");
                return true;
            }
            case ACTION_UPGRADE_STOP -> {
                controller.stopUpgrade();
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        if (remote) {
            if (player.level().isClientSide || antennaPos == null || antennaDim == null) return false;
            if (!(player instanceof ServerPlayer serverPlayer) || serverPlayer.getServer() == null) return false;
            ServerLevel antennaLevel = serverPlayer.getServer().getLevel(antennaDim);
            if (antennaLevel == null || !antennaLevel.hasChunkAt(antennaPos)) return false;
            if (!(antennaLevel.getBlockEntity(antennaPos) instanceof SccNetworkAntennaBlockEntity antenna)) return false;
            return WirelessAccess.inRange(player, antenna, antennaDim)
                    && WirelessAccess.allowsAccess(serverPlayer, antennaPos, antennaDim);
        }
        if (CalculatorControllerBlockEntity.findAt(player.level(), pos) == null) return false;
        return player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) <= 64.0D;
    }
}
