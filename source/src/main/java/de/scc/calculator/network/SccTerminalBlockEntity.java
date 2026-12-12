package de.scc.calculator.network;

import de.scc.calculator.api.event.CraftingJobFinishedEvent;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.JobToastPayload;
import de.scc.calculator.network.payload.UpgradePreviewPayload;
import de.scc.calculator.registry.SccBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.Nullable;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Non-combat network terminal node used to open the SCC network overview and storage endpoint. */
public class SccTerminalBlockEntity extends SccNetworkBlockEntity implements MenuProvider {
    private final OrderBook orderBook = new OrderBook();
    private final SccCraftJobQueue craftJobs = new SccCraftJobQueue();
    private final SccOperationJournal operationJournal = new SccOperationJournal(this::setChanged);

    // ---- network tier upgrade job (the original lived on the controller) ----
    @Nullable private SccTier upgradeTarget;
    private final Set<String> upgradeChosen = new HashSet<>();
    private final Set<String> upgradeSkip = new HashSet<>();
    private String upgradePriority = "";
    private long[] upgradeBudget = new long[SccTier.values().length];
    private int upgradeDone;
    private int upgradeTotal;
    private int upgradeBlocks;
    private int upgradeOf;
    private int upgradeReached;
    private String upgradeResult = "";
    private long upgradeResultAt;
    @Nullable private UUID upgradeBy;
    private String upgradeWaiting = "";

    public SccTerminalBlockEntity(BlockPos pos, BlockState state) {
        this(SccBlockEntities.SCC_TERMINAL.get(), pos, state);
    }

    /** Constructor retained for specialized terminal BlockEntities sharing this state model. */
    protected SccTerminalBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        craftJobs.onFinished(this::announceFinished);
    }

    /**
     * Port of the original terminal {@code notifyOwner}: a job that completed or
     * failed toasts its owner when online. The original also sent a chat notice
     * and honoured a quiet flag; the queue job has neither.
     */
    private void announceFinished(SccCraftJobQueue.Job job) {
        if (job == null || SccCraftJobQueue.Status.CANCELLED.key().equals(job.status())) return;
        Level current = level;
        if (current == null || current.getServer() == null) return;
        UUID owner;
        try {
            owner = UUID.fromString(job.owner());
        } catch (RuntimeException invalid) {
            return;
        }
        if (SccCraftJobQueue.Status.COMPLETED.key().equals(job.status())) {
            SccSparks.done(current, worldPosition);
            SccAdvancements.jobFinished(current, job);
            StackKey key = StackKey.decode(job.targetKey());
            CraftingJobFinishedEvent.post(new CraftingJobFinishedEvent(
                    current instanceof ServerLevel server ? server : null,
                    key == null ? ItemStack.EMPTY : key.stack(1),
                    job.amount(), job.stepCount(), owner));
        }
        ServerPlayer player = current.getServer().getPlayerList().getPlayer(owner);
        // The queue notifies inside its lock; defer the network send to the server thread's next task.
        if (player != null) current.getServer().execute(() -> JobToastPayload.send(player, this, job));
    }

    /**
     * Resolves the terminal at a position, whether it stands alone or is hosted
     * on a Cable Bus. Hosted parts share the bus position, so the face of the
     * last opened menu is preferred, mirroring {@link SccTerminalBlock#menuProviderAt}.
     */
    @Nullable
    public static SccTerminalBlockEntity findAt(Level level, BlockPos pos) {
        if (level == null || pos == null) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof SccTerminalBlockEntity terminal) return terminal;
        if (!(entity instanceof SccCableBusBlockEntity bus)) return null;
        if (bus.part(bus.lastMenuSide()) instanceof SccTerminalBlockEntity terminal) return terminal;
        for (BlockEntity part : bus.parts()) {
            if (part instanceof SccTerminalBlockEntity terminal) return terminal;
        }
        return null;
    }

    public OrderBook orderBook() {
        return orderBook;
    }

    public SccCraftJobQueue craftJobs() {
        return craftJobs;
    }

    public SccOperationJournal operationJournal() {
        return operationJournal;
    }

    /** The live network around this terminal; an empty view when it is not in a level. */
    public SccNetworkView network() {
        return level == null
                ? SccNetworkView.empty(null, worldPosition)
                : SccNetworkCache.view(level, worldPosition);
    }

    /**
     * Drops the cached network view so the next terminal listing is rebuilt from
     * live stores. The original rebuilt its listing cache here; the Fabric port
     * builds listings on demand and only the short-lived topology view is cached.
     */
    public void refresh() {
        if (level != null && !level.isClientSide) SccNetworkCache.invalidate(level, worldPosition);
    }

    // ---- Network tier upgrade ------------------------------------------------

    @Nullable public SccTier upgradeTarget() { return upgradeTarget; }
    public int upgradeDone() { return upgradeDone; }
    public int upgradeTotal() { return upgradeTotal; }
    public int upgradeBlocks() { return upgradeBlocks; }
    public int upgradeOf() { return upgradeOf; }
    public int upgradeReached() { return upgradeReached; }
    public String upgradeResult() { return upgradeResult; }
    public long upgradeResultAt() { return upgradeResultAt; }
    public String upgradePriority() { return upgradePriority; }
    public boolean upgradeActive() { return upgradeTarget != null; }

    /** Starts (or restarts) a bounded network upgrade; returns the number of chosen blocks. */
    public int startUpgrade(@Nullable SccTier target, @Nullable long[] budget,
                            @Nullable String priority, @Nullable ServerPlayer player) {
        upgradeTarget = target;
        upgradeChosen.clear();
        upgradeSkip.clear();
        upgradeDone = 0;
        upgradeTotal = 0;
        upgradeBlocks = 0;
        upgradeOf = 0;
        upgradeReached = 0;
        upgradeWaiting = "";
        upgradeBy = player == null ? null : player.getUUID();
        if (priority != null) upgradePriority = priority;
        if (target != null && level != null) {
            SccNetworkView view = SccNetworkCache.view(level, worldPosition);
            List<NetworkUpgrade.Candidate> candidates =
                    NetworkUpgrade.candidates(view, target, level, worldPosition);
            upgradeOf = candidates.size();
            Set<NetworkUpgrade.Group> off = new LinkedHashSet<>();
            List<NetworkUpgrade.Group> order = NetworkUpgrade.parseOrder(upgradePriority, off);
            order.removeIf(off::contains);
            long[] remaining = new long[SccTier.values().length];
            if (budget == null) {
                java.util.Arrays.fill(remaining, Long.MAX_VALUE / 4L);
                order = NetworkUpgrade.Group.defaults();
            } else {
                System.arraycopy(budget, 0, remaining, 0, Math.min(budget.length, remaining.length));
            }
            upgradeBudget = budget == null ? new long[SccTier.values().length] : budget.clone();
            var allotment = NetworkUpgrade.allot(NetworkUpgrade.counts(candidates), order, target, remaining);
            upgradeChosen.addAll(NetworkUpgrade.choose(candidates, allotment));
            for (NetworkUpgrade.Candidate candidate : candidates) {
                if (upgradeChosen.contains(candidate.key())) {
                    upgradeTotal += target.ordinal() - candidate.from().ordinal();
                }
            }
            upgradeBlocks = upgradeChosen.size();
            if (upgradeBlocks == 0) {
                upgradeTarget = null;
                upgradeTotal = 0;
            } else {
                upgradeResult = "";
            }
        }
        setChanged();
        return upgradeBlocks;
    }

    public void stopUpgrade(@Nullable ServerPlayer player) {
        if (upgradeTarget == null) return;
        upgradeResult = UpgradeResult.encode("failed", upgradeTarget, upgradeReached,
                Math.max(upgradeBlocks, upgradeReached), "", "");
        upgradeResultAt = level == null ? 0L : level.getGameTime();
        upgradeTarget = null;
        upgradeChosen.clear();
        upgradeSkip.clear();
        upgradeWaiting = "";
        setChanged();
        if (player != null) {
            SccNotices.say(player, Component.translatable("scc.msg.upgrade.net.stopped"));
        }
    }

    /** Advances at most four block swaps per call, ordering missing stones once. */
    public void tickUpgrade(ServerLevel serverLevel) {
        if (upgradeTarget == null || level == null || level.isClientSide) return;
        SccNetworkView view = SccNetworkCache.view(level, worldPosition);
        if (view == null) return;
        if (view.truncated()) {
            // A partial graph cannot be upgraded safely; report it instead of
            // leaving the job active forever.
            finishUpgrade(UpgradeResult.FAILED, "", "");
            return;
        }
        for (int attempt = 0; attempt < 4 && upgradeTarget != null; attempt++) {
            NetworkUpgrade.Site site = NetworkUpgrade.next(view, upgradeTarget,
                    candidate -> upgradeSkip.contains(NetworkUpgrade.key(
                            candidate.level(), candidate.pos(), candidate.side()))
                            || !upgradeChosen.contains(NetworkUpgrade.key(
                            candidate.level(), candidate.pos(), candidate.side())));
            if (site == null) {
                finishUpgrade(UpgradeResult.DONE, "", "");
                return;
            }
            StackKey stoneKey = StackKey.of(new ItemStack(site.stone()));
            if (stoneKey == null) {
                upgradeSkip.add(NetworkUpgrade.key(site.level(), site.pos(), site.side()));
                continue;
            }
            if (view.count(stoneKey) <= 0L) {
                // Re-order when nothing is on the book any more, so a cancelled or
                // completed-but-consumed order cannot leave the job waiting forever.
                if (!upgradeWaiting.equals(stoneKey.encode()) || !orderPresent(stoneKey)) orderStone(stoneKey);
                return;
            }
            upgradeWaiting = "";
            ItemStack stone = view.extract(stoneKey, new ItemStack(site.stone()), 1, false);
            if (stone.isEmpty()) return;
            boolean swapped = site.side() != null
                    ? TierUpgrades.swapPart(site.level(), site.pos(), site.side(), site.into())
                    : TierUpgrades.swap(site.level(), site.pos(), site.into());
            if (!swapped) {
                view.insert(stone, false);
                upgradeSkip.add(NetworkUpgrade.key(site.level(), site.pos(), site.side()));
                continue;
            }
            UpgradeEffect.play(site.level(), site.pos(), site.from().color(), site.to().color(), site.to().step());
            upgradeDone++;
            if (site.to() == upgradeTarget) upgradeReached++;
            // The swap replaced a BlockEntity that this snapshot still points at;
            // refresh before the next step so stones and parts are read live.
            view = SccNetworkCache.view(level, worldPosition);
        }
        setChanged();
    }

    private boolean orderPresent(StackKey key) {
        if (key == null) return false;
        for (OrderBook.OrderList list : orderBook.lists()) {
            for (OrderBook.Line line : list.lines()) {
                if (line.key().equals(key.encode())) return true;
            }
        }
        return false;
    }

    /** Original {@code TerminalBlockEntity.onOrder}: units still promised by running jobs. */
    public long onOrder(@Nullable StackKey key) {
        if (key == null) return 0L;
        long total = 0L;
        for (SccCraftJobQueue.Job job : craftJobs.jobs()) {
            if (job.terminal()) continue;
            long amount = job.outstanding(key);
            total = total > Long.MAX_VALUE - amount ? Long.MAX_VALUE : total + amount;
        }
        return total;
    }

    /** Original {@code TerminalBlockEntity.building}: a running job outputs this item as a step. */
    public boolean building(@Nullable StackKey key) {
        if (key == null) return false;
        for (SccCraftJobQueue.Job job : craftJobs.jobs()) {
            if (!job.terminal() && job.builds(key)) return true;
        }
        return false;
    }

    private void orderStone(StackKey key) {
        upgradeWaiting = key.encode();
        int needed = 0;
        if (upgradeTarget != null && level != null) {
            SccNetworkView view = SccNetworkCache.view(level, worldPosition);
            var candidates = NetworkUpgrade.candidates(view, upgradeTarget, level, worldPosition);
            for (NetworkUpgrade.Candidate candidate : candidates) {
                if (!upgradeChosen.contains(candidate.key())) continue;
                for (SccTier tier = candidate.from(); tier != upgradeTarget; tier = TierUpgrades.next(tier)) {
                    if (key.item() == TierUpgrades.stepStone(tier)) needed++;
                }
            }
        }
        if (needed <= 0) return;
        String name = key.display().getHoverName().getString();
        if (name.length() > OrderBook.MAX_NAME) name = name.substring(0, OrderBook.MAX_NAME);
        String id = orderBook.put("", name, true,
                List.of(new OrderBook.Line(key.encode(), needed)),
                upgradeBy == null ? "" : upgradeBy.toString());
        if (id == null) {
            finishUpgrade(UpgradeResult.NOPLANNER, key.encode(), "");
            return;
        }
        setChanged();
    }

    private void finishUpgrade(String kind, String stone, String missing) {
        SccTier finished = upgradeTarget;
        if (finished == null) return;
        int expected = UpgradeResult.DONE.equals(kind)
                ? Math.max(upgradeOf, upgradeReached) : Math.max(upgradeBlocks, upgradeReached);
        upgradeResult = UpgradeResult.encode(kind, finished, upgradeReached, expected, stone, missing);
        upgradeResultAt = level == null ? 0L : level.getGameTime();
        ServerPlayer player = upgradeBy != null && level != null && level.getServer() != null
                ? level.getServer().getPlayerList().getPlayer(upgradeBy) : null;
        if (player != null) {
            if (UpgradeResult.DONE.equals(kind)) {
                SccNotices.say(player, UpgradeResult.message(upgradeResult));
            } else {
                SccNotices.warn(player, UpgradeResult.message(upgradeResult));
            }
        }
        upgradeTarget = null;
        upgradeChosen.clear();
        upgradeSkip.clear();
        upgradeWaiting = "";
        upgradeDone = 0;
        upgradeTotal = 0;
        setChanged();
        // Refresh every open confirm panel with the final result.
        if (level instanceof ServerLevel serverLevel) sendPreviewToViewers(serverLevel, finished);
    }

    /** Sends the current preview to every player who has this terminal's upgrade panel open. */
    private void sendPreviewToViewers(ServerLevel level, @Nullable SccTier requested) {
        if (level.getServer() == null) return;
        UpgradePreviewPayload payload = null;
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (!(player.containerMenu instanceof SccTerminalView view) || !view.pos().equals(worldPosition)) continue;
            if (payload == null) payload = preview(requested);
            de.scc.calculator.platform.PlatformNetwork.sendToPlayer(player, payload);
        }
    }

    public UpgradePreviewPayload preview(@Nullable SccTier requested) {
        SccTier target = upgradeTarget != null ? upgradeTarget : requested;
        if (target == null) target = SccTier.RED_DWARF;
        SccNetworkView view = level == null ? null : SccNetworkCache.view(level, worldPosition);
        NetworkUpgrade.Plan plan = NetworkUpgrade.survey(view, target);
        List<NetworkUpgrade.Candidate> candidates = NetworkUpgrade.candidates(view, target, level, worldPosition);
        String rows;
        try { rows = UpgradePreviewPayload.rows(view, plan); } catch (RuntimeException failure) { rows = ""; }
        boolean sameJob = upgradeTarget == target;
        // The result string is replayed from NBT and may embed a StackKey; never
        // exceed the payload's write limit.
        String result = upgradeResult.length() <= 1024 ? upgradeResult : upgradeResult.substring(0, 1024);
        return new UpgradePreviewPayload(worldPosition, target.id(), plan.blocks(), rows, true,
                NetworkUpgrade.groupRows(candidates), upgradePriority,
                de.scc.calculator.network.payload.ControllerUpgradePayload.writeBudget(upgradeBudget),
                upgradeTarget != null, sameJob ? upgradeDone : 0, sameJob ? upgradeTotal : 0,
                sameJob ? upgradeReached : 0, result);
    }

    /** Server ticker entry point; the scheduler only inspects this already-loaded terminal. */
    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  SccTerminalBlockEntity terminal) {
        if (level instanceof ServerLevel serverLevel) {
            if (serverLevel.getGameTime() % 10L == 0L) {
                terminal.tickUpgrade(serverLevel);
                if (terminal.upgradeActive()) terminal.sendPreviewToViewers(serverLevel, terminal.upgradeTarget());
                StorageAlerts.check(terminal, SccNetworkCache.view(serverLevel, pos));
            }
            SccAutoReserve.tick(serverLevel, pos, terminal);
            long jobs = de.scc.calculator.SccProfiler.begin();
            SccAutocraftingScheduler.tick(serverLevel, pos, terminal);
            de.scc.calculator.SccProfiler.end("  scc:jobs ticking", jobs);
        }
    }

    // ---- Item-form persistence and removal recovery -------------------------

    /**
     * Exposes the terminal payload as {@code minecraft:block_entity_data}, the
     * same component written by {@code BlockItem.setBlockEntityData}, so loot
     * tables can restore order book, craft queue, journal and upgrade state.
     */
    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder builder) {
        super.collectImplicitComponents(builder);
        Level current = level;
        if (current == null) return;
        CompoundTag data = saveWithoutMetadata(current.registryAccess());
        // A standalone crafting terminal drops its workspace in onRemove();
        // keeping the grid here too would duplicate those stacks on replace.
        // Cable Bus parts and already removed entities have no such drop path.
        if (sccHost() == null && !isRemoved()) data.remove("grid");
        BlockEntity.addEntityType(data, getType());
        builder.set(DataComponents.BLOCK_ENTITY_DATA, CustomData.of(data));
    }

    /**
     * Returns never-dispatched materials to the network stores. Ambiguous
     * dispatched operations stay fail-closed in the dropped item for recovery.
     */
    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel serverLevel
                && serverLevel.getBlockState(worldPosition).getBlock() != getBlockState().getBlock()) {
            releaseUnsentEscrow(serverLevel);
        }
        super.setRemoved();
    }

    private void releaseUnsentEscrow(ServerLevel serverLevel) {
        SccOperationJournal world = serverLevel.getServer() == null
                ? null : SccWorldOperationData.get(serverLevel.getServer()).journal();
        List<String> operationIds = new ArrayList<>();
        for (SccOperationJournal.Entry entry : operationJournal.entries()) {
            if (!releasable(entry.phase())) continue;
            if (world != null && !mayRelease(world.byOperationId(entry.operationId()))) continue;
            if (!operationIds.contains(entry.operationId())) operationIds.add(entry.operationId());
        }
        if (world != null) {
            for (SccOperationJournal.Entry entry : world.entries()) {
                if (releasable(entry.phase()) && belongsToTerminal(serverLevel, entry.operationId())
                        && !operationIds.contains(entry.operationId())) {
                    operationIds.add(entry.operationId());
                }
            }
        }
        if (operationIds.isEmpty()) return;
        List<SccItemStore> stores = nearbyItemStores(serverLevel);
        if (stores.isEmpty()) return;
        long gameTime = serverLevel.getGameTime();
        for (String operationId : operationIds) {
            if (!SccDurableMaterialEscrow.release(operationId, stores)) continue;
            if (!SccDurableMaterialEscrow.acknowledge(operationId, stores)) continue;
            for (SccCraftJobQueue.Job job : craftJobs.jobs()) {
                SccCraftJobQueue.Escrow escrow = job.escrow();
                if (escrow != null && operationId.equals(escrow.operationId())
                        && SccCraftJobQueue.EscrowPhase.RESERVED.key().equals(escrow.phase())) {
                    craftJobs.markEscrowReturned(job.id(), escrow.stepIndex(), gameTime);
                    break;
                }
            }
            operationJournal.abortBeforeDispatch(operationId);
            if (world != null) world.abortBeforeDispatch(operationId);
        }
    }

    private static boolean releasable(String phase) {
        SccOperationJournal.Phase parsed = SccOperationJournal.Phase.from(phase);
        return parsed == SccOperationJournal.Phase.PREPARING
                || parsed == SccOperationJournal.Phase.RESERVED;
    }

    /** Releases only when the durable copy agrees that no dispatch can exist. */
    private static boolean mayRelease(@Nullable SccOperationJournal.Entry worldEntry) {
        if (worldEntry == null) return true;
        SccOperationJournal.Phase phase = SccOperationJournal.Phase.from(worldEntry.phase());
        return phase == SccOperationJournal.Phase.PREPARING
                || phase == SccOperationJournal.Phase.RESERVED
                || phase == SccOperationJournal.Phase.ABORTED;
    }

    private boolean belongsToTerminal(ServerLevel serverLevel, String operationId) {
        String prefix = "scc-" + Integer.toUnsignedString(
                serverLevel.dimension().location().toString().hashCode(), 36) + "-"
                + worldPosition.getX() + "-" + worldPosition.getY() + "-" + worldPosition.getZ() + "-";
        return operationId != null && operationId.startsWith(prefix);
    }

    /** Item stores of every adjacent network component; this terminal is already gone here. */
    private List<SccItemStore> nearbyItemStores(ServerLevel serverLevel) {
        SccNetworkView cached = SccNetworkCache.peek(serverLevel, worldPosition);
        if (cached != null && !cached.truncated() && !cached.itemStores().isEmpty()) {
            return cached.itemStores();
        }
        List<SccItemStore> stores = new ArrayList<>();
        Set<SccItemStore> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = worldPosition.relative(direction);
            if (!SccNetworkScanner.isNode(serverLevel, neighbor)) continue;
            SccNetworkView view = SccNetworkCache.view(serverLevel, neighbor);
            if (view.truncated()) continue;
            for (SccItemStore store : view.itemStores()) {
                if (seen.add(store)) stores.add(store);
            }
        }
        return stores;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        orderBook.save(tag);
        craftJobs.save(tag);
        operationJournal.save(tag);
        if (upgradeTarget != null) tag.putString("upgradeTarget", upgradeTarget.id());
        if (!upgradeChosen.isEmpty()) tag.put("upgradeChosen", strings(upgradeChosen));
        if (!upgradeSkip.isEmpty()) tag.put("upgradeSkip", strings(upgradeSkip));
        if (!upgradePriority.isEmpty()) tag.putString("upgradePriority", upgradePriority);
        tag.putLongArray("upgradeBudget", upgradeBudget);
        tag.putInt("upgradeDone", upgradeDone);
        tag.putInt("upgradeTotal", upgradeTotal);
        tag.putInt("upgradeBlocks", upgradeBlocks);
        tag.putInt("upgradeOf", upgradeOf);
        tag.putInt("upgradeReached", upgradeReached);
        if (!upgradeResult.isEmpty()) tag.putString("upgradeResult", upgradeResult);
        tag.putLong("upgradeResultAt", upgradeResultAt);
        if (upgradeBy != null) tag.putUUID("upgradeBy", upgradeBy);
        if (!upgradeWaiting.isEmpty()) tag.putString("upgradeWaiting", upgradeWaiting);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        orderBook.load(tag);
        craftJobs.load(tag);
        operationJournal.load(tag);
        upgradeTarget = tag.contains("upgradeTarget") ? SccTier.byId(tag.getString("upgradeTarget")) : null;
        readStrings(tag.getList("upgradeChosen", Tag.TAG_STRING), upgradeChosen);
        readStrings(tag.getList("upgradeSkip", Tag.TAG_STRING), upgradeSkip);
        upgradePriority = tag.getString("upgradePriority");
        long[] savedBudget = tag.getLongArray("upgradeBudget");
        upgradeBudget = new long[SccTier.values().length];
        System.arraycopy(savedBudget, 0, upgradeBudget, 0, Math.min(savedBudget.length, upgradeBudget.length));
        upgradeDone = Math.max(0, tag.getInt("upgradeDone"));
        upgradeTotal = Math.max(0, tag.getInt("upgradeTotal"));
        upgradeBlocks = Math.max(0, tag.getInt("upgradeBlocks"));
        upgradeOf = Math.max(0, tag.getInt("upgradeOf"));
        upgradeReached = Math.max(0, tag.getInt("upgradeReached"));
        upgradeResult = tag.getString("upgradeResult");
        upgradeResultAt = tag.getLong("upgradeResultAt");
        upgradeBy = tag.hasUUID("upgradeBy") ? tag.getUUID("upgradeBy") : null;
        upgradeWaiting = tag.getString("upgradeWaiting");
    }

    private static ListTag strings(Set<String> values) {
        ListTag list = new ListTag();
        for (String value : values) list.add(net.minecraft.nbt.StringTag.valueOf(value));
        return list;
    }

    private static void readStrings(ListTag list, Set<String> target) {
        target.clear();
        for (int index = 0; index < list.size(); index++) target.add(list.getString(index));
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.scc.terminal");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new SccTerminalMenu(containerId, inventory, worldPosition, null, false, false,
                SccTerminalLayouts.rowsOf(player), SccTerminalLayouts.colsOf(player));
    }

}
