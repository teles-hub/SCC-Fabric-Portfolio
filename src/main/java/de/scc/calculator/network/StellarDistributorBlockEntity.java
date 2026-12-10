package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.SccServerConfig;
import de.scc.calculator.platform.storage.SccTransactions;
import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.registry.SccBlockEntities;
import de.scc.calculator.registry.SccItems;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.item.PlayerInventoryStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import team.reborn.energy.api.EnergyStorage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Stellar Distributor core.
 *
 * <p>Fabric port of SCC 1.6.5 {@code StellarDistributorBlockEntity}. It hands the
 * network's FE to nearby machines, charges players' gear and keeps the same NBT,
 * limits and target bookkeeping. NeoForge capabilities are replaced by Team
 * Reborn {@link EnergyStorage} lookups, {@code NetworkBlockEntity} by
 * {@link SccNetworkBlockEntity}, and the power grid by {@link PowerLedger}.</p>
 */
public class StellarDistributorBlockEntity extends SccNetworkBlockEntity implements ModuleSlots.Host {
    public static final int SLOT_RANGE = 0;
    public static final int SLOT_FE = 1;
    public static final int SLOT_SOURCE = 2;
    public static final int SLOT_CHARGE = 3;
    public static final int SLOTS = 4;
    public static final int BASE_RANGE = 16;
    public static final int RANGE_PER_UPGRADE = 32;
    public static final int MAX_RANGE_UPGRADES = 8;
    public static final int MAX_RANGE = 256;
    private static final int EVERY = 10;
    private static final int RESCAN = 100;
    private static final int FULL_SKIP = 40;
    private static final int FULL_BACKOFF_MAX = 8;
    private static final long MIN_FULL_OFFER = 100L;
    private static final int ITEMS_PER_PLAYER = 6;
    public static final int SHOWN = 200;
    public static final int MAX_LINKS = 1024;
    public static final int[] RESERVES = new int[]{0, 10, 25, 50, 75};
    private static final int GLOW_TICKS = 25;

    private final SccItemStackHandler upgrades = new SccItemStackHandler(SLOTS) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return StellarDistributorBlockEntity.fits(slot, stack);
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot == SLOT_RANGE ? 8 : 1;
        }

        @Override
        protected void onContentsChanged(int slot) {
            StellarDistributorBlockEntity.this.upgradesChanged();
        }
    };
    private boolean linked;
    private boolean batteries;
    private boolean refillTanks = true;
    private int reserve;
    private final Set<GlobalPos> links = new LinkedHashSet<>();
    private final Set<GlobalPos> excluded = new LinkedHashSet<>();
    public static final int ST_SUPPLIED = 0;
    public static final int ST_FULL = 1;
    public static final int ST_BATTERY = 2;
    public static final int ST_LIMIT = 3;
    public static final int ST_NO_FE = 4;
    public static final int ST_UNLOADED = 5;
    public static final int ST_RANGE = 6;
    public static final int ST_SOURCE = 7;
    public static final int ST_OWN = 8;
    public static final int ST_IGNORED = 9;
    public static final int ST_EXCLUDED = 10;
    public static final int STATE_IDLE = 0;
    public static final int STATE_WORKING = 1;
    public static final int STATE_OFFLINE = 2;
    public static final int STATE_RESERVE = 3;
    public static final int STATE_NO_POWER = 4;
    public static final int STATE_NO_MODULE = 5;
    public static final int STATE_NO_TARGETS = 6;
    private List<StellarDistributorBlockEntity.Target> targets = new ArrayList<>();
    private List<StellarDistributorBlockEntity.Entry> skipped = new ArrayList<>();
    private boolean dirty = true;
    private int cooldown;
    private long lastScan = Long.MIN_VALUE;
    private int cursor;
    private int lastSyncHash;
    private long publishAt;
    private long deliveredPerTick;
    private long drawnPerTick;
    private int playersCharged;
    private int state = 0;
    private List<StellarDistributorBlockEntity.Entry> shown = List.of();
    private int shownSupplied;
    private int shownSkipped;
    private int shownSources;
    private boolean feeding;
    private long fedDelivered;
    private long fedDrawn;
    private long feedLeft;
    private boolean feedIdle;
    private long outDelivered;
    private long outCost;
    private boolean outShort;
    private int glow;
    private boolean warnedLimit;

    public StellarDistributorBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.STELLAR_DISTRIBUTOR.get(), pos, state);
    }

    public static boolean fits(int slot, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return switch (slot) {
            case SLOT_RANGE -> stack.is(SccItems.RANGE_UPGRADE.get())
                    || stack.is(SccItems.INFINITE_RANGE_UPGRADE.get())
                    || stack.is(SccItems.DIMENSIONAL_UPGRADE.get());
            case SLOT_FE -> stack.is(SccItems.FE_MODULE.get());
            case SLOT_SOURCE -> stack.is(SccItems.SOURCE_MODULE.get());
            case SLOT_CHARGE -> stack.is(SccItems.CHARGING_MODULE.get());
            default -> false;
        };
    }

    public SccItemStackHandler upgrades() {
        return this.upgrades;
    }

    public boolean has(int slot) {
        return fits(slot, this.upgrades.getStackInSlot(slot));
    }

    public boolean linked() {
        return this.linked;
    }

    public boolean batteries() {
        return this.batteries;
    }

    public int reserve() {
        return this.reserve;
    }

    public Set<GlobalPos> links() {
        return this.links;
    }

    public Set<GlobalPos> excluded() {
        return this.excluded;
    }

    public void setLinked(boolean value) {
        this.linked = value;
        this.settingsChanged();
    }

    public void setBatteries(boolean value) {
        this.batteries = value;
        this.settingsChanged();
    }

    public boolean refillTanks() {
        return this.refillTanks;
    }

    public void setRefillTanks(boolean value) {
        this.refillTanks = value;
        this.settingsChanged();
    }

    public void cycleReserve() {
        int current = 0;
        for (int index = 0; index < RESERVES.length; index++) {
            if (RESERVES[index] == this.reserve) {
                current = index;
            }
        }
        this.reserve = RESERVES[(current + 1) % RESERVES.length];
        this.settingsChanged();
    }

    public void clearLinks() {
        if (this.linked) {
            this.links.clear();
        } else {
            this.excluded.clear();
        }
        this.settingsChanged();
    }

    public boolean toggleExcluded(int index, int check) {
        if (!this.linked && index >= 0 && index < this.shown.size()) {
            StellarDistributorBlockEntity.Entry entry = this.shown.get(index);
            if (entry.status() == ST_SOURCE) {
                return false;
            }
            GlobalPos pos = GlobalPos.of(ResourceKey.create(Registries.DIMENSION, entry.dim()), entry.pos());
            if (linkCheck(pos) != check) {
                return false;
            }
            if (!this.excluded.remove(pos)) {
                if (this.excluded.size() >= MAX_LINKS) {
                    return false;
                }
                this.excluded.add(pos);
            }
            this.settingsChanged();
            return true;
        }
        return false;
    }

    public boolean unlink(int index, int check) {
        if (index >= 0 && index < this.links.size()) {
            int position = 0;
            for (Iterator<GlobalPos> iterator = this.links.iterator(); iterator.hasNext(); position++) {
                GlobalPos link = iterator.next();
                if (position == index) {
                    if (linkCheck(link) != check) {
                        return false;
                    }
                    iterator.remove();
                    this.settingsChanged();
                    return true;
                }
            }
        }
        return false;
    }

    public static int linkCheck(GlobalPos pos) {
        return pos.dimension().location().hashCode() * 31 + Long.hashCode(pos.pos().asLong()) & 65535;
    }

    public StellarDistributorBlockEntity.LinkResult toggleLink(Level level, BlockPos pos) {
        GlobalPos key = GlobalPos.of(level.dimension(), pos.immutable());
        if (DistributorScan.never(level.getBlockEntity(pos))
                && !this.links.contains(key) && !this.excluded.contains(key)) {
            return StellarDistributorBlockEntity.LinkResult.NEVER;
        }

        if (!this.linked) {
            if (this.excluded.remove(key)) {
                this.settingsChanged();
                return StellarDistributorBlockEntity.LinkResult.INCLUDED;
            }
            if (DistributorScan.isOwn(level.getBlockEntity(pos))) {
                return StellarDistributorBlockEntity.LinkResult.OWN;
            }
            if (this.excluded.size() >= MAX_LINKS) {
                return StellarDistributorBlockEntity.LinkResult.FULL;
            }
            this.excluded.add(key);
            this.settingsChanged();
            return StellarDistributorBlockEntity.LinkResult.EXCLUDED;
        }

        if (this.links.remove(key)) {
            this.settingsChanged();
            return StellarDistributorBlockEntity.LinkResult.REMOVED;
        }
        if (DistributorScan.isOwn(level.getBlockEntity(pos))) {
            return StellarDistributorBlockEntity.LinkResult.OWN;
        }
        if (!this.inRange(level, pos)) {
            return StellarDistributorBlockEntity.LinkResult.RANGE;
        }
        if (this.links.size() >= MAX_LINKS) {
            return StellarDistributorBlockEntity.LinkResult.FULL;
        }
        this.links.add(key);
        this.settingsChanged();
        return StellarDistributorBlockEntity.LinkResult.ADDED;
    }

    private void settingsChanged() {
        this.dirty = true;
        this.setChanged();
        this.sync();
    }

    public void upgradesChanged() {
        this.dirty = true;
        this.setChanged();
        this.sync();
    }

    public int range() {
        ItemStack stack = this.upgrades.getStackInSlot(SLOT_RANGE);
        if (stack.is(SccItems.DIMENSIONAL_UPGRADE.get())) {
            return -2;
        }
        if (stack.is(SccItems.INFINITE_RANGE_UPGRADE.get())) {
            return -1;
        }
        return stack.is(SccItems.RANGE_UPGRADE.get())
                ? Math.min(MAX_RANGE_UPGRADES, stack.getCount()) * RANGE_PER_UPGRADE : BASE_RANGE;
    }

    public boolean inRange(Level level, BlockPos pos) {
        int range = this.range();
        if (range == -2) {
            return true;
        }
        if (this.level == null || level.dimension() != this.level.dimension()) {
            return false;
        }
        return range == -1
                || Math.abs(pos.getX() - this.worldPosition.getX()) <= range
                && Math.abs(pos.getY() - this.worldPosition.getY()) <= range
                && Math.abs(pos.getZ() - this.worldPosition.getZ()) <= range;
    }

    public int lossTo(Level level, BlockPos pos) {
        SccServerConfig config = SccServerConfig.get();
        if (this.level != null && level.dimension() == this.level.dimension()) {
            int distance = Math.max(
                    Math.abs(pos.getX() - this.worldPosition.getX()),
                    Math.max(Math.abs(pos.getY() - this.worldPosition.getY()),
                            Math.abs(pos.getZ() - this.worldPosition.getZ())));
            if (distance > MAX_RANGE) {
                return config.distInfiniteLoss;
            }
            double exact = Math.sqrt(this.worldPosition.distSqr(pos));
            if (exact <= config.distLossFree) {
                return 0;
            }
            int steps = (int) Math.ceil((exact - config.distLossFree) / Math.max(1, config.distLossStep));
            return Math.max(0, Math.min(config.distLossMax, steps));
        }
        return config.distDimensionalLoss;
    }

    public long rate() {
        int rate = SccServerConfig.get().distRate(this.tier().ordinal());
        return rate <= 0 ? Long.MAX_VALUE : rate;
    }

    public int maxTargets() {
        return Math.max(1, Math.min(MAX_LINKS, SccServerConfig.get().distTargets(this.tier().ordinal())));
    }

    public int powerCost() {
        SccServerConfig config = SccServerConfig.get();
        long cost = config.distBaseCost + (long) config.distTargetCost * (this.targets.size() + this.sourceCount());
        return (int) Math.min(Integer.MAX_VALUE, cost);
    }

    public long deliveredPerTick() {
        return this.deliveredPerTick;
    }

    public long drawnPerTick() {
        return this.drawnPerTick;
    }

    public int playersCharged() {
        return this.playersCharged;
    }

    public int state() {
        return this.state;
    }

    public int feTargets() {
        return this.targets.size();
    }

    public int skippedCount() {
        return this.skipped.size();
    }

    public int sourceCount() {
        // shortcut: the Ars Nouveau reach is not part of the Fabric port, so no Source sites exist yet.
        return 0;
    }

    public List<StellarDistributorBlockEntity.Entry> shown() {
        return this.shown;
    }

    public int shownSupplied() {
        return this.shownSupplied;
    }

    public int shownSkipped() {
        return this.shownSkipped;
    }

    public int shownSources() {
        return this.shownSources;
    }

    @Override
    public SccTier tier() {
        SccTier tier = SccTierFamilies.tierOf(this.getBlockState().getBlock());
        return tier == null ? super.tier() : tier;
    }

    @Override
    public SccNetworkView network() {
        return this.level == null
                ? SccNetworkView.empty(null, this.worldPosition)
                : SccNetworkCache.view(this.level, this.worldPosition);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, StellarDistributorBlockEntity distributor) {
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        if (distributor.cooldown > 0) {
            distributor.cooldown--;
            try {
                distributor.feedTick(server);
            } catch (Throwable failure) {
                SccLog.caught("distributor", "distribution at " + pos.toShortString(), failure);
            }
        } else {
            distributor.cooldown = EVERY - 1;
            try {
                distributor.run(server);
            } catch (Throwable failure) {
                SccLog.caught("distributor", "distribution at " + pos.toShortString(), failure);
            }
        }
    }

    private void feedTick(ServerLevel level) {
        if (this.feeding && !this.feedIdle && this.feedLeft > 0L && this.has(SLOT_FE) && !this.targets.isEmpty()) {
            SccNetworkView network = this.network();
            if (network != null && network.online() && SccPowerGrid.powered(network, SccPowerGrid.DISTRIBUTOR)) {
                this.distribute(network, Math.min(this.tickBudget(), this.feedLeft), level.getGameTime());
                this.feedLeft = this.outShort ? 0L : Math.max(0L, this.feedLeft - this.outCost);
                this.fedDelivered += this.outDelivered;
                this.fedDrawn += this.outCost;
                if (this.outDelivered <= 0L) {
                    this.feedIdle = true;
                }
            }
        }
    }

    private long tickBudget() {
        return this.rate() == Long.MAX_VALUE ? 2305843009213693951L : this.rate();
    }

    private boolean reserveHit(SccNetworkView network) {
        if (this.reserve <= 0) {
            return false;
        }
        long capacity = PowerLedger.networkCapacity(network);
        return capacity > 0L && PowerLedger.networkStored(network) * 100.0 < (double) capacity * this.reserve;
    }

    private void run(ServerLevel level) {
        SccNetworkView network = this.network();
        long now = level.getGameTime();
        boolean active = this.has(SLOT_FE) || this.has(SLOT_SOURCE) || this.has(SLOT_CHARGE);
        long fedDelivered = this.fedDelivered;
        long fedDrawn = this.fedDrawn;
        this.fedDelivered = 0L;
        this.fedDrawn = 0L;
        this.feeding = false;
        this.feedLeft = 0L;
        this.feedIdle = false;
        boolean wasDirty = this.dirty;
        if (wasDirty || now - this.lastScan >= RESCAN || now < this.lastScan) {
            this.rescan(level);
            this.lastScan = now - Math.floorMod(this.worldPosition.hashCode(), 20);
            this.publishAt = 0L;
        } else if (this.has(SLOT_FE) && !this.linked) {
            int range = this.range();
            if (range == -2) {
                for (ServerLevel other : level.getServer().getAllLevels()) {
                    warmChunks(other);
                }
            } else if (range == -1) {
                warmChunks(level);
            }
        }

        this.deliveredPerTick = 0L;
        this.drawnPerTick = 0L;
        this.playersCharged = 0;
        if (!active) {
            this.finish(STATE_NO_MODULE, 0L);
        } else if (network == null || !network.online()) {
            this.finish(STATE_OFFLINE, 0L);
        } else if (!this.has(SLOT_FE) && !this.has(SLOT_CHARGE)) {
            this.finish(this.sourceCount() > 0 ? STATE_WORKING : STATE_NO_TARGETS, 0L);
        } else if (this.reserveHit(network)) {
            this.finish(STATE_RESERVE, 0L);
        } else {
            long maxTick = this.rate() == Long.MAX_VALUE ? 2305843009213693951L : this.rate() * 10L;
            long drawn = SccPowerGrid.drawPower(network, SccPowerGrid.DISTRIBUTOR, maxTick, true);
            if (drawn <= 0L) {
                this.finish(STATE_NO_POWER, 0L);
            } else {
                this.feeding = true;
                long drawnTotal = fedDrawn;
                long deliveredTotal = fedDelivered;
                long spentOnFe = 0L;
                if (this.has(SLOT_FE) && !this.targets.isEmpty()) {
                    this.distribute(network, Math.min(drawn, this.tickBudget()), now);
                    deliveredTotal += this.outDelivered;
                    drawnTotal += this.outCost;
                    spentOnFe = this.outCost;
                    this.feedIdle = this.outDelivered <= 0L;
                }

                long left = Math.min(drawn - spentOnFe, maxTick - drawnTotal);
                long charged = 0L;
                if (this.has(SLOT_CHARGE) && left > 0L) {
                    charged = this.chargePlayers(level, network, left);
                    drawnTotal += charged;
                }

                this.feedLeft = Math.max(0L, drawn - spentOnFe - charged);
                if (this.reserve > 0) {
                    long capacity = PowerLedger.networkCapacity(network);
                    double keep = (double) capacity * this.reserve / 100.0;
                    double spare = PowerLedger.networkStored(network) - keep;
                    this.feedLeft = spare <= 0.0 ? 0L : (long) Math.min(this.feedLeft, spare);
                }

                this.deliveredPerTick = deliveredTotal / 10L;
                this.drawnPerTick = drawnTotal / 10L;
                boolean working = drawnTotal > 0L || this.sourceCount() > 0;
                this.finish(working ? STATE_WORKING
                        : (this.targets.isEmpty() && this.sourceCount() == 0 && !this.has(SLOT_CHARGE)
                        ? STATE_NO_TARGETS : STATE_IDLE), drawnTotal);
            }
        }
    }

    private void finish(int state, long drawn) {
        this.state = state;
        this.setWorking(drawn > 0L || state == STATE_WORKING, 10);
        this.publish();
    }

    /** Mirrors NetworkBlockEntity.setWorking: light while active, fading over a few ticks. */
    private void setWorking(boolean working, int decay) {
        this.glow = working ? GLOW_TICKS : Math.max(0, this.glow - Math.max(1, decay));
        if (this.level == null || this.level.isClientSide) {
            return;
        }
        BlockState state = this.getBlockState();
        if (!state.hasProperty(StellarDistributorBlock.ACTIVE)) {
            return;
        }
        boolean active = this.glow > 0;
        if (state.getValue(StellarDistributorBlock.ACTIVE) != active) {
            this.level.setBlock(this.worldPosition, state.setValue(StellarDistributorBlock.ACTIVE, active), 2);
        }
    }

    private void distribute(SccNetworkView network, long budget, long now) {
        int count = this.targets.size();
        this.cursor = (this.cursor + 1) % count;
        int eligible = 0;
        for (StellarDistributorBlockEntity.Target target : this.targets) {
            if (target.skipUntil <= now) {
                eligible++;
            }
        }

        long left = budget;
        long delivered = 0L;
        long cost = 0L;
        for (int index = 0; index < count && left > 0L; index++) {
            StellarDistributorBlockEntity.Target target = this.targets.get((this.cursor + index) % count);
            if (target.skipUntil > now) {
                target.got = 0L;
                continue;
            }
            long share = left / Math.max(1, eligible);
            eligible--;
            EnergyStorage storage = target.energy();
            target.got = 0L;
            if (storage != null && storage.supportsInsertion()) {
                long offer = Math.min(Integer.MAX_VALUE, ItemCharging.afterLoss(share, target.loss));
                long inserted = 0L;
                if (offer > 0L) {
                    try (Transaction transaction = SccTransactions.open()) {
                        inserted = storage.insert(offer, transaction);
                        if (inserted > 0L) {
                            transaction.commit();
                        }
                    }
                }
                if (inserted <= 0L) {
                    target.full = true;
                    if (offer >= MIN_FULL_OFFER && ++target.fullStreak >= 2) {
                        target.skipUntil = now + Math.min(FULL_BACKOFF_MAX,
                                1 << Math.min(3, target.fullStreak - 2));
                    }
                } else {
                    target.full = false;
                    target.fullStreak = 0;
                    long paid = Math.min(left, ItemCharging.withLoss(inserted, target.loss));
                    left -= paid;
                    cost += paid;
                    delivered += inserted;
                    target.got = inserted;
                }
            } else {
                target.skipUntil = now + FULL_SKIP;
                target.full = false;
                target.fullStreak = 0;
            }
        }

        boolean shortPaid = false;
        if (cost > 0L) {
            long paid = SccPowerGrid.drawPower(network, SccPowerGrid.DISTRIBUTOR, cost, false);
            if (paid < cost) {
                shortPaid = true;
                SccLog.warn("distributor", "at " + this.worldPosition.toShortString()
                        + " the network paid " + paid + " of " + cost + " FE");
            }
        }
        this.outDelivered = delivered;
        this.outCost = cost;
        this.outShort = shortPaid;
    }

    private long chargePlayers(ServerLevel level, SccNetworkView network, long budget) {
        int range = this.range();
        List<ServerPlayer> players = new ArrayList<>();
        if (range == -2) {
            players.addAll(level.getServer().getPlayerList().getPlayers());
        } else {
            players.addAll(level.players());
        }

        long left = budget;
        for (ServerPlayer player : players) {
            if (left <= 0L) {
                break;
            }
            if (player.isSpectator()
                    || !player.isAlive()
                    || !this.inRange(player.level(), player.blockPosition())
                    || !SccSecurity.may(player, network, SccSecurity.Right.TAKE)) {
                continue;
            }

            int loss = this.lossTo(player.level(), player.blockPosition());
            PlayerInventoryStorage storage = PlayerInventoryStorage.of(player);
            long[] drawn = new long[]{0L};
            int[] count = new int[]{0};
            long available = left;
            for (int slot : chargeOrder(player)) {
                if (count[0] >= ITEMS_PER_PLAYER || available - drawn[0] <= 0L) {
                    break;
                }
                ContainerItemContext context = ContainerItemContext.ofPlayerSlot(player, storage.getSlot(slot));
                if (ItemCharging.battery(context) == null) {
                    continue;
                }
                count[0]++;
                drawn[0] += ItemCharging.charge(context, ItemCharging.afterLoss(available - drawn[0], loss), loss,
                        (amount, simulate) -> SccPowerGrid.drawPower(network, SccPowerGrid.CHARGING, amount, simulate));
            }

            if (this.refillTanks) {
                refillPlayer(player, network);
            }
            if (drawn[0] > 0L) {
                this.playersCharged++;
            }
            left -= drawn[0];
        }
        return budget - left;
    }

    private static void refillPlayer(ServerPlayer player, SccNetworkView network) {
        int[] filled = new int[]{0};
        Inventory inventory = player.getInventory();
        PlayerInventoryStorage storage = PlayerInventoryStorage.of(player);
        for (int slot : chargeOrder(player)) {
            if (filled[0] >= ITEMS_PER_PLAYER) {
                return;
            }
            ContainerItemContext context = ContainerItemContext.ofPlayerSlot(player, storage.getSlot(slot));
            if (ItemRefill.refill(context, network)) {
                filled[0]++;
            }
        }
    }

    static int[] chargeOrder(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        int size = inventory.getContainerSize();
        int[] order = new int[size];
        boolean[] used = new boolean[size];
        int index = 0;
        for (int slot = 36; slot < size; slot++) {
            order[index++] = slot;
            used[slot] = true;
        }

        ItemStack held = player.getMainHandItem();
        for (int slot = 0; slot < Math.min(36, size); slot++) {
            if (!held.isEmpty() && inventory.getItem(slot) == held) {
                order[index++] = slot;
                used[slot] = true;
                break;
            }
        }

        for (int slot = 0; slot < size; slot++) {
            if (!used[slot]) {
                order[index++] = slot;
            }
        }
        return order;
    }

    private void rescan(ServerLevel level) {
        Map<StellarDistributorBlockEntity.TargetKey, StellarDistributorBlockEntity.Target> previous = new HashMap<>();
        for (StellarDistributorBlockEntity.Target target : this.targets) {
            previous.put(key(target.level, target.pos, target.side), target);
        }

        List<StellarDistributorBlockEntity.Target> found = new ArrayList<>();
        List<StellarDistributorBlockEntity.Entry> left = new ArrayList<>();
        int limit = this.maxTargets();
        if (this.has(SLOT_FE)) {
            if (!this.linked) {
                List<StellarDistributorBlockEntity.Found> candidates = new ArrayList<>();
                int range = this.range();
                if (range != -2) {
                    if (range == -1) {
                        for (DistributorScan.Hit hit : DistributorScan.all(level)) {
                            candidates.add(new StellarDistributorBlockEntity.Found(level, hit));
                        }
                    } else {
                        for (DistributorScan.Hit hit : DistributorScan.within(level, this.worldPosition, range)) {
                            candidates.add(new StellarDistributorBlockEntity.Found(level, hit));
                        }
                    }
                } else {
                    for (ServerLevel other : level.getServer().getAllLevels()) {
                        for (DistributorScan.Hit hit : DistributorScan.all(other)) {
                            candidates.add(new StellarDistributorBlockEntity.Found(other, hit));
                        }
                    }
                }

                candidates.sort(
                        Comparator.<StellarDistributorBlockEntity.Found>comparingInt(found1 -> found1.level == level ? 0 : 1)
                                .thenComparingDouble(found1 -> found1.hit.pos().distSqr(this.worldPosition)));

                for (StellarDistributorBlockEntity.Found candidate : candidates) {
                    if ((candidate.level != level || !candidate.hit.pos().equals(this.worldPosition))
                            && (this.excluded.isEmpty()
                            || !this.excluded.contains(GlobalPos.of(candidate.level.dimension(), candidate.hit.pos())))) {
                        if (candidate.hit.ignored()) {
                            left.add(this.entry(candidate.level, candidate.hit.pos(), ST_IGNORED));
                        } else if (candidate.hit.battery() && !this.batteries) {
                            left.add(this.entry(candidate.level, candidate.hit.pos(), ST_BATTERY));
                        } else if (found.size() >= limit) {
                            left.add(this.entry(candidate.level, candidate.hit.pos(), ST_LIMIT));
                        } else {
                            found.add(this.reuse(previous, candidate.level, candidate.hit));
                        }
                    }
                }

                for (GlobalPos excluded : this.excluded) {
                    ServerLevel excludedLevel = level.getServer().getLevel(excluded.dimension());
                    left.add(excludedLevel == null
                            ? new StellarDistributorBlockEntity.Entry(excluded.dimension().location(), excluded.pos(),
                            BuiltInRegistries.BLOCK.getKey(Blocks.AIR), ST_EXCLUDED, 0)
                            : this.entry(excludedLevel, excluded.pos(), ST_EXCLUDED));
                }
            } else {
                for (GlobalPos link : this.links) {
                    ServerLevel linkLevel = level.getServer().getLevel(link.dimension());
                    BlockPos linkPos = link.pos();
                    if (linkLevel == null) {
                        left.add(new StellarDistributorBlockEntity.Entry(link.dimension().location(), linkPos,
                                BuiltInRegistries.BLOCK.getKey(Blocks.AIR), ST_UNLOADED, 0));
                    } else if (!this.inRange(linkLevel, linkPos)) {
                        left.add(this.entry(linkLevel, linkPos, ST_RANGE));
                    } else if (linkLevel.getChunkSource().getChunkNow(linkPos.getX() >> 4, linkPos.getZ() >> 4) == null) {
                        left.add(this.entry(linkLevel, linkPos, ST_UNLOADED));
                    } else {
                        BlockEntity entity = linkLevel.getBlockEntity(linkPos);
                        if (DistributorScan.isOwn(entity)) {
                            left.add(this.entry(linkLevel, linkPos, ST_OWN));
                        } else {
                            DistributorScan.Hit hit = DistributorScan.examine(linkLevel, entity);
                            if (hit == null) {
                                left.add(this.entry(linkLevel, linkPos, ST_NO_FE));
                            } else if (hit.ignored()) {
                                left.add(this.entry(linkLevel, linkPos, ST_IGNORED));
                            } else if (hit.battery() && !this.batteries) {
                                left.add(this.entry(linkLevel, linkPos, ST_BATTERY));
                            } else if (found.size() >= limit) {
                                left.add(this.entry(linkLevel, linkPos, ST_LIMIT));
                            } else {
                                found.add(this.reuse(previous, linkLevel, hit));
                            }
                        }
                    }
                }
            }
        }

        boolean overLimit = left.stream().anyMatch(entry -> entry.status() == ST_LIMIT);
        if (overLimit && !this.warnedLimit) {
            this.warnedLimit = true;
            SccLog.info("distributor", "at " + this.worldPosition.toShortString()
                    + " reaches more blocks than its tier supplies (" + limit + ") - the nearest ones get power");
        }

        this.targets = found;
        this.skipped = left;
        if (this.cursor >= Math.max(1, this.targets.size())) {
            this.cursor = 0;
        }
        this.dirty = false;
    }

    private static void warmChunks(ServerLevel level) {
        DistributorScan.warm(level);
    }

    private static StellarDistributorBlockEntity.TargetKey key(ServerLevel level, BlockPos pos, @Nullable Direction side) {
        return new StellarDistributorBlockEntity.TargetKey(level.dimension(), pos.asLong(), side);
    }

    private StellarDistributorBlockEntity.Target reuse(
            Map<StellarDistributorBlockEntity.TargetKey, StellarDistributorBlockEntity.Target> previous,
            ServerLevel level, DistributorScan.Hit hit) {
        StellarDistributorBlockEntity.Target target = previous.get(key(level, hit.pos(), hit.side()));
        return target != null ? target
                : new StellarDistributorBlockEntity.Target(level, hit.pos(), hit.side(), this.lossTo(level, hit.pos()));
    }

    private StellarDistributorBlockEntity.Entry entry(ServerLevel level, BlockPos pos, int status) {
        ResourceLocation block = blockAt(level, pos);
        return new StellarDistributorBlockEntity.Entry(level.dimension().location(), pos, block, status,
                this.lossTo(level, pos));
    }

    private static ResourceLocation blockAt(ServerLevel level, BlockPos pos) {
        Block block = level.isLoaded(pos) ? level.getBlockState(pos).getBlock() : Blocks.AIR;
        return BuiltInRegistries.BLOCK.getKey(block);
    }

    private void publish() {
        if (this.level == null) {
            return;
        }
        long now = this.level.getGameTime();
        if (now < this.publishAt) {
            return;
        }
        this.publishAt = now + 40L;
        List<StellarDistributorBlockEntity.Entry> entries = new ArrayList<>();
        for (StellarDistributorBlockEntity.Target target : this.targets) {
            if (entries.size() >= SHOWN) {
                break;
            }
            ResourceLocation block = blockAt(target.level, target.pos);
            entries.add(new StellarDistributorBlockEntity.Entry(target.level.dimension().location(), target.pos,
                    block, target.full ? ST_FULL : ST_SUPPLIED, target.loss));
        }

        int sources = this.sourceCount();
        for (StellarDistributorBlockEntity.Entry entry : this.skipped) {
            if (entries.size() >= SHOWN) {
                break;
            }
            entries.add(entry);
        }

        int hash = entries.hashCode() * 31 + this.targets.size() * 7 + this.skipped.size() * 13 + sources;
        if (hash != this.lastSyncHash) {
            this.lastSyncHash = hash;
            this.shown = List.copyOf(entries);
            this.shownSupplied = this.targets.size();
            this.shownSkipped = this.skipped.size();
            this.shownSources = sources;
            this.sync();
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = this.saveWithoutMetadata(registries);
        ListTag view = new ListTag();
        for (StellarDistributorBlockEntity.Entry entry : this.shown) {
            CompoundTag item = new CompoundTag();
            item.putString("d", entry.dim().toString());
            item.putLong("p", entry.pos().asLong());
            item.putString("b", entry.block().toString());
            item.putByte("s", (byte) entry.status());
            item.putByte("l", (byte) entry.loss());
            view.add(item);
        }
        tag.put("view", view);
        tag.putInt("viewSupplied", this.shownSupplied);
        tag.putInt("viewSkipped", this.shownSkipped);
        tag.putInt("viewSources", this.shownSources);
        return tag;
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    private void readView(CompoundTag tag) {
        if (!tag.contains("view")) {
            return;
        }
        List<StellarDistributorBlockEntity.Entry> entries = new ArrayList<>();
        ListTag view = tag.getList("view", 10);
        for (int index = 0; index < view.size(); index++) {
            CompoundTag item = view.getCompound(index);
            ResourceLocation dim = ResourceLocation.tryParse(item.getString("d"));
            ResourceLocation block = ResourceLocation.tryParse(item.getString("b"));
            if (dim != null && block != null) {
                entries.add(new StellarDistributorBlockEntity.Entry(dim, BlockPos.of(item.getLong("p")), block,
                        item.getByte("s"), item.getByte("l")));
            }
        }
        this.shown = List.copyOf(entries);
        this.shownSupplied = tag.getInt("viewSupplied");
        this.shownSkipped = tag.getInt("viewSkipped");
        this.shownSources = tag.getInt("viewSources");
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        this.targets = new ArrayList<>();
    }

    public void dropContents(Level level, BlockPos pos) {
        for (int slot = 0; slot < this.upgrades.getSlots(); slot++) {
            ItemStack stack = this.upgrades.getStackInSlot(slot);
            if (!stack.isEmpty()) {
                Block.popResource(level, pos, stack.copy());
                this.upgrades.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("upgrades", this.upgrades.serializeNBT(registries));
        tag.putBoolean("linked", this.linked);
        tag.putBoolean("batteries", this.batteries);
        tag.putBoolean("refillTanks", this.refillTanks);
        tag.putInt("reserve", this.reserve);
        ListTag links = new ListTag();
        for (GlobalPos link : this.links) {
            CompoundTag item = new CompoundTag();
            item.putString("dim", link.dimension().location().toString());
            item.putLong("pos", link.pos().asLong());
            links.add(item);
        }
        tag.put("links", links);
        ListTag excluded = new ListTag();
        for (GlobalPos pos : this.excluded) {
            CompoundTag item = new CompoundTag();
            item.putString("dim", pos.dimension().location().toString());
            item.putLong("pos", pos.pos().asLong());
            excluded.add(item);
        }
        tag.put("excluded", excluded);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("upgrades")) {
            this.upgrades.deserializeNBT(registries, tag.getCompound("upgrades"));
        }
        this.linked = tag.getBoolean("linked");
        this.batteries = tag.getBoolean("batteries");
        this.refillTanks = !tag.contains("refillTanks") || tag.getBoolean("refillTanks");
        this.reserve = Math.max(0, Math.min(90, tag.getInt("reserve")));
        this.links.clear();
        ListTag links = tag.getList("links", 10);
        for (int index = 0; index < links.size() && this.links.size() < MAX_LINKS; index++) {
            CompoundTag item = links.getCompound(index);
            ResourceLocation dim = ResourceLocation.tryParse(item.getString("dim"));
            if (dim != null) {
                this.links.add(GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dim), BlockPos.of(item.getLong("pos"))));
            }
        }
        this.excluded.clear();
        ListTag excluded = tag.getList("excluded", 10);
        for (int index = 0; index < excluded.size() && this.excluded.size() < MAX_LINKS; index++) {
            CompoundTag item = excluded.getCompound(index);
            ResourceLocation dim = ResourceLocation.tryParse(item.getString("dim"));
            if (dim != null) {
                this.excluded.add(GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dim), BlockPos.of(item.getLong("pos"))));
            }
        }
        this.dirty = true;
        this.readView(tag);
    }

    // ---- ModuleSlots.Host: the four upgrade slots are real item slots ----

    @Override
    public List<Item> moduleCandidates(int slot) {
        return switch (slot) {
            case SLOT_RANGE -> List.of(
                    SccItems.RANGE_UPGRADE.get(),
                    SccItems.INFINITE_RANGE_UPGRADE.get(),
                    SccItems.DIMENSIONAL_UPGRADE.get());
            case SLOT_FE -> List.of(SccItems.FE_MODULE.get());
            case SLOT_SOURCE -> List.of(SccItems.SOURCE_MODULE.get());
            case SLOT_CHARGE -> List.of(SccItems.CHARGING_MODULE.get());
            default -> List.of();
        };
    }

    @Override
    public ItemStack moduleCopy(int slot) {
        return slot >= 0 && slot < SLOTS ? this.upgrades.getStackInSlot(slot).copy() : ItemStack.EMPTY;
    }

    @Override
    public boolean moduleEmpty(int slot) {
        return slot >= 0 && slot < SLOTS && this.upgrades.getStackInSlot(slot).isEmpty();
    }

    @Override
    public boolean moduleInsert(int slot, ItemStack stack, boolean simulate) {
        if (slot < 0 || slot >= this.upgrades.getSlots() || !this.upgrades.getStackInSlot(slot).isEmpty()) {
            return false;
        }
        if (stack == null || stack.isEmpty() || !this.upgrades.isItemValid(slot, stack)) {
            return false;
        }
        return this.upgrades.insertItem(slot, stack.copyWithCount(1), simulate).isEmpty();
    }

    @Override
    public boolean moduleAdd(int slot, ItemStack stack, boolean simulate) {
        if (slot < 0 || slot >= this.upgrades.getSlots() || stack == null || stack.isEmpty()) {
            return false;
        }
        ItemStack current = this.upgrades.getStackInSlot(slot);
        if (current.isEmpty()) {
            return moduleInsert(slot, stack, simulate);
        }
        return ItemStack.isSameItemSameComponents(current, stack)
                && this.upgrades.isItemValid(slot, stack)
                && this.upgrades.insertItem(slot, stack.copyWithCount(1), simulate).isEmpty();
    }

    @Override
    public int moduleRoom(int slot, Item item) {
        if (item == null) {
            return 0;
        }
        if (slot < 0 || slot >= this.upgrades.getSlots()) {
            return 0;
        }
        ItemStack single = new ItemStack(item);
        if (!this.upgrades.isItemValid(slot, single)) {
            return 0;
        }
        int limit = Math.max(1, Math.min(this.upgrades.getSlotLimit(slot), single.getMaxStackSize()));
        ItemStack remaining = this.upgrades.insertItem(slot, single.copyWithCount(limit), true);
        return Math.max(0, limit - remaining.getCount());
    }

    public record Entry(ResourceLocation dim, BlockPos pos, ResourceLocation block, int status, int loss) {
    }

    private record Found(ServerLevel level, DistributorScan.Hit hit) {
    }

    public enum LinkResult {
        ADDED,
        REMOVED,
        FULL,
        OWN,
        RANGE,
        EXCLUDED,
        INCLUDED,
        NEVER;
    }

    private static final class Target {
        final ServerLevel level;
        final BlockPos pos;
        @Nullable
        final Direction side;
        final int loss;
        long skipUntil;
        boolean full;
        int fullStreak;
        long got;

        Target(ServerLevel level, BlockPos pos, @Nullable Direction side, int loss) {
            this.level = level;
            this.pos = pos;
            this.side = side;
            this.loss = loss;
        }

        @Nullable
        EnergyStorage energy() {
            return EnergyStorage.SIDED.find(this.level, this.pos, this.side);
        }
    }

    private record TargetKey(ResourceKey<Level> dim, long pos, @Nullable Direction side) {
    }
}
