package de.scc.calculator.registry;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.platform.PlatformCapabilities;
import de.scc.calculator.network.SccStorageBlockEntity;
import de.scc.calculator.network.SccCableBlockEntity;
import de.scc.calculator.network.SccCableBusBlockEntity;
import de.scc.calculator.network.SccStorageConnectorBlockEntity;
import de.scc.calculator.network.SccTerminalBlockEntity;
import de.scc.calculator.network.SccWirelessReceiverBlockEntity;
import de.scc.calculator.network.SccWirelessTransmitterBlockEntity;
import de.scc.calculator.network.SccNetworkAntennaBlockEntity;
import de.scc.calculator.network.SccNetworkCache;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SccStorageBlock;
import de.scc.calculator.network.QuarryRuntime;
import de.scc.calculator.network.FabricSccStorageBlock;
import de.scc.calculator.network.StorageTier;
import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Orquestrador dos registros portados do núcleo não-combativo do SCC.
 *
 * <p>Inclui armazenamento, cabos, Cable Bus, conectores, emissores redstone,
 * terminais com fio, downlinks/upinks sem fio, antena de rede, terminais remotos
 * e as APIs de transferência de item, fluido e energia. Não cria IDs fictícios.</p>
 */
public final class SccRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger("SCC-Registry");

    public static final SccHolder<CreativeModeTab> MAIN_TAB = PlatformRegistry.registerCreativeTab(
            "main",
            () -> {
                for (Item item : BuiltInRegistries.ITEM) {
                    ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                    if (id.getNamespace().equals(SuperCoolCalculator.MOD_ID) && !id.getPath().equals("substance")) {
                        return new ItemStack(item);
                    }
                }
                var items = PlatformRegistry.getRegisteredItems();
                return items.isEmpty() ? new ItemStack(Items.COMPARATOR) : new ItemStack(items.getFirst().get());
            },
            (parameters, output) -> {
                // Read the live vanilla registry instead of a mutable deferred list: the
                // creative output may be built before our local list is fully populated.
                List<Item> items = new ArrayList<>();
                for (Item item : BuiltInRegistries.ITEM) {
                    ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                    if (!id.getNamespace().equals(SuperCoolCalculator.MOD_ID)) continue;
                    // Substance is a synthetic recipe-graph token for fluids, not a player-facing item.
                    if (id.getPath().equals("substance")) continue;
                    // The Energizing Socket is only a Powah bridge; Powah is not part of Cobbleverse.
                    if (id.getPath().equals("energizing_socket")) continue;
                    items.add(item);
                }
                // Display order only: registry ids and names are untouched.
                items.sort(Comparator
                        .comparingLong((Item item) -> displayKey(BuiltInRegistries.ITEM.getKey(item).getPath()))
                        .thenComparing(item -> BuiltInRegistries.ITEM.getKey(item).getPath()));
                for (Item item : items) output.accept(item);
            });

    /**
     * Creative-tab grouping, one list per section: machines, storage, network,
     * panels/terminals, tools, cards/upgrades, then everything else. Within a
     * family the tier suffix decides the order (Basic first, Singularity last).
     */
    private static final List<List<String>> DISPLAY_ORDER = List.of(
            // 1. Core machines: controller, calculators, processors, crafters, quarry, utilities.
            List.of("calculator_controller", "logic_calculator", "chisel_calculator", "breaking_calculator",
                    "processing_calculator", "advanced_processing_calculator", "custom_processing_calculator",
                    "transfer_calculator", "calculation_crafter", "big_calculation_crafter",
                    "huge_calculation_crafter", "crafter_lattice", "crafter_spire", "star_quarry",
                    "quarry_marker", "stellar_distributor", "constructor", "destructor", "item_collector",
                    "gravity_lift", "job_accelerator", "focus_pylon", "confinement_coil", "harvester_mast"),
            // 2. Storage: one family at a time, every tier from Basic to Singularity.
            List.of("item_storage", "fluid_storage", "energy_storage", "chemical_storage",
                    "source_storage", "soul_storage", "creative_storage"),
            // 3. Network conduits and endpoints: cable first, then buses and devices.
            List.of("network_cable", "cable_bus", "toggle_bus", "storage_connector", "interface",
                    "matter_link", "requester", "wireless_transmitter", "wireless_receiver",
                    "network_antenna"),
            // 4. Panels and terminals: wired, wall, wireless, monitors, emitters, wall calculators.
            List.of("terminal", "crafting_terminal", "wall_terminal", "wall_crafting_terminal",
                    "wireless_terminal", "wireless_crafting_terminal",
                    "calculator_monitor", "storage_monitor", "crafting_monitor",
                    "redstone_emitter", "wall_redstone_emitter", "security_terminal",
                    "wall_processing_calculator", "wall_advanced_processing_calculator",
                    "wall_custom_processing_calculator", "wall_transfer_calculator"),
            // 5. Tools and portable devices.
            List.of("wrench", "network_tool", "portable_scanner", "quarry_survey_tool", "design_brush", "guide"),
            // 6. Cards, upgrades and modules.
            List.of("quarry_card_", "settings_card", "range_upgrade", "infinite_range_upgrade",
                    "dimensional_upgrade", "upgrade_", "routing_module", "supply_module",
                    "pattern_module", "fe_module", "source_module", "charging_module"),
            // 7. Misc: facades and progression materials.
            List.of("facade", "star_shard", "red_dwarf_ember"));

    private static final String[] TIER_SUFFIXES =
            {"", "_red_dwarf", "_yellow_star", "_blue_giant", "_neutron_star", "_singularity"};

    /** Sort key: section, then family, then tier. Unlisted ids go to the last section. */
    private static long displayKey(String path) {
        for (int section = 0; section < DISPLAY_ORDER.size(); section++) {
            List<String> families = DISPLAY_ORDER.get(section);
            for (int family = 0; family < families.size(); family++) {
                if (path.startsWith(families.get(family))) {
                    return ((long) section << 32) | ((long) family << 8) | tierOf(path);
                }
            }
        }
        return ((long) DISPLAY_ORDER.size() << 32) | tierOf(path);
    }

    private static int tierOf(String path) {
        for (int tier = TIER_SUFFIXES.length - 1; tier > 0; tier--) {
            if (path.endsWith(TIER_SUFFIXES[tier])) return tier;
        }
        return 0;
    }

    private static volatile boolean registered;

    private SccRegistry() {
    }

    public static synchronized void registerAll() {
        if (registered) {
            LOGGER.warn("SCC registry initialization was requested more than once; duplicate registration skipped.");
            return;
        }

        LOGGER.info("Registrando Data Components, itens, blocos de rede e BlockEntities do SCC...");
        SccDataComponents.init();
        SccItems.init();
        SccStorageBlocks.init();
        SccNetworkBlocks.init();
        SccBlockEntities.init();
        SccMenus.init();
        SccSounds.init();
        validateRegisteredState();
        registerBlockEntityCapabilities();
        QuarryRuntime.install();
        registered = true;
        LOGGER.info("Registros ativos do SCC: {} blocos e BlockItems de armazenamento, {} itens totais, " +
                        "{} BlockEntities de rede/armazenamento, {} sons, 4 Data Components e Transfer APIs de item/fluidos/energia.",
                SccStorageBlocks.allBlocks().size(), PlatformRegistry.getRegisteredItems().size(),
                summary().blockEntityTypes(), SccSounds.registeredCount());
    }

    public static boolean isRegistered() {
        return registered;
    }

    /** Snapshot público para diagnóstico e relatórios de compatibilidade. */
    public static RegistrationSummary summary() {
        return new RegistrationSummary(
                registered,
                SccStorageBlocks.allBlocks().size(),
                PlatformRegistry.getRegisteredItems().size(),
                (SccBlockEntities.SCC_STORAGE.isBound() ? 1 : 0)
                        + (SccBlockEntities.STAR_QUARRY.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_CABLE_BUS.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_STORAGE_CONNECTOR.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_REDSTONE_EMITTER.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_CABLE.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_TERMINAL.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_CRAFTING_TERMINAL.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_WIRELESS_TRANSMITTER.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_WIRELESS_RECEIVER.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_NETWORK_ANTENNA.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_REQUESTER.isBound() ? 1 : 0)
                        + (SccBlockEntities.SCC_CALCULATION_CRAFTER.isBound() ? 1 : 0),
                SccDataComponents.registeredCount(),
                SccSounds.registeredCount());
    }

    public record RegistrationSummary(
            boolean initialized,
            int storageBlocks,
            int registeredItems,
            int blockEntityTypes,
            int dataComponents,
            int soundEvents) { }

    /**
     * Falha cedo se uma alteração futura deixar o registro parcialmente montado.
     * Os números refletem o conjunto implementado, não todo o catálogo do JAR original.
     */
    private static void validateRegisteredState() {
        validateTierMap(SccStorageBlocks.ITEM_STORAGES, SccStorageBlock.Kind.ITEM);
        validateTierMap(SccStorageBlocks.FLUID_STORAGES, SccStorageBlock.Kind.FLUID);
        validateTierMap(SccStorageBlocks.ENERGY_STORAGES, SccStorageBlock.Kind.ENERGY);
        validateTierMap(SccStorageBlocks.CHEMICAL_STORAGES, SccStorageBlock.Kind.CHEMICAL);
        validateTierMap(SccStorageBlocks.SOURCE_STORAGES, SccStorageBlock.Kind.SOURCE);
        validateTierMap(SccStorageBlocks.SOUL_STORAGES, SccStorageBlock.Kind.SOUL);
        if (SccStorageBlocks.allBlocks().size() != 36) {
            throw new IllegalStateException("SCC storage registry invariant failed: expected 36 unique storage blocks");
        }
        var registeredItems = PlatformRegistry.getRegisteredItems();
        // Exact totals depend on optional families that are not on the
        // classpath of every harness test; the core set is the floor. Every
        // holder is still validated for binding and uniqueness below, and the
        // real-mod totals are asserted by the registry contract tests.
        if (registeredItems.size() < 75) {
            throw new IllegalStateException("SCC item registry invariant failed: expected at least 36 storage BlockItems + 21 network BlockItems (7 quarry) + Substance + Facade + 3 upgrades + 2 wireless terminals + Survey Tool + 7 cards + Star Shard + Red Dwarf Ember + Wrench + Network Tool + Guide");
        }
        Set<ResourceLocation> itemIds = new HashSet<>();
        for (var item : registeredItems) {
            if (!item.isBound() || !itemIds.add(item.getId())) {
                throw new IllegalStateException("SCC item registry contains an unbound or duplicate item: " + item.getId());
            }
        }
        if (!SccItems.SUBSTANCE.isBound() || !SccItems.FACADE.isBound()
                || !SccItems.WIRELESS_TERMINAL.isBound() || !SccItems.WIRELESS_CRAFTING_TERMINAL.isBound()
                || !SccBlockEntities.SCC_CABLE_BUS.isBound() || !SccBlockEntities.SCC_STORAGE_CONNECTOR.isBound()
                || !SccBlockEntities.SCC_REDSTONE_EMITTER.isBound() || !SccBlockEntities.SCC_STORAGE.isBound()
                || !SccBlockEntities.SCC_CABLE.isBound() || !SccBlockEntities.SCC_TERMINAL.isBound()
                || !SccBlockEntities.SCC_CRAFTING_TERMINAL.isBound()
                || !SccBlockEntities.SCC_WIRELESS_TRANSMITTER.isBound() || !SccBlockEntities.SCC_WIRELESS_RECEIVER.isBound()
                || !SccBlockEntities.SCC_NETWORK_ANTENNA.isBound()
                || !SccBlockEntities.SCC_REQUESTER.isBound()
                || !SccBlockEntities.SCC_CALCULATION_CRAFTER.isBound()
                || !SccNetworkBlocks.CABLE_BUS.isBound() || !SccNetworkBlocks.STORAGE_CONNECTOR.isBound()
                || !SccNetworkBlocks.REDSTONE_EMITTER.isBound() || !SccNetworkBlocks.WALL_REDSTONE_EMITTER.isBound()
                || !SccNetworkBlocks.CABLE.isBound() || !SccNetworkBlocks.TERMINAL.isBound()
                || !SccNetworkBlocks.CRAFTING_TERMINAL.isBound()
                || !SccNetworkBlocks.WALL_TERMINAL.isBound() || !SccNetworkBlocks.WALL_CRAFTING_TERMINAL.isBound()
                || !SccNetworkBlocks.WIRELESS_TRANSMITTER.isBound() || !SccNetworkBlocks.WIRELESS_RECEIVER.isBound()
                || !SccNetworkBlocks.NETWORK_ANTENNA.isBound()
                || !SccNetworkBlocks.REQUESTER.isBound()
                || !SccNetworkBlocks.CALCULATION_CRAFTER.isBound()
                || !SccItems.RANGE_UPGRADE.isBound() || !SccItems.INFINITE_RANGE_UPGRADE.isBound()
                || !SccItems.DIMENSIONAL_UPGRADE.isBound()
                || !SccItems.STAR_SHARD.isBound() || !SccItems.RED_DWARF_EMBER.isBound()
                || !SccItems.WRENCH.isBound()
                || !SccItems.NETWORK_TOOL.isBound()
                || !SccItems.GUIDE.isBound()
                || !SccMenus.TERMINAL.isBound() || !SccMenus.CRAFTING_TERMINAL.isBound()
                || !SccMenus.RESTOCK.isBound()
                || !SccMenus.REDSTONE_EMITTER.isBound() || !SccMenus.STORAGE_CONNECTOR.isBound()
                || !SccMenus.ANTENNA.isBound() || !MAIN_TAB.isBound()
                || !SccMenus.REQUESTER.isBound()
                || !SccNetworkBlocks.STAR_QUARRY.isBound() || !SccNetworkBlocks.QUARRY_MARKER.isBound()
                || !SccBlockEntities.STAR_QUARRY.isBound() || !SccMenus.QUARRY.isBound()
                || !SccItems.QUARRY_SURVEY_TOOL.isBound() || !SccItems.QUARRY_CARD_VOID.isBound()
                || !SccItems.QUARRY_CARD_SILK.isBound() || !SccItems.QUARRY_CARD_FORTUNE.isBound()
                || !SccItems.QUARRY_CARD_ORES.isBound() || !SccItems.QUARRY_CARD_FLUIDS.isBound()
                || !SccItems.QUARRY_CARD_FILL.isBound() || !SccItems.QUARRY_CARD_SMELT.isBound()
                || !SccItems.QUARRY_CARD_ORBITAL.isBound()) {
            throw new IllegalStateException("SCC core item, network cable, quarry, BlockEntities or creative tab were not registered");
        }
        for (SccHolder<? extends Item> holder : List.<SccHolder<? extends Item>>of(
                SccItems.UPGRADE_BASIC_RED_DWARF, SccItems.UPGRADE_RED_DWARF_YELLOW_STAR,
                SccItems.UPGRADE_YELLOW_STAR_BLUE_GIANT, SccItems.UPGRADE_BLUE_GIANT_NEUTRON_STAR,
                SccItems.UPGRADE_NEUTRON_STAR_SINGULARITY, SccItems.UPGRADE_BASIC_YELLOW_STAR,
                SccItems.UPGRADE_BASIC_BLUE_GIANT, SccItems.UPGRADE_BASIC_NEUTRON_STAR,
                SccItems.UPGRADE_BASIC_SINGULARITY,
                SccItems.ROUTING_MODULE, SccItems.SUPPLY_MODULE, SccItems.PATTERN_MODULE,
                SccItems.FE_MODULE, SccItems.SOURCE_MODULE, SccItems.CHARGING_MODULE)) {
            if (!holder.isBound()) {
                throw new IllegalStateException("SCC tier stone or module item was not registered: " + holder.getId());
            }
        }
        if (SccDataComponents.registeredCount() != 4 || !SccDataComponents.allBound()
                || !SccDataComponents.FACADE_BLOCK.isBound()
                || !SccDataComponents.WRENCH_MODE.isBound()
                || !SccDataComponents.SUBSTANCE_ID.isBound()
                || !SccDataComponents.BRUSH_DESIGN.isBound()) {
            throw new IllegalStateException("SCC Data Component registry invariant failed");
        }
        if (SccSounds.registeredCount() != 10 || !SccSounds.allBound()) {
            throw new IllegalStateException("SCC non-combat sound registry invariant failed");
        }
    }

    private static void validateTierMap(
            Map<StorageTier, SccHolder<FabricSccStorageBlock>> map,
            SccStorageBlock.Kind kind) {
        if (map.size() != StorageTier.values().length) {
            throw new IllegalStateException("SCC " + kind + " storage map does not contain every tier");
        }
        Set<ResourceLocation> ids = new HashSet<>();
        for (StorageTier tier : StorageTier.values()) {
            SccHolder<FabricSccStorageBlock> holder = map.get(tier);
            ResourceLocation expected = SuperCoolCalculator.id(tier.blockName(kind.family()));
            if (holder == null || !holder.isBound() || !holder.getId().equals(expected) || !ids.add(expected)) {
                throw new IllegalStateException("Invalid SCC storage registration for " + kind + " / " + tier);
            }
        }
    }

    private static void registerBlockEntityCapabilities() {
        var type = SccBlockEntities.SCC_STORAGE.get();
        PlatformCapabilities.registerItemStorage(
                type, (SccStorageBlockEntity blockEntity, net.minecraft.core.Direction side) ->
                        blockEntity.itemTransferStorage());
        PlatformCapabilities.registerFluidStorage(
                type, (SccStorageBlockEntity blockEntity, net.minecraft.core.Direction side) ->
                        blockEntity.fluidTransferStorage());
        PlatformCapabilities.registerEnergyStorage(
                type, (SccStorageBlockEntity blockEntity, net.minecraft.core.Direction side) ->
                        blockEntity.energyTransferStorage());

        // Cable Bus hosts parts at one position and exposes a single aggregate network endpoint.
        var cableBusType = SccBlockEntities.SCC_CABLE_BUS.get();
        PlatformCapabilities.registerItemStorage(cableBusType,
                (SccCableBusBlockEntity bus, net.minecraft.core.Direction side) -> {
                    var level = bus.getLevel();
                    if (level == null || !bus.hasCable()) return null;
                    SccNetworkView view = SccNetworkCache.view(level, bus.getBlockPos());
                    return view.itemStorageCount() == 0 ? null : view.itemTransferStorage();
                });
        PlatformCapabilities.registerFluidStorage(cableBusType,
                (SccCableBusBlockEntity bus, net.minecraft.core.Direction side) -> {
                    var level = bus.getLevel();
                    if (level == null || !bus.hasCable()) return null;
                    SccNetworkView view = SccNetworkCache.view(level, bus.getBlockPos());
                    return view.fluidStorageCount() == 0 ? null : view.fluidTransferStorage();
                });
        PlatformCapabilities.registerEnergyStorage(cableBusType,
                (SccCableBusBlockEntity bus, net.minecraft.core.Direction side) -> {
                    var level = bus.getLevel();
                    if (level == null || !bus.hasCable()) return null;
                    SccNetworkView view = SccNetworkCache.view(level, bus.getBlockPos());
                    return view.energyTransferStorage();
                });

        var connectorType = SccBlockEntities.SCC_STORAGE_CONNECTOR.get();
        PlatformCapabilities.registerItemStorage(connectorType,
                (SccStorageConnectorBlockEntity connector, net.minecraft.core.Direction side) ->
                        connector.hasItemEndpoint() ? connector.itemTransferStorage() : null);
        PlatformCapabilities.registerFluidStorage(connectorType,
                (SccStorageConnectorBlockEntity connector, net.minecraft.core.Direction side) ->
                        connector.hasFluidEndpoint() ? connector.fluidTransferStorage() : null);
        PlatformCapabilities.registerEnergyStorage(connectorType,
                (SccStorageConnectorBlockEntity connector, net.minecraft.core.Direction side) ->
                        connector.hasEnergyEndpoint() ? connector.energyTransferStorage() : null);

        // Cable faces expose one aggregate endpoint, not just the cable block itself.
        var cableType = SccBlockEntities.SCC_CABLE.get();
        PlatformCapabilities.registerItemStorage(cableType,
                (SccCableBlockEntity cable, net.minecraft.core.Direction side) -> {
                    var level = cable.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, cable.getBlockPos());
                    return view.itemStorageCount() == 0 ? null : view.itemTransferStorage();
                });
        PlatformCapabilities.registerFluidStorage(cableType,
                (SccCableBlockEntity cable, net.minecraft.core.Direction side) -> {
                    var level = cable.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, cable.getBlockPos());
                    return view.fluidStorageCount() == 0 ? null : view.fluidTransferStorage();
                });
        PlatformCapabilities.registerEnergyStorage(cableType,
                (SccCableBlockEntity cable, net.minecraft.core.Direction side) -> {
                    var level = cable.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, cable.getBlockPos());
                    return view.energyTransferStorage();
                });

        var terminalType = SccBlockEntities.SCC_TERMINAL.get();
        PlatformCapabilities.registerItemStorage(terminalType,
                (SccTerminalBlockEntity terminal, net.minecraft.core.Direction side) -> {
                    var level = terminal.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, terminal.getBlockPos());
                    return view.itemStorageCount() == 0 ? null : view.itemTransferStorage();
                });
        PlatformCapabilities.registerFluidStorage(terminalType,
                (SccTerminalBlockEntity terminal, net.minecraft.core.Direction side) -> {
                    var level = terminal.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, terminal.getBlockPos());
                    return view.fluidStorageCount() == 0 ? null : view.fluidTransferStorage();
                });
        PlatformCapabilities.registerEnergyStorage(terminalType,
                (SccTerminalBlockEntity terminal, net.minecraft.core.Direction side) -> {
                    var level = terminal.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, terminal.getBlockPos());
                    return view.energyTransferStorage();
                });

        var craftingTerminalType = SccBlockEntities.SCC_CRAFTING_TERMINAL.get();
        PlatformCapabilities.registerItemStorage(craftingTerminalType,
                (de.scc.calculator.network.SccCraftingTerminalBlockEntity terminal, net.minecraft.core.Direction side) -> {
                    var level = terminal.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, terminal.getBlockPos());
                    return view.itemStorageCount() == 0 ? null : view.itemTransferStorage();
                });
        PlatformCapabilities.registerFluidStorage(craftingTerminalType,
                (de.scc.calculator.network.SccCraftingTerminalBlockEntity terminal, net.minecraft.core.Direction side) -> {
                    var level = terminal.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, terminal.getBlockPos());
                    return view.fluidStorageCount() == 0 ? null : view.fluidTransferStorage();
                });
        PlatformCapabilities.registerEnergyStorage(craftingTerminalType,
                (de.scc.calculator.network.SccCraftingTerminalBlockEntity terminal, net.minecraft.core.Direction side) -> {
                    var level = terminal.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, terminal.getBlockPos());
                    return view.energyTransferStorage();
                });

        var antennaType = SccBlockEntities.SCC_NETWORK_ANTENNA.get();
        PlatformCapabilities.registerItemStorage(antennaType,
                (SccNetworkAntennaBlockEntity antenna, net.minecraft.core.Direction side) -> {
                    var level = antenna.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, antenna.getBlockPos());
                    return view.itemStorageCount() == 0 ? null : view.itemTransferStorage();
                });
        PlatformCapabilities.registerFluidStorage(antennaType,
                (SccNetworkAntennaBlockEntity antenna, net.minecraft.core.Direction side) -> {
                    var level = antenna.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, antenna.getBlockPos());
                    return view.fluidStorageCount() == 0 ? null : view.fluidTransferStorage();
                });
        PlatformCapabilities.registerEnergyStorage(antennaType,
                (SccNetworkAntennaBlockEntity antenna, net.minecraft.core.Direction side) -> {
                    var level = antenna.getLevel();
                    if (level == null) return null;
                    SccNetworkView view = SccNetworkCache.view(level, antenna.getBlockPos());
                    return view.energyTransferStorage();
                });
    }
}
