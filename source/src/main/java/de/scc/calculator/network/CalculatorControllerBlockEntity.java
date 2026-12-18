package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.SccServerConfig;
import de.scc.calculator.network.ControllerRegistry.UpgradeHost;
import de.scc.calculator.platform.storage.SccEnergyTransferStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import team.reborn.energy.api.EnergyStorage;

import java.util.UUID;

/**
 * Calculator Controller: the network's power meter, security owner and
 * tier-upgrade entry point.
 *
 * <p>Ported from SCC 1.7.1 {@code CalculatorControllerBlockEntity}. Energy is
 * billed once per second ({@link PowerLedger}) from a local FE buffer refilled
 * from the network's real energy stores; the NeoForge capability is replaced by
 * the Fabric energy endpoint registered in {@link ControllerRegistry}.</p>
 *
 * <p>The tier-upgrade job currently lives in {@link SccTerminalBlockEntity}
 * (see {@code upgradeHost()}), and the subsystems whose helper classes are not
 * part of this slice go through {@link ControllerRegistry.ControllerHooks} with
 * their original NBT payloads retained by {@link ControllerServices}.</p>
 */
public class CalculatorControllerBlockEntity extends SccNetworkBlockEntity implements MenuProvider {
    public static final int BILL_EVERY = 20;
    private static final int GRACE = 3;

    // Package-private on purpose: ControllerServices (NBT/config/security) is a
    // support class in the same package and must not duplicate this state.
    SccEnergyStore energy;
    EnergyStorage energyStorage;
    long ratePerTick;
    long fullRate;
    java.util.Map<String, Long> groupCost = new java.util.LinkedHashMap<>();
    java.util.Map<String, Integer> groupCount = new java.util.LinkedHashMap<>();
    final PowerLedger ledger = new PowerLedger();
    final OrderBook orderBook = new OrderBook();
    final StandingOrders orders = new StandingOrders(); final StockWatch stockWatch = new StockWatch(); final RecipeRules recipeRules = new RecipeRules();
    final SecurityTerminalAcl security = new SecurityTerminalAcl();
    final CompoundTag retained = new CompoundTag();
    PowerLedger.View powerView = PowerLedger.View.EMPTY;
    int nodeCount;
    int misses;
    boolean online = true;
    String leadAt = "", sentLeadAt = "";
    String breakdown = "";
    String asleep = "";
    String upgradeSurvey = "";
    int compressMode;
    int orderTimeout;
    long carry;
    long netStored;
    long netCapacity;
    @Nullable SccNetworkView costView;
    int costFactor = Integer.MIN_VALUE;
    int sentEnergy = Integer.MIN_VALUE;
    long sentRate;
    int sentNodes;
    boolean sentOnline;
    String sentBreakdown = "", sentUpgrade = "";
    String sentLedger = "";
    long sentNetStored = Long.MIN_VALUE;
    long sentNetCapacity;
    boolean forClients;

    public CalculatorControllerBlockEntity(BlockPos pos, BlockState state) {
        super(ControllerRegistry.CONTROLLER_BE.get(), pos, state);
        energy = newBuffer(0);
        energyStorage = new SccEnergyTransferStorage(energy);
    }

    SccEnergyStore newBuffer(int stored) {
        SccEnergyStore store = new SccEnergyStore(ControllerRegistry.controllerCapacity(), this::setChanged);
        if (stored > 0) store.give(stored, false);
        return store;
    }

    public SccNetworkView network() {
        return level == null ? SccNetworkView.empty(level, worldPosition) : SccNetworkCache.view(level, worldPosition);
    }

    @Nullable
    public static CalculatorControllerBlockEntity findAt(Level level, BlockPos pos) {
        if (level == null || pos == null) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof CalculatorControllerBlockEntity controller) return controller;
        if (entity instanceof SccCableBusBlockEntity bus) {
            if (bus.part(bus.lastMenuSide()) instanceof CalculatorControllerBlockEntity controller) return controller;
            for (BlockEntity part : bus.parts()) {
                if (part instanceof CalculatorControllerBlockEntity controller) return controller;
            }
        }
        return null;
    }

    // ---- Energy buffer -------------------------------------------------------

    public EnergyStorage energyStorage() { return energyStorage; }
    public long stored() { return energy.stored(); }
    public int capacity() { return (int) Math.min(Integer.MAX_VALUE, energy.capacityExact()); }
    public long networkStored() { return netStored; }
    public long networkCapacity() { return netCapacity; }
    public long totalStored() { return sat(stored() + netStored); }
    public long totalCapacity() { return sat(capacity() + netCapacity); }
    public int acceptFromNetwork(int amount, boolean simulate) { return (int) energy.give(amount, simulate); }

    public long spareEnergy(long amount, boolean simulate) {
        long reserve = Math.max(capacity() / 10L, ratePerTick * 20L * 60L / 100L);
        long available = Math.max(0L, stored() - reserve);
        int take = (int) Math.min(Math.min(amount, available), Integer.MAX_VALUE);
        if (take <= 0) return 0L;
        if (!simulate) { energy.take(take, false); setChanged(); }
        return take;
    }

    int consume(int amount) {
        return amount <= 0 ? 0 : (int) Math.min(amount, energy.take(amount, false));
    }

    private static long sat(long value) { return value < 0L ? Long.MAX_VALUE : value; }

    // ---- Public state --------------------------------------------------------

    public java.util.Map<String, Long> groupCost() { return groupCost; }
    public PowerLedger ledger() { return ledger; }
    public OrderBook orderBook() { return orderBook; }
    public StandingOrders orders() { return orders; } public StockWatch stockWatch() { return stockWatch; } public RecipeRules recipeRules() { return recipeRules; }
    public SecurityTerminalAcl security() { return security; }
    public PowerLedger.View powerView() { return powerView; }
    public long fullRate() { return fullRate; }
    public long ratePerTick() { return ratePerTick; }
    public int nodeCount() { return nodeCount; }
    public String leadAt() { return leadAt; }
    public boolean online() { return !ControllerRegistry.powerEnabled() || online; }
    public String breakdown() { return breakdown; }
    public String asleep() { return asleep; }
    public String upgradeSurvey() { return upgradeSurvey; }
    public int compressMode() { return compressMode; }
    public int orderTimeout() { return orderTimeout; }

    // ---- Tier upgrade --------------------------------------------------------

    /**
     * Adapter over the component that owns the upgrade job. The port already
     * moved the original controller job into {@link SccTerminalBlockEntity};
     * a later integration can install a controller-owned host through
     * {@link ControllerRegistry.ControllerHooks#upgradeHost}.
     */
    @Nullable
    UpgradeHost upgradeHost() {
        UpgradeHost hooked = ControllerRegistry.hooks().upgradeHost(this);
        if (hooked != null) return hooked;
        if (level == null) return null;
        for (BlockPos pos : network().terminals()) {
            SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, pos);
            if (terminal != null) return ControllerRegistry.terminalUpgradeHost(terminal);
        }
        return null;
    }

    @Nullable public SccTier upgradeTarget() { UpgradeHost host = upgradeHost(); return host == null ? null : host.target(); }
    public int upgradeDone() { UpgradeHost host = upgradeHost(); return host == null ? 0 : host.done(); }
    public int upgradeTotal() { UpgradeHost host = upgradeHost(); return host == null ? 0 : host.total(); }
    public int upgradeBlocks() { UpgradeHost host = upgradeHost(); return host == null ? 0 : host.blocks(); }
    public int upgradeOf() { UpgradeHost host = upgradeHost(); return host == null ? 0 : host.of(); }
    public int upgradeReached() { UpgradeHost host = upgradeHost(); return host == null ? 0 : host.reached(); }
    public String upgradeResult() { UpgradeHost host = upgradeHost(); return host == null ? "" : host.result(); }
    public long upgradeResultAt() { UpgradeHost host = upgradeHost(); return host == null ? 0L : host.resultAt(); }
    public String upgradePriority() { UpgradeHost host = upgradeHost(); return host == null ? "" : host.priority(); }
    public String upgradeWait() { UpgradeHost host = upgradeHost(); return host == null ? "" : host.waiting(); }
    public int upgradeSkipped() { UpgradeHost host = upgradeHost(); return host == null ? 0 : host.skipped(); }

    public int startUpgrade(@Nullable SccTier target, @Nullable long[] budget,
                            @Nullable String priority, @Nullable ServerPlayer player) {
        UpgradeHost host = upgradeHost();
        return host == null ? 0 : host.start(target, budget, priority, player);
    }

    public void stopUpgrade() {
        UpgradeHost host = upgradeHost();
        if (host != null) host.stop(null);
    }

    // ---- Ticking and billing -------------------------------------------------

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  CalculatorControllerBlockEntity controller) {
        if (controller.online() && level.random.nextInt(140) == 0) {
            ControllerRegistry.hooks().spark(level, pos);
        }
        if (level.getGameTime() % BILL_EVERY == 0L) controller.bill();
    }

    private void bill() {
        if (level == null) return;
        if (energy.capacityExact() != ControllerRegistry.controllerCapacity()) {
            energy = newBuffer((int) Math.min(Integer.MAX_VALUE, energy.stored()));
            energyStorage = new SccEnergyTransferStorage(energy);
        }
        SccNetworkView view = network();
        int factor = SccServerConfig.get().powerFactor;
        if (view != costView || factor != costFactor) {
            recount(view);
            costView = view;
            costFactor = factor;
        }

        long gameTime = level.getGameTime();
        if (gameTime % 40L == 0L && ControllerRegistry.hooks().tickOrders(this, view, gameTime)) publishRules();
        if (ControllerRegistry.hooks().tickStockWatch(this, view)) setChanged();
        ControllerRegistry.hooks().tickStockHistory(this, view);
        netStored = PowerLedger.networkStored(view);
        netCapacity = PowerLedger.networkCapacity(view);

        java.util.List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        CalculatorControllerBlockEntity lead = controllers.isEmpty() ? this : controllers.get(0);
        if (lead != this && !lead.isRemoved()) {
            leadAt = leadText(lead);
            ratePerTick = 0L;
            carry = 0L;
            misses = 0;
            online = lead.online;
            publish();
            return;
        }
        leadAt = "";
        ControllerRegistry.hooks().tickFactoryLog(this, view);
        int autoMode = ControllerRegistry.hooks().compressMode(view);
        if (compressMode != 0 || autoMode != 0) {
            try {
                ControllerRegistry.hooks().tickAutoCompress(this, view, compressMode != 0 ? compressMode : autoMode);
            } catch (Throwable failure) {
                SccLog.caught("compress", "auto-compress round", failure);
            }
        }

        long cost = 0L;
        for (java.util.Map.Entry<String, Long> entry : groupCost.entrySet()) {
            if (!ledger.isShed(entry.getKey())) cost += entry.getValue();
        }
        ratePerTick = cost;

        if (!ControllerRegistry.powerEnabled()) {
            online = true;
            misses = 0;
            carry = 0L;
            closeSecond(view, 0L, false, false);
            publish();
            return;
        }

        carry += ratePerTick * 20L;
        int owed = (int) Math.min(Integer.MAX_VALUE, carry / 100L);
        if (owed <= 0) {
            online = true;
            misses = 0;
            refillFromStorages(view);
            closeSecond(view, 0L, false, true);
            publish();
            return;
        }

        int paid = consume(owed);
        if (paid < owed) {
            paid += (int) Math.min(owed - paid, PowerLedger.draw(view, owed - paid, false));
            netStored = PowerLedger.networkStored(view);
        }
        for (CalculatorControllerBlockEntity other : controllers) {
            if (paid >= owed) break;
            if (other != this && !other.isRemoved()) paid += other.consume(owed - paid);
        }
        if (paid >= owed) {
            carry -= (long) paid * 100L;
            online = true;
            misses = 0;
        } else {
            carry = Math.min(carry - (long) paid * 100L, ratePerTick * 20L * GRACE);
            if (++misses >= GRACE) online = false;
        }
        refillFromStorages(view);
        closeSecond(view, paid, paid < owed, true);
        publish();
    }

    private void closeSecond(SccNetworkView view, long drawn, boolean shortage, boolean powered) {
        long gameTime = level == null ? 0L : level.getGameTime();
        ledger.second(groupCost, drawn, totalStored(), totalCapacity(), shortage, gameTime, powered);
        // Original closeSecond: only the lead controller publishes the shed set,
        // and the view's isShed() reads it for every consumer.
        java.util.List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        if (controllers.isEmpty() || controllers.get(0) == this) view.setShed(ledger.shed());
    }

    private void refillFromStorages(SccNetworkView view) {
        long room = energy.roomExact();
        if (room <= 0L) return;
        long request = Math.min(room, (long) ControllerRegistry.controllerTransfer() * 20L);
        long drawn = PowerLedger.draw(view, request, false);
        if (drawn <= 0L) return;
        long accepted = energy.give(drawn, false);
        if (accepted < drawn) PowerLedger.insert(view, drawn - accepted, false);
        netStored = PowerLedger.networkStored(view);
        setChanged();
    }

    /** Rebuilds per-block cost, group cost, breakdown survey and sleep map. */
    private void recount(SccNetworkView view) {
        long total = 0L;
        java.util.LinkedHashMap<String, Long> costs = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, Integer> counts = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, long[]> perBlock = new java.util.LinkedHashMap<>();
        if (level != null) {
            for (BlockPos pos : view.nodes()) {
                BlockEntity entity = level.getBlockEntity(pos);
                if (entity == null) continue;
                java.util.List<BlockEntity> parts = new java.util.ArrayList<>(1);
                parts.add(entity);
                if (entity instanceof SccCableBusBlockEntity bus) parts.addAll(bus.parts());
                for (BlockEntity part : parts) {
                    // SccPower has no controller case in this slice; the original costs it 0.
                    int cost = part instanceof CalculatorControllerBlockEntity ? 0 : SccPower.costOf(part);
                    total += cost;
                    String group = SccPowerGrid.groupOf(part);
                    costs.merge(group, (long) cost, Long::sum);
                    counts.merge(group, 1, Integer::sum);
                    String name = BuiltInRegistries.BLOCK.getKey(part.getBlockState().getBlock()).toString();
                    long[] row = perBlock.computeIfAbsent(name, ignored -> new long[2]);
                    row[0]++;
                    row[1] += cost;
                }
            }
        }
        fullRate = total;
        ratePerTick = total;
        groupCost = costs;
        groupCount = counts;
        nodeCount = view.nodes().size();

        java.util.List<java.util.Map.Entry<String, long[]>> rows = new java.util.ArrayList<>(perBlock.entrySet());
        rows.sort((left, right) -> Long.compare(right.getValue()[1], left.getValue()[1]));
        StringBuilder text = new StringBuilder(256);
        for (java.util.Map.Entry<String, long[]> row : rows) {
            if (text.length() > 0) text.append('\n');
            text.append(row.getKey()).append('\t').append(row.getValue()[0]).append('\t').append(row.getValue()[1]);
        }
        breakdown = text.toString();

        StringBuilder survey = new StringBuilder(128);
        for (SccTier tier : NetworkUpgrade.targets()) {
            NetworkUpgrade.Plan plan = NetworkUpgrade.survey(view, tier);
            if (plan.empty()) continue;
            if (survey.length() > 0) survey.append('\n');
            survey.append(tier.id()).append('\t').append(plan.blocks()).append('\t').append(plan.stones());
        }
        upgradeSurvey = survey.toString();
        asleep = ControllerRegistry.hooks().asleepAreas(view);
    }

    // ---- Client synchronization ---------------------------------------------

    void publish() {
        showRunning();
        int stored = (int) Math.min(Integer.MAX_VALUE, energy.stored());
        String upgrade = upgradeSurvey + "|" + asleep + "|"
                + (upgradeTarget() == null ? "" : upgradeTarget().id()) + "|" + upgradeDone() + "/" + upgradeTotal();
        String ledgerSignature = ledger.signature() + groupCost;
        if (stored != sentEnergy || ratePerTick != sentRate || nodeCount != sentNodes
                || online != sentOnline || !breakdown.equals(sentBreakdown)
                || !upgrade.equals(sentUpgrade) || netStored != sentNetStored
                || netCapacity != sentNetCapacity || !ledgerSignature.equals(sentLedger)
                || !leadAt.equals(sentLeadAt)) {
            sentLeadAt = leadAt;
            sentLedger = ledgerSignature;
            sentUpgrade = upgrade;
            sentNetStored = netStored;
            sentNetCapacity = netCapacity;
            sentEnergy = stored;
            sentRate = ratePerTick;
            sentNodes = nodeCount;
            sentOnline = online;
            sentBreakdown = breakdown;
            sync();
        }
    }

    private void showRunning() {
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        if (!state.hasProperty(CalculatorControllerBlock.ACTIVE)) return;
        boolean running = online();
        if (state.getValue(CalculatorControllerBlock.ACTIVE) == running) return;
        BlockState updated = state.setValue(CalculatorControllerBlock.ACTIVE, running);
        if (sccHost() != null && sccHostSide() != null) sccHost().updatePartState(sccHostSide(), updated);
        else level.setBlock(worldPosition, updated, 2);
    }

    private String leadText(CalculatorControllerBlockEntity lead) {
        BlockPos pos = lead.getBlockPos();
        String text = pos.getX() + " / " + pos.getY() + " / " + pos.getZ();
        if (lead.level != null && level != null && lead.level.dimension() != level.dimension()) {
            text += " (" + lead.level.dimension().location() + ")";
        }
        return text;
    }

    private void publishRules() {
        setChanged();
        sync();
    }

    // ---- Configuration and security entry points ----------------------------

    @Nullable public String applyRule(String encoded) { return ControllerServices.applyRule(this, encoded); }
    public void rulePlanned(String encoded) { ControllerServices.rulePlanned(this, encoded); }
    @Nullable public String applyRecipeRule(String key, String playerName) { return ControllerServices.applyRecipeRule(this, key, playerName); }
    public int importRecipeRules(UUID player, String data, String by) { return ControllerServices.importRecipeRules(this, player, data, by); }
    public void applyPower(String operation) { ControllerServices.applyPower(this, operation); }
    public void applyCompress(String raw) { ControllerServices.applyCompress(this, raw); }
    public void applyOrderTimeout(String raw) { ControllerServices.applyOrderTimeout(this, raw); }
    @Nullable public String applyConfig(String operation) { return ControllerServices.applyConfig(this, operation); }

    @Nullable public UUID owner() { return security.owner(); }
    public String ownerName() { return security.ownerName(); }
    public void setOwner(@Nullable UUID id, String name) { ControllerServices.setOwner(this, id, name); }
    public boolean may(@Nullable Player player, SecurityTerminalAcl.Right right) { return ControllerServices.may(this, player, right); }
    public boolean may(@Nullable UUID id, @Nullable String name, SecurityTerminalAcl.Right right) { return ControllerServices.may(this, id, name, right); }
    public boolean mayManage(@Nullable Player player) { return ControllerServices.mayManage(this, player); }
    public java.util.List<SecurityTerminalAcl.Trusted> trusted() { return security.trusted(); }
    public void trust(UUID id, String name, int bits) { ControllerServices.trust(this, id, name, bits); }
    public void untrust(UUID id) { ControllerServices.untrust(this, id); }

    // ---- NBT and synchronization --------------------------------------------

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ControllerServices.save(this, tag, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ControllerServices.load(this, tag, registries);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        forClients = true;
        CompoundTag tag;
        try {
            tag = saveWithoutMetadata(registries);
        } finally {
            forClients = false;
        }
        tag.remove("security");
        ledger.writeView(tag, groupCost, groupCount);
        return tag;
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public CompoundTag copySettings(HolderLookup.Provider registries) {
        return ControllerServices.copySettings(this, registries);
    }

    public void pasteSettings(CompoundTag tag, HolderLookup.Provider registries) {
        ControllerServices.pasteSettings(this, tag, registries);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("scc.gui.controller.title");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new CalculatorControllerMenu(containerId, inventory, worldPosition);
    }
}
