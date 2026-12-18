package de.scc.calculator.network;

import de.scc.calculator.SccServerConfig;
import de.scc.calculator.calc.BredTraits;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SccItemStore;
import de.scc.calculator.platform.storage.SccFluidStack;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import de.scc.calculator.platform.storage.SccTransactions;
import team.reborn.energy.api.EnergyStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable topology snapshot plus live aggregate operations over connected SCC storages.
 * Contents are read from the backing stores on demand; no stale inventory copy is retained.
 * The only mutable state is the controller-owned shed set used by {@link SccPowerGrid}.
 */
public final class SccNetworkView {
    private final Level level;
    private final BlockPos origin;
    private final List<BlockPos> nodes;
    private final List<BlockPos> cables;
    private final List<SccStorageBlockEntity> storages;
    private final List<SccStorageConnectorBlockEntity> connectors;
    /** Readable connectors after the original storeKey dedupe; never used for writes. */
    private final List<SccStorageConnectorBlockEntity> countedConnectors;
    private final List<BlockPos> terminals;
    private final List<BlockPos> devices;
    private final List<MachineEndpoint> machines;
    private final boolean truncated;
    private final Storage<ItemVariant> itemTransfer;
    private final Storage<FluidVariant> fluidTransfer;
    private final EnergyStorage energyTransfer;
    /** Deduplicated read-only views used for counting; never used for mutation. */
    private final Storage<ItemVariant> itemRead;
    private final Storage<FluidVariant> fluidRead;
    /** Real energy endpoints behind the machine-facing supply; the power grid draws from these. */
    private final List<EnergyStorage> energyParts;
    /** Deduplicated energy endpoints used for reads and simulated transfers. */
    private final List<EnergyStorage> countedEnergyParts;
    /** Groups switched off by the controller ledger. Empty means every group is powered. */
    private Set<String> shed = Set.of();
    private final SccNetworkChemicalAccess chemicalTransfer;
    private final SccNetworkLongStore sourceTransfer;
    private final SccNetworkLongStore soulTransfer;
    // Derived caches mirroring the original NetworkView's stock and bred indexes.
    private long stockAt = Long.MIN_VALUE;
    private final Map<StackKey, Long> stock = new LinkedHashMap<>();
    @Nullable private Map<StackKey, Long> stockView;
    private long bredIndexAt = Long.MIN_VALUE;
    private Map<Item, List<StackKey>> bredIndex = Map.of();
    private Map<Item, List<StackKey>> enchantedIndex = Map.of();

    private SccNetworkView(Level level, BlockPos origin, List<BlockPos> nodes,
                           List<BlockPos> cables, List<SccStorageBlockEntity> storages,
                           List<SccStorageConnectorBlockEntity> connectors, List<BlockPos> terminals, List<BlockPos> devices, List<MachineEndpoint> machines, boolean truncated) {
        this.level = level;
        this.origin = origin == null ? null : origin.immutable();
        this.nodes = List.copyOf(nodes);
        this.cables = List.copyOf(cables);
        this.storages = List.copyOf(storages);
        this.connectors = List.copyOf(connectors);
        this.countedConnectors = dedupeByStoreKey(this.connectors, this.storages);
        this.terminals = List.copyOf(terminals);
        this.devices = List.copyOf(devices);
        this.machines = List.copyOf(machines);
        this.truncated = truncated;
        List<ItemEndpoint> insertEndpoints = new ArrayList<>();
        List<ItemEndpoint> extractEndpoints = new ArrayList<>();
        List<ItemEndpoint> readEndpoints = new ArrayList<>();
        List<Storage<FluidVariant>> fluidParts = new ArrayList<>();
        List<Storage<FluidVariant>> countedFluidParts = new ArrayList<>();
        List<EnergyStorage> energyParts = new ArrayList<>();
        List<EnergyStorage> countedEnergyParts = new ArrayList<>();
        List<SccChemicalAccess> chemicalParts = new ArrayList<>();
        List<LongStoreHandler> sourceParts = new ArrayList<>();
        List<LongStoreHandler> soulParts = new ArrayList<>();
        for (SccStorageBlockEntity storage : this.storages) {
            Storage<ItemVariant> items = storage.itemTransferStorage();
            if (items != null) {
                if (storage.flow().writes()) insertEndpoints.add(new ItemEndpoint(
                        storage.priority(), storage.getBlockPos().asLong(), -1, items));
                if (storage.flow().reads()) {
                    ItemEndpoint endpoint = new ItemEndpoint(
                            storage.extractPriority(), storage.getBlockPos().asLong(), -1, items);
                    extractEndpoints.add(endpoint);
                    readEndpoints.add(endpoint);
                }
            }
            if (storage.fluidTransferStorage() != null) {
                fluidParts.add(storage.fluidTransferStorage());
                countedFluidParts.add(storage.fluidTransferStorage());
            }
            if (storage.energyTransferStorage() != null) {
                energyParts.add(storage.energyTransferStorage());
                countedEnergyParts.add(storage.energyTransferStorage());
            }
            if (storage.kind() == SccStorageBlock.Kind.CHEMICAL) chemicalParts.add(storage.chemicalAccess());
            if (storage.kind() == SccStorageBlock.Kind.SOURCE) sourceParts.add(storage.sourceHandler());
            if (storage.kind() == SccStorageBlock.Kind.SOUL) soulParts.add(storage.soulHandler());
        }
        for (SccStorageConnectorBlockEntity connector : this.connectors) {
            int side = connector.sccHostSide() == null ? -1 : connector.sccHostSide().get3DDataValue();
            if (connector.hasItemEndpoint()) {
                if (connector.flow().writes()) insertEndpoints.add(new ItemEndpoint(
                        connector.priority(), connector.getBlockPos().asLong(), side, connector.itemTransferStorage()));
                if (connector.flow().reads()) extractEndpoints.add(new ItemEndpoint(
                        connector.extractPriority(), connector.getBlockPos().asLong(), side, connector.itemTransferStorage()));
            }
            if (connector.hasEnergyEndpoint()) energyParts.add(connector.energyTransferStorage());
        }
        // Counting (iteration) sees one entry per real inventory; insertion and
        // extraction above still reach every connector so filters never lose access.
        for (SccStorageConnectorBlockEntity connector : this.countedConnectors) {
            int side = connector.sccHostSide() == null ? -1 : connector.sccHostSide().get3DDataValue();
            if (connector.hasItemEndpoint() && connector.flow().reads()) {
                readEndpoints.add(new ItemEndpoint(
                        connector.extractPriority(), connector.getBlockPos().asLong(), side, connector.itemTransferStorage()));
            }
            if (connector.hasFluidEndpoint()) countedFluidParts.add(connector.fluidTransferStorage());
            if (connector.hasEnergyEndpoint()) countedEnergyParts.add(connector.energyTransferStorage());
        }
        Comparator<ItemEndpoint> endpointOrder = Comparator.comparingInt(ItemEndpoint::priority).reversed()
                .thenComparingLong(ItemEndpoint::position).thenComparingInt(ItemEndpoint::side);
        insertEndpoints.sort(endpointOrder);
        extractEndpoints.sort(endpointOrder);
        readEndpoints.sort(endpointOrder);
        List<Storage<ItemVariant>> itemInsertParts = insertEndpoints.stream().map(ItemEndpoint::storage).toList();
        List<Storage<ItemVariant>> itemExtractParts = extractEndpoints.stream().map(ItemEndpoint::storage).toList();
        this.itemTransfer = new SccNetworkItemStorage(itemInsertParts, itemExtractParts);
        this.itemRead = new SccNetworkItemStorage(List.<Storage<ItemVariant>>of(), readEndpoints.stream().map(ItemEndpoint::storage).toList());
        this.fluidTransfer = new SccNetworkFluidStorage(fluidParts);
        this.fluidRead = new SccNetworkFluidStorage(countedFluidParts);
        this.countedEnergyParts = List.copyOf(countedEnergyParts);
        this.energyTransfer = new SccMachineEnergySupply(new SccNetworkEnergyStorage(this.countedEnergyParts));
        this.energyParts = List.copyOf(energyParts);
        this.chemicalTransfer = new SccNetworkChemicalAccess(chemicalParts);
        this.sourceTransfer = new SccNetworkLongStore(sourceParts);
        this.soulTransfer = new SccNetworkLongStore(soulParts);
    }

    private record ItemEndpoint(int priority, long position, int side, Storage<ItemVariant> storage) { }

    static SccNetworkView empty(Level level, BlockPos origin) {
        return new SccNetworkView(level, origin, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), false);
    }

    static SccNetworkView from(Level level, BlockPos origin, SccNetworkTopology.Result topology) {
        List<BlockPos> nodes = new ArrayList<>();
        List<BlockPos> cables = new ArrayList<>();
        List<SccStorageBlockEntity> storages = new ArrayList<>();
        List<SccStorageConnectorBlockEntity> connectors = new ArrayList<>();
        List<BlockPos> terminals = new ArrayList<>();
        List<BlockPos> devices = new ArrayList<>();
        List<MachineEndpoint> machines = new ArrayList<>();
        if (level != null && topology != null) {
            // The scan can reach the same endpoint more than once (for example a
            // hosted Cable Bus part); identity keeps one live object per entry.
            Set<SccStorageBlockEntity> seenStorages = Collections.newSetFromMap(new IdentityHashMap<>());
            Set<SccStorageConnectorBlockEntity> seenConnectors = Collections.newSetFromMap(new IdentityHashMap<>());
            for (SccNetworkTopology.Node node : topology.nodes()) {
                BlockPos pos = new BlockPos(node.position().x(), node.position().y(), node.position().z());
                nodes.add(pos.immutable());
                if (node.kind() == SccNetworkTopology.Kind.CABLE) cables.add(pos.immutable());
                else if (node.kind() == SccNetworkTopology.Kind.TERMINAL) addOnce(terminals, pos);
                else if (node.kind() == SccNetworkTopology.Kind.DEVICE) addOnce(devices, pos);
                else if (node.kind() == SccNetworkTopology.Kind.MACHINE) {
                    ResourceLocation alias = ResourceLocation.tryParse(node.machineAlias());
                    if (alias != null) machines.add(new MachineEndpoint(pos.immutable(), alias));
                }
                else if (level.getBlockEntity(pos) instanceof SccStorageBlockEntity storage) {
                    if (seenStorages.add(storage)) storages.add(storage);
                }
                else if (level.getBlockEntity(pos) instanceof SccStorageConnectorBlockEntity connector) {
                    if (seenConnectors.add(connector)) connectors.add(connector);
                }

                // A Cable Bus occupies one world position but may host multiple
                // network endpoints. Count those hosted endpoints exactly once
                // in the aggregate view; do not enqueue them as extra graph cells.
                if (level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus) {
                    for (net.minecraft.world.level.block.entity.BlockEntity part : bus.parts()) {
                        if (part instanceof SccStorageBlockEntity storagePart) {
                            if (seenStorages.add(storagePart)) storages.add(storagePart);
                        } else if (part instanceof SccStorageConnectorBlockEntity connectorPart) {
                            if (seenConnectors.add(connectorPart)) connectors.add(connectorPart);
                        } else if (part instanceof SccTerminalBlockEntity) {
                            addOnce(terminals, pos);
                        } else if (part instanceof SccNetworkBlockEntity) {
                            addOnce(devices, pos);
                        }
                    }
                }
            }
        }
        storages.sort(Comparator.comparingLong(storage -> storage.getBlockPos().asLong()));
        connectors.sort(Comparator.comparingLong(connector -> connector.getBlockPos().asLong()));
        machines.sort(Comparator.comparingLong(machine -> machine.position().asLong()));
        return new SccNetworkView(level, origin, nodes, cables, storages, connectors, terminals, devices, machines,
                topology != null && topology.truncated());
    }

    public Level level() { return level; }
    public BlockPos origin() { return origin; }
    public List<BlockPos> nodes() { return nodes; }
    public List<BlockPos> cables() { return cables; }
    public List<SccStorageBlockEntity> storages() { return storages; }
    public List<SccStorageConnectorBlockEntity> connectors() { return connectors; }
    /** Readable connectors after storeKey dedupe; use for counting, never for writes. */
    public List<SccStorageConnectorBlockEntity> countedConnectors() { return countedConnectors; }
    /** Durable internal item stores; external connector endpoints are not escrow owners. */
    public List<SccItemStore> itemStores() {
        List<SccItemStore> result = new ArrayList<>();
        for (SccStorageBlockEntity storage : storages) {
            if (storage.kind() != SccStorageBlock.Kind.ITEM) continue;
            SccItemStore store = storage.storage().items();
            if (store != null) result.add(store);
        }
        return List.copyOf(result);
    }

    public List<BlockPos> terminals() { return terminals; }
    public List<BlockPos> devices() { return devices; }
    public int deviceCount() { return devices.size(); }
    public List<MachineEndpoint> machines() { return machines; }
    public int machineCount() { return machines.size(); }
    public int nodeCount() { return nodes.size(); }
    public int cableCount() { return cables.size(); }
    public int storageCount() {
        return storages.size() + (int) connectors.stream()
                .filter(connector -> connector.hasItemEndpoint() || connector.hasFluidEndpoint() || connector.hasEnergyEndpoint())
                .count();
    }
    public int terminalCount() { return terminals.size(); }
    /**
     * Processing Calculators attached to this component. The original kept live
     * entity references; the port keeps node positions, so hosted parts are
     * resolved on demand. The original ifOnline gate is not applied here; the
     * reason is reported separately by {@link #offlineReason()}.
     */
    public List<ProcessingCalculatorBlockEntity> processors() {
        if (level == null) return List.of();
        List<ProcessingCalculatorBlockEntity> result = new ArrayList<>();
        for (BlockPos pos : devices) {
            for (BlockEntity entity : entitiesAt(pos)) {
                if (entity instanceof ProcessingCalculatorBlockEntity calculator
                        && !result.contains(calculator)) {
                    result.add(calculator);
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Calculation Crafters attached to this component. Crafters are registered
     * machine adapters (not hosted network parts), so they are resolved from the
     * machine endpoints on demand.
     */
    public List<SccCalculationCrafterBlockEntity> crafters() {
        if (level == null) return List.of();
        List<SccCalculationCrafterBlockEntity> result = new ArrayList<>();
        for (MachineEndpoint machine : machines) {
            for (BlockEntity entity : entitiesAt(machine.position())) {
                if (entity instanceof SccCalculationCrafterBlockEntity crafter
                        && !result.contains(crafter)) {
                    result.add(crafter);
                }
            }
        }
        return List.copyOf(result);
    }

    /** Finds a queued or running terminal job by id, like the original CraftJob lookup. */
    @Nullable
    public SccCraftJobQueue.Job jobById(long id) {
        for (BlockPos pos : terminals) {
            for (BlockEntity entity : entitiesAt(pos)) {
                if (entity instanceof SccTerminalBlockEntity terminal) {
                    SccCraftJobQueue.Job job = terminal.craftJobs().byId(id);
                    // The original searched only active/queued jobs, not history.
                    if (job != null && !job.terminal()) return job;
                }
            }
        }
        return null;
    }

    public int itemStorageCount() { return countStores(SccStorageBlock.Kind.ITEM) + (int) connectors.stream().filter(SccStorageConnectorBlockEntity::hasItemEndpoint).count(); }
    public int fluidStorageCount() { return countStores(SccStorageBlock.Kind.FLUID) + (int) connectors.stream().filter(SccStorageConnectorBlockEntity::hasFluidEndpoint).count(); }
    public int energyStorageCount() { return countStores(SccStorageBlock.Kind.ENERGY) + (int) connectors.stream().filter(SccStorageConnectorBlockEntity::hasEnergyEndpoint).count(); }
    public int chemicalStorageCount() { return countStores(SccStorageBlock.Kind.CHEMICAL); }
    public int sourceStorageCount() { return countStores(SccStorageBlock.Kind.SOURCE); }
    public int soulStorageCount() { return countStores(SccStorageBlock.Kind.SOUL); }
    public boolean truncated() { return truncated; }
    public boolean online() {
        return level != null && !nodes.isEmpty() && (!storages.isEmpty()
                || connectors.stream().anyMatch(connector -> connector.hasItemEndpoint()
                || connector.hasFluidEndpoint() || connector.hasEnergyEndpoint()));
    }

    /**
     * Why the network is offline, exactly like the original
     * {@code NetworkScanner.checkPower}: {@code ""} (online), {@code "nocontroller"}
     * or {@code "nopower"}. Recomputed on every call like the original, which
     * re-ran checkPower for each cache hit.
     */
    public String offlineReason() {
        SccServerConfig config = SccServerConfig.get();
        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(this);
        if (config.requireController && controllers.isEmpty()) return "nocontroller";
        if (!config.power) return "";
        if (controllers.isEmpty()) return "nocontroller";
        for (CalculatorControllerBlockEntity controller : controllers) {
            if (controller.online()) return "";
        }
        return "nopower";
    }

    /** A loaded, adapter-recognized machine attached to this network component. */
    public record MachineEndpoint(BlockPos position, ResourceLocation alias) {
        public MachineEndpoint {
            if (position == null || alias == null) throw new IllegalArgumentException("Machine endpoint needs position and alias");
            position = position.immutable();
        }
    }

    /** Aggregated transactional item view spanning every connected item store. */
    public Storage<ItemVariant> itemTransferStorage() { return itemTransfer; }

    /** Aggregated transactional fluid view spanning every connected fluid store. */
    public Storage<FluidVariant> fluidTransferStorage() { return fluidTransfer; }

    /** Aggregated transactional energy view spanning every connected energy store. */
    public EnergyStorage energyTransferStorage() { return energyTransfer; }

    /** Aggregate access for SCC's registry-independent chemical tanks. */
    public SccNetworkChemicalAccess chemicalTransferStorage() { return chemicalTransfer; }

    /** Aggregate access for Source values across connected SCC stores. */
    public LongStoreHandler sourceTransferStorage() { return sourceTransfer; }

    /** Aggregate access for Soul values across connected SCC stores. */
    public LongStoreHandler soulTransferStorage() { return soulTransfer; }

    public Map<StackKey, Long> itemContents() {
        Map<StackKey, Long> contents = new LinkedHashMap<>();
        for (StorageView<ItemVariant> view : itemRead) {
            if (view.isResourceBlank()) continue;
            long amount = view.getAmount();
            if (amount <= 0L) continue;
            ItemStack stack = view.getResource().toStack(1);
            StackKey key = StackKey.of(stack);
            if (key != null) contents.merge(key, amount, SccNetworkView::saturatedAdd);
        }
        return Collections.unmodifiableMap(contents);
    }

    /**
     * Stock keyed by exact variant, cached for {@code maxAge} ticks like the
     * original sweep. The port reads live stores, so an expired cache simply
     * re-reads them; there is no incremental stock ledger to rebuild.
     */
    public Map<StackKey, Long> stockLookup(long gameTime, int maxAge) {
        if (stockAt == Long.MIN_VALUE || gameTime < stockAt || gameTime - stockAt > maxAge) {
            stockAt = gameTime;
            stock.clear();
            stock.putAll(itemContents());
        }
        if (stockView == null) stockView = Collections.unmodifiableMap(stock);
        return stockView;
    }

    public Map<Item, Long> itemCountsByItem() {
        Map<Item, Long> counts = new LinkedHashMap<>();
        for (Map.Entry<StackKey, Long> entry : itemContents().entrySet()) {
            if (entry.getKey() != null && entry.getKey().item() != null) {
                counts.merge(entry.getKey().item(), entry.getValue(), SccNetworkView::saturatedAdd);
            }
        }
        return Collections.unmodifiableMap(counts);
    }

    public long count(StackKey key) {
        if (key == null) return 0L;
        long total = 0L;
        for (StorageView<ItemVariant> view : itemRead) {
            if (view.isResourceBlank() || view.getAmount() <= 0L) continue;
            ItemStack stack = view.getResource().toStack((int) Math.min(view.getAmount(), Integer.MAX_VALUE));
            if (key.matches(stack)) total = saturatedAdd(total, view.getAmount());
        }
        return total;
    }

    /**
     * Counts several keys in one sweep over the read endpoints: the stack is
     * resolved once per endpoint instead of once per key. Same matching rule as
     * {@link #count(StackKey)}.
     */
    public Map<StackKey, Long> countAll(Collection<StackKey> keys) {
        Map<StackKey, Long> totals = new HashMap<>();
        if (keys == null || keys.isEmpty()) return totals;
        Set<StackKey> wanted = new LinkedHashSet<>();
        for (StackKey key : keys) if (key != null) wanted.add(key);
        for (StackKey key : wanted) totals.put(key, 0L);
        for (StorageView<ItemVariant> view : itemRead) {
            if (view.isResourceBlank() || view.getAmount() <= 0L) continue;
            ItemStack stack = view.getResource().toStack((int) Math.min(view.getAmount(), Integer.MAX_VALUE));
            long amount = view.getAmount();
            for (StackKey key : wanted) {
                if (key.matches(stack)) totals.merge(key, amount, SccNetworkView::saturatedAdd);
            }
        }
        return totals;
    }

    /**
     * Stock of {@code key} plus its allowed bred/enchanted copies. Each stored
     * stack is counted once, even if the plain key would already match it
     * (the original {@code countFor}).
     */
    public long countFor(StackKey key, boolean enchantedAllowed) {
        if (key == null) return 0L;
        List<StackKey> variants = bredFor(key, enchantedAllowed);
        long total = 0L;
        for (StorageView<ItemVariant> view : itemRead) {
            if (view.isResourceBlank() || view.getAmount() <= 0L) continue;
            ItemStack stack = view.getResource().toStack((int) Math.min(view.getAmount(), Integer.MAX_VALUE));
            boolean matches = key.matches(stack);
            for (int index = 0; !matches && index < variants.size(); index++) {
                matches = variants.get(index).matches(stack);
            }
            if (matches) total = saturatedAdd(total, view.getAmount());
        }
        return total;
    }

    /** True when any readable store holds a positive amount matching {@code key}. */
    public boolean has(@Nullable StackKey key) {
        if (key == null) return false;
        for (StorageView<ItemVariant> view : itemRead) {
            if (view.isResourceBlank() || view.getAmount() <= 0L) continue;
            if (key.matches(view.getResource().toStack(1))) return true;
        }
        return false;
    }

    /**
     * First exact variant in readable stock matching {@code key}, or
     * {@link ItemStack#EMPTY}. Callers use it to keep component identity when a
     * logical key can cover several variants.
     */
    public ItemStack exemplar(@Nullable StackKey key) {
        if (key == null) return ItemStack.EMPTY;
        for (StorageView<ItemVariant> view : itemRead) {
            if (view.isResourceBlank() || view.getAmount() <= 0L) continue;
            ItemStack stack = view.getResource().toStack(1);
            if (key.matches(stack)) return stack;
        }
        return ItemStack.EMPTY;
    }

    /**
     * Bred variants of the same item present in stock, weakest first. Mirrors the
     * original index: only plain keys of real items qualify, and only when the
     * server-side bred-seed option is active. The index follows the stock cache.
     */
    public List<StackKey> bredFor(@Nullable StackKey key) {
        return bredFor(key, false);
    }

    /**
     * Bred and (when allowed) enchanted variants of the same item present in
     * stock, weakest first. Mirrors the original index: only plain keys of real
     * items qualify, and only when the matching server option is active.
     */
    public List<StackKey> bredFor(@Nullable StackKey key, boolean enchantedAllowed) {
        if (key == null || !key.plain() || key.item() instanceof SubstanceItem || level == null) {
            return List.of();
        }
        boolean bred = BredTraits.serverBred();
        boolean enchanted = BredTraits.serverEnchanted() && (enchantedAllowed || EnchantedUse.current());
        if (!bred && !enchanted) return List.of();
        stockLookup(level.getGameTime(), 20);
        if (stockAt != bredIndexAt) {
            Map<Item, List<StackKey>> bredMap = new HashMap<>();
            Map<Item, List<StackKey>> enchantedMap = new HashMap<>();
            for (StackKey candidate : stock.keySet()) {
                if (candidate == null || candidate.plain()) continue;
                if (BredTraits.isBred(candidate)) {
                    bredMap.computeIfAbsent(candidate.item(), ignored -> new ArrayList<>(2)).add(candidate);
                } else if (BredTraits.isEnchantedCopy(candidate)) {
                    enchantedMap.computeIfAbsent(candidate.item(), ignored -> new ArrayList<>(2)).add(candidate);
                }
            }
            for (Map<Item, List<StackKey>> index : List.of(bredMap, enchantedMap)) {
                for (List<StackKey> variants : index.values()) {
                    if (variants.size() > 1) variants.sort(BredTraits.WEAKEST_FIRST);
                }
            }
            bredIndexAt = stockAt;
            bredIndex = bredMap;
            enchantedIndex = enchantedMap;
        }
        List<StackKey> bredVariants = bred ? bredIndex.getOrDefault(key.item(), List.of()) : List.of();
        List<StackKey> enchantedVariants = enchanted ? enchantedIndex.getOrDefault(key.item(), List.of()) : List.of();
        if (enchantedVariants.isEmpty()) return bredVariants;
        if (bredVariants.isEmpty()) return enchantedVariants;
        List<StackKey> combined = new ArrayList<>(bredVariants.size() + enchantedVariants.size());
        combined.addAll(bredVariants);
        combined.addAll(enchantedVariants);
        return combined;
    }

    /**
     * Amount of {@code key} committed to ACTIVE durable escrow operations on the
     * network's internal item stores. External connector endpoints cannot own
     * SCC escrow, so they never contribute reservations.
     */
    public long reserved(StackKey key) {
        if (key == null) return 0L;
        long total = 0L;
        for (SccStorageBlockEntity storage : storages) {
            if (storage.kind() != SccStorageBlock.Kind.ITEM || !storage.flow().reads()) continue;
            SccItemStore store = storage.storage().items();
            if (store != null) total = saturatedAdd(total, store.reserved(key));
        }
        return total;
    }

    /**
     * Amount of {@code key} extractable without breaking an active escrow
     * reservation anywhere on the network. Internal stores answer from their
     * escrow ledger; external connector endpoints have no SCC escrow and are
     * counted as-is.
     */
    public long free(StackKey key) {
        if (key == null) return 0L;
        long total = 0L;
        for (SccStorageBlockEntity storage : storages) {
            if (storage.kind() != SccStorageBlock.Kind.ITEM || !storage.flow().reads()) continue;
            SccItemStore store = storage.storage().items();
            if (store != null) total = saturatedAdd(total, store.free(key));
        }
        for (SccStorageConnectorBlockEntity connector : countedConnectors) {
            if (!connector.hasItemEndpoint() || !connector.flow().reads()) continue;
            Storage<ItemVariant> endpoint = connector.itemTransferStorage();
            if (endpoint == null) continue;
            for (StorageView<ItemVariant> view : endpoint) {
                if (view.isResourceBlank() || view.getAmount() <= 0L) continue;
                if (key.matches(view.getResource().toStack(1))) {
                    total = saturatedAdd(total, view.getAmount());
                }
            }
        }
        return total;
    }

    /**
     * Original {@code countFor} minus active escrow: free stock of {@code key}
     * plus the bred/enchanted copies the job is allowed to use.
     */
    public long freeFor(StackKey key, boolean enchantedAllowed) {
        if (key == null) return 0L;
        long total = 0L;
        List<StackKey> variants = bredFor(key, enchantedAllowed);
        for (SccStorageBlockEntity storage : storages) {
            if (storage.kind() != SccStorageBlock.Kind.ITEM || !storage.flow().reads()) continue;
            SccItemStore store = storage.storage().items();
            if (store == null) continue;
            total = saturatedAdd(total, store.free(key));
            for (StackKey variant : variants) {
                if (variant != null && !variant.equals(key)) total = saturatedAdd(total, store.free(variant));
            }
        }
        for (SccStorageConnectorBlockEntity connector : countedConnectors) {
            if (!connector.hasItemEndpoint() || !connector.flow().reads()) continue;
            Storage<ItemVariant> endpoint = connector.itemTransferStorage();
            if (endpoint == null) continue;
            for (StorageView<ItemVariant> view : endpoint) {
                if (view.isResourceBlank() || view.getAmount() <= 0L) continue;
                ItemStack stack = view.getResource().toStack(1);
                boolean matches = key.matches(stack);
                for (int index = 0; !matches && index < variants.size(); index++) {
                    matches = variants.get(index).matches(stack);
                }
                if (matches) total = saturatedAdd(total, view.getAmount());
            }
        }
        return total;
    }

    /** Extracts at most {@link #free(StackKey)} items, never touching active escrow stock. */
    public ItemStack extractFree(StackKey key, ItemStack exemplar, int amount, boolean simulate) {        if (key == null || exemplar == null || exemplar.isEmpty() || amount <= 0
                || !key.matches(exemplar)) return ItemStack.EMPTY;
        long free = free(key);
        int allowed = (int) Math.min((long) amount, Math.min(free, (long) Integer.MAX_VALUE));
        return allowed <= 0 ? ItemStack.EMPTY : extract(key, exemplar, allowed, simulate);
    }

    /** Inserts transactionally into internal stores and external connector targets. */
    public ItemStack insert(ItemStack stack, boolean simulate) {
        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        try (Transaction transaction = SccTransactions.open()) {
            long moved = itemTransfer.insert(ItemVariant.of(stack), stack.getCount(), transaction);
            if (!simulate) transaction.commit();
            long remaining = stack.getCount() - moved;
            return remaining <= 0 ? ItemStack.EMPTY : stack.copyWithCount((int) remaining);
        }
    }

    /** Transactional insertion into all writable endpoints except the source local store. */
    public long insertExcluding(SccStorageBlockEntity excluded, ItemVariant variant,
                                long amount, TransactionContext transaction) {
        if (variant == null || variant.isBlank() || amount <= 0L || transaction == null) return 0L;
        List<ItemEndpoint> endpoints = new ArrayList<>();
        for (SccStorageBlockEntity storage : storages) {
            if (storage == excluded || !storage.flow().writes()) continue;
            Storage<ItemVariant> endpoint = storage.itemTransferStorage();
            if (endpoint != null) endpoints.add(new ItemEndpoint(
                    storage.priority(), storage.getBlockPos().asLong(), -1, endpoint));
        }
        for (SccStorageConnectorBlockEntity connector : connectors) {
            if (!connector.flow().writes() || !connector.hasItemEndpoint()) continue;
            int side = connector.sccHostSide() == null ? -1 : connector.sccHostSide().get3DDataValue();
            endpoints.add(new ItemEndpoint(connector.priority(), connector.getBlockPos().asLong(), side,
                    connector.itemTransferStorage()));
        }
        endpoints.sort(Comparator.comparingInt(ItemEndpoint::priority).reversed()
                .thenComparingLong(ItemEndpoint::position).thenComparingInt(ItemEndpoint::side));
        SccNetworkItemStorage targets = new SccNetworkItemStorage(
                endpoints.stream().map(ItemEndpoint::storage).toList(), List.of());
        return targets.insert(variant, amount, transaction);
    }

    /** Inserts into every network destination except the local storage being drained. */
    public ItemStack insertExcluding(SccStorageBlockEntity excluded, ItemStack stack, boolean simulate) {        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        List<ItemEndpoint> endpoints = new ArrayList<>();
        for (SccStorageBlockEntity storage : storages) {
            if (storage == excluded || !storage.flow().writes()) continue;
            Storage<ItemVariant> endpoint = storage.itemTransferStorage();
            if (endpoint != null) endpoints.add(new ItemEndpoint(
                    storage.priority(), storage.getBlockPos().asLong(), -1, endpoint));
        }
        for (SccStorageConnectorBlockEntity connector : connectors) {
            if (!connector.flow().writes() || !connector.hasItemEndpoint()) continue;
            int side = connector.sccHostSide() == null ? -1 : connector.sccHostSide().get3DDataValue();
            endpoints.add(new ItemEndpoint(connector.priority(), connector.getBlockPos().asLong(), side,
                    connector.itemTransferStorage()));
        }
        endpoints.sort(Comparator.comparingInt(ItemEndpoint::priority).reversed()
                .thenComparingLong(ItemEndpoint::position).thenComparingInt(ItemEndpoint::side));
        SccNetworkItemStorage targets = new SccNetworkItemStorage(
                endpoints.stream().map(ItemEndpoint::storage).toList(), List.of());
        try (Transaction transaction = SccTransactions.open()) {
            long inserted = targets.insert(ItemVariant.of(stack), stack.getCount(), transaction);
            if (!simulate) transaction.commit();
            long remaining = stack.getCount() - inserted;
            return remaining <= 0L ? ItemStack.EMPTY : stack.copyWithCount((int) remaining);
        }
    }

    /** Transactional fluid insertion into every writable endpoint except the source local store. */
    public long insertFluidExcluding(SccStorageBlockEntity excluded, FluidVariant variant,
                                     long amount, TransactionContext transaction) {
        if (variant == null || variant.isBlank() || amount <= 0L || transaction == null) return 0L;
        List<Storage<FluidVariant>> endpoints = new ArrayList<>();
        for (SccStorageBlockEntity storage : storages) {
            if (storage == excluded || !storage.flow().writes()) continue;
            Storage<FluidVariant> endpoint = storage.fluidTransferStorage();
            if (endpoint != null) endpoints.add(endpoint);
        }
        for (SccStorageConnectorBlockEntity connector : connectors) {
            if (connector.hasFluidEndpoint() && connector.flow().writes()) {
                endpoints.add(connector.fluidTransferStorage());
            }
        }
        return new SccNetworkFluidStorage(endpoints).insert(variant, amount, transaction);
    }

    /** Extracts a matching component-sensitive variant across internal and external stores. */
    public ItemStack extract(StackKey key, ItemStack exemplar, int amount, boolean simulate) {
        if (key == null || exemplar == null || exemplar.isEmpty() || amount <= 0) return ItemStack.EMPTY;
        try (Transaction transaction = SccTransactions.open()) {
            long moved = itemTransfer.extract(ItemVariant.of(exemplar), amount, transaction);
            if (!simulate) transaction.commit();
            return moved <= 0 ? ItemStack.EMPTY : exemplar.copyWithCount((int) Math.min(moved, Integer.MAX_VALUE));
        }
    }

    public Map<Fluid, Long> fluidContents() {
        Map<Fluid, Long> contents = new LinkedHashMap<>();
        for (StorageView<FluidVariant> view : fluidRead) {
            if (view.isResourceBlank() || view.getAmount() < SccFluidStack.DROPLETS_PER_MB) continue;
            long amountMb = view.getAmount() / SccFluidStack.DROPLETS_PER_MB;
            contents.merge(view.getResource().getFluid(), amountMb, SccNetworkView::saturatedAdd);
        }
        return Collections.unmodifiableMap(contents);
    }

    public Map<String, Long> chemicalContents() {
        Map<String, Long> contents = new LinkedHashMap<>();
        for (SccStorageBlockEntity storage : storages) {
            if (storage.kind() == SccStorageBlock.Kind.CHEMICAL) storage.storage().collectChemicals(contents);
        }
        return Collections.unmodifiableMap(contents);
    }

    /** Original {@code NetworkView.energyStored}: sum over deduplicated real stores. */
    public long energyStored() {
        long total = 0L;
        for (EnergyStorage part : countedEnergyParts) total = saturatedAdd(total, part.getAmount());
        return total;
    }

    /**
     * Original {@code NetworkView.giveEnergy}: fills the connected energy stores
     * first, then the controller buffers. The machine-facing supply stays as-is.
     * Simulated transfers walk the deduplicated list, like the original.
     */
    public long giveEnergy(long amount, boolean simulate) {
        if (amount <= 0L) return 0L;
        long moved = 0L;
        try (Transaction transaction = SccTransactions.open()) {
            for (EnergyStorage part : simulate ? countedEnergyParts : energyParts) {
                if (moved >= amount) break;
                moved += part.insert(amount - moved, transaction);
            }
            if (!simulate && moved > 0L) transaction.commit();
        }
        for (CalculatorControllerBlockEntity controller : ControllerRegistry.controllers(this)) {
            if (moved >= amount) break;
            moved += controller.acceptFromNetwork((int) Math.min(Integer.MAX_VALUE, amount - moved), simulate);
        }
        return moved;
    }

    /** Original {@code NetworkView.drawEnergy}: drains the connected energy stores. */
    public long drawEnergy(long amount, boolean simulate) {
        if (amount <= 0L) return 0L;
        long moved = 0L;
        try (Transaction transaction = SccTransactions.open()) {
            for (EnergyStorage part : simulate ? countedEnergyParts : energyParts) {
                if (moved >= amount) break;
                moved += part.extract(amount - moved, transaction);
            }
            if (!simulate && moved > 0L) transaction.commit();
        }
        return moved;
    }

    /** Original {@code NetworkView.drawPowerRaw}: stores plus the controller reserve. */
    long drawPowerRaw(long amount, boolean simulate) {
        long moved = drawEnergy(amount, simulate);
        for (CalculatorControllerBlockEntity controller : ControllerRegistry.controllers(this)) {
            if (moved >= amount) break;
            moved += controller.spareEnergy(amount - moved, simulate);
        }
        return moved;
    }

    /** Original {@code NetworkView.isShed}: false while no group is switched off. */
    public boolean isShed(String group) {
        return !shed.isEmpty() && shed.contains(group);
    }

    /** Original {@code NetworkView.setShed}; the controller ledger owns the set. */
    void setShed(Set<String> groups) {
        shed = groups == null || groups.isEmpty() ? Set.of() : Set.copyOf(groups);
    }

    public long sourceStored() {
        long total = 0L;
        for (SccStorageBlockEntity storage : storages) {
            if (storage.kind() == SccStorageBlock.Kind.SOURCE) total = saturatedAdd(total, storage.storage().source().stored());
        }
        return total;
    }

    public long soulStored() {
        long total = 0L;
        for (SccStorageBlockEntity storage : storages) {
            if (storage.kind() == SccStorageBlock.Kind.SOUL) total = saturatedAdd(total, storage.storage().souls().stored());
        }
        return total;
    }

    public long totalItemAmount() {
        long total = 0L;
        for (StorageView<ItemVariant> view : itemRead) {
            if (!view.isResourceBlank()) total = saturatedAdd(total, view.getAmount());
        }
        return total;
    }

    public long totalFluidAmountMb() {
        long total = 0L;
        for (StorageView<FluidVariant> view : fluidRead) {
            if (!view.isResourceBlank()) total = saturatedAdd(total, view.getAmount() / SccFluidStack.DROPLETS_PER_MB);
        }
        return total;
    }

    public boolean empty() {
        for (SccStorageBlockEntity storage : storages) if (!storage.emptyStore()) return false;
        for (StorageView<ItemVariant> view : itemRead) if (!view.isResourceBlank() && view.getAmount() > 0L) return false;
        for (StorageView<FluidVariant> view : fluidRead) if (!view.isResourceBlank() && view.getAmount() > 0L) return false;
        return energyStored() <= 0L;
    }

    /** The block entity at a node position plus any parts hosted by a Cable Bus there. */
    private List<BlockEntity> entitiesAt(BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return List.of();
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) return List.of();
        if (!(entity instanceof SccCableBusBlockEntity bus)) return List.of(entity);
        List<BlockEntity> entities = new ArrayList<>(bus.parts().size() + 1);
        entities.add(entity);
        entities.addAll(bus.parts());
        return entities;
    }

    private int countStores(SccStorageBlock.Kind kind) {
        int count = 0;
        for (SccStorageBlockEntity storage : storages) if (storage.kind() == kind) count++;
        return count;
    }

    /**
     * Original {@code NetworkView.once}: one readable endpoint per underlying
     * inventory. Local SCC stores win over external connectors that reach the
     * same inventory; endpoints without a key are never dropped. Order is the
     * extraction order, so the highest priority connector represents a group.
     */
    private static List<SccStorageConnectorBlockEntity> dedupeByStoreKey(
            List<SccStorageConnectorBlockEntity> connectors, List<SccStorageBlockEntity> storages) {
        Set<Object> localKeys = new HashSet<>();
        for (SccStorageBlockEntity storage : storages) {
            Object key = storage.storeKey();
            if (key != null) localKeys.add(key);
        }
        List<SccStorageConnectorBlockEntity> ordered = new ArrayList<>(connectors);
        ordered.sort(Comparator.comparingInt(SccStorageConnectorBlockEntity::extractPriority).reversed()
                .thenComparingLong(connector -> connector.getBlockPos().asLong())
                .thenComparingInt(connector -> connector.sccHostSide() == null
                        ? -1 : connector.sccHostSide().get3DDataValue()));
        Set<Object> seen = new HashSet<>();
        List<SccStorageConnectorBlockEntity> result = new ArrayList<>(ordered.size());
        for (SccStorageConnectorBlockEntity connector : ordered) {
            Object key = connector.storeKey();
            if (key == null) {
                result.add(connector);
            } else if ((connector instanceof SccStorageBlockEntity || !localKeys.contains(key)) && seen.add(key)) {
                result.add(connector);
            }
        }
        return List.copyOf(result);
    }

    private static void addOnce(List<BlockPos> list, BlockPos pos) {
        BlockPos immutable = pos.immutable();
        if (!list.contains(immutable)) list.add(immutable);
    }

    private static long saturatedAdd(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) return Long.MAX_VALUE;
        return left + right;
    }
}
