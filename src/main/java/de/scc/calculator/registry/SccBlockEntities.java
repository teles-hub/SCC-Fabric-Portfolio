package de.scc.calculator.registry;

import de.scc.calculator.network.SccCableBlockEntity;
import de.scc.calculator.network.SccCableBusBlockEntity;
import de.scc.calculator.network.SccStorageConnectorBlockEntity;
import de.scc.calculator.network.SccRedstoneEmitterBlockEntity;
import de.scc.calculator.network.SccRequesterBlockEntity;
import de.scc.calculator.network.SccTerminalBlockEntity;
import de.scc.calculator.network.SccCraftingTerminalBlockEntity;
import de.scc.calculator.network.SccCalculationCrafterBlockEntity;
import de.scc.calculator.network.SccGreatCrafterBlockEntity;
import de.scc.calculator.network.SccStorageBlockEntity;
import de.scc.calculator.network.SccWirelessReceiverBlockEntity;
import de.scc.calculator.network.SccWirelessTransmitterBlockEntity;
import de.scc.calculator.network.SccNetworkAntennaBlockEntity;
import de.scc.calculator.network.StarQuarryBlockEntity;
import de.scc.calculator.network.InterfaceBlockEntity;
import de.scc.calculator.network.MatterLinkBlockEntity;
import de.scc.calculator.network.ToggleBusBlockEntity;
import de.scc.calculator.network.CreativeStorageBlockEntity;
import de.scc.calculator.network.SecurityTerminalBlockEntity;
import de.scc.calculator.network.ConstructorBlockEntity;
import de.scc.calculator.network.DestructorBlockEntity;
import de.scc.calculator.network.ItemCollectorBlockEntity;
import de.scc.calculator.network.EnergizingSocketBlockEntity;
import de.scc.calculator.network.GravityLiftBlockEntity;
import de.scc.calculator.network.JobAcceleratorBlockEntity;
import de.scc.calculator.network.StellarDistributorBlockEntity;
import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** Fabric BlockEntity types for local stores and network conduits. */
public final class SccBlockEntities {
    public static final SccHolder<BlockEntityType<SccStorageBlockEntity>> SCC_STORAGE =
            PlatformRegistry.registerBlockEntity(
                    "scc_storage",
                    SccStorageBlockEntity::new,
                    SccStorageBlocks.allBlocks().toArray(Block[]::new));

    public static final SccHolder<BlockEntityType<StarQuarryBlockEntity>> STAR_QUARRY =
            PlatformRegistry.registerBlockEntity("star_quarry", StarQuarryBlockEntity::new,
                    SccNetworkBlocks.quarryBlocks().stream().map(holder -> (Block) holder.get()).toArray(Block[]::new));

    public static final SccHolder<BlockEntityType<SccCableBusBlockEntity>> SCC_CABLE_BUS =
            PlatformRegistry.registerBlockEntity("scc_cable_bus", SccCableBusBlockEntity::new,
                    SccNetworkBlocks.CABLE_BUS.get());

    public static final SccHolder<BlockEntityType<SccStorageConnectorBlockEntity>> SCC_STORAGE_CONNECTOR =
            PlatformRegistry.registerBlockEntity("scc_storage_connector", SccStorageConnectorBlockEntity::new,
                    SccNetworkBlocks.STORAGE_CONNECTOR.get());

    public static final SccHolder<BlockEntityType<SccRedstoneEmitterBlockEntity>> SCC_REDSTONE_EMITTER =
            PlatformRegistry.registerBlockEntity("scc_redstone_emitter", SccRedstoneEmitterBlockEntity::new,
                    SccNetworkBlocks.REDSTONE_EMITTER.get(), SccNetworkBlocks.WALL_REDSTONE_EMITTER.get());

    public static final SccHolder<BlockEntityType<SccRequesterBlockEntity>> SCC_REQUESTER =
            PlatformRegistry.registerBlockEntity("scc_requester", SccRequesterBlockEntity::new,
                    SccNetworkBlocks.REQUESTER.get());

    public static final SccHolder<BlockEntityType<SccCableBlockEntity>> SCC_CABLE =
            PlatformRegistry.registerBlockEntity(
                    "scc_cable",
                    SccCableBlockEntity::new,
                    SccNetworkBlocks.CABLE.get());

    public static final SccHolder<BlockEntityType<SccTerminalBlockEntity>> SCC_TERMINAL =
            PlatformRegistry.registerBlockEntity(
                    "scc_terminal",
                    SccTerminalBlockEntity::new,
                    SccNetworkBlocks.TERMINAL.get(), SccNetworkBlocks.WALL_TERMINAL.get());

    public static final SccHolder<BlockEntityType<SccCraftingTerminalBlockEntity>> SCC_CRAFTING_TERMINAL =
            PlatformRegistry.registerBlockEntity(
                    "scc_crafting_terminal",
                    SccCraftingTerminalBlockEntity::new,
                    SccNetworkBlocks.CRAFTING_TERMINAL.get(), SccNetworkBlocks.WALL_CRAFTING_TERMINAL.get());

    public static final SccHolder<BlockEntityType<SccCalculationCrafterBlockEntity>> SCC_CALCULATION_CRAFTER =
            PlatformRegistry.registerBlockEntity(
                    "scc_calculation_crafter",
                    SccCalculationCrafterBlockEntity::new,
                    SccNetworkBlocks.crafterBlocks().stream()
                            .map(holder -> (Block) holder.get()).toArray(Block[]::new));

    public static final SccHolder<BlockEntityType<SccGreatCrafterBlockEntity>> GREAT_CRAFTER =
            PlatformRegistry.registerBlockEntity(
                    "great_crafter",
                    SccGreatCrafterBlockEntity::new,
                    SccNetworkBlocks.greatCrafterBlocks().stream()
                            .map(holder -> (Block) holder.get()).toArray(Block[]::new));

    public static final SccHolder<BlockEntityType<InterfaceBlockEntity>> INTERFACE =
            PlatformRegistry.registerBlockEntity("interface", InterfaceBlockEntity::new,
                    SccNetworkBlocks.INTERFACE.get());

    public static final SccHolder<BlockEntityType<MatterLinkBlockEntity>> MATTER_LINK =
            PlatformRegistry.registerBlockEntity("matter_link", MatterLinkBlockEntity::new,
                    SccNetworkBlocks.MATTER_LINK.get());

    public static final SccHolder<BlockEntityType<ToggleBusBlockEntity>> TOGGLE_BUS =
            PlatformRegistry.registerBlockEntity("toggle_bus", ToggleBusBlockEntity::new,
                    SccNetworkBlocks.TOGGLE_BUS.get());

    public static final SccHolder<BlockEntityType<CreativeStorageBlockEntity>> CREATIVE_STORAGE =
            PlatformRegistry.registerBlockEntity("creative_storage", CreativeStorageBlockEntity::new,
                    SccNetworkBlocks.CREATIVE_STORAGE.get());

    public static final SccHolder<BlockEntityType<SecurityTerminalBlockEntity>> SECURITY_TERMINAL =
            PlatformRegistry.registerBlockEntity("security_terminal", SecurityTerminalBlockEntity::new,
                    SccNetworkBlocks.SECURITY_TERMINAL.get());

    public static final SccHolder<BlockEntityType<ConstructorBlockEntity>> SCC_CONSTRUCTOR =
            PlatformRegistry.registerBlockEntity("scc_constructor", ConstructorBlockEntity::new,
                    SccNetworkBlocks.CONSTRUCTOR.get());

    public static final SccHolder<BlockEntityType<DestructorBlockEntity>> SCC_DESTRUCTOR =
            PlatformRegistry.registerBlockEntity("scc_destructor", DestructorBlockEntity::new,
                    SccNetworkBlocks.DESTRUCTOR.get());

    public static final SccHolder<BlockEntityType<ItemCollectorBlockEntity>> SCC_ITEM_COLLECTOR =
            PlatformRegistry.registerBlockEntity("scc_item_collector", ItemCollectorBlockEntity::new,
                    SccNetworkBlocks.ITEM_COLLECTOR.get());

    public static final SccHolder<BlockEntityType<EnergizingSocketBlockEntity>> SCC_ENERGIZING_SOCKET =
            PlatformRegistry.registerBlockEntity("scc_energizing_socket", EnergizingSocketBlockEntity::new,
                    SccNetworkBlocks.ENERGIZING_SOCKET.get());

    public static final SccHolder<BlockEntityType<GravityLiftBlockEntity>> SCC_GRAVITY_LIFT =
            PlatformRegistry.registerBlockEntity("scc_gravity_lift", GravityLiftBlockEntity::new,
                    SccNetworkBlocks.GRAVITY_LIFT.get());

    public static final SccHolder<BlockEntityType<JobAcceleratorBlockEntity>> SCC_JOB_ACCELERATOR =
            PlatformRegistry.registerBlockEntity("scc_job_accelerator", JobAcceleratorBlockEntity::new,
                    SccNetworkBlocks.JOB_ACCELERATOR.get());

    public static final SccHolder<BlockEntityType<StellarDistributorBlockEntity>> STELLAR_DISTRIBUTOR =
            PlatformRegistry.registerBlockEntity("stellar_distributor", StellarDistributorBlockEntity::new,
                    SccNetworkBlocks.distributorBlocks().stream()
                            .map(holder -> (Block) holder.get()).toArray(Block[]::new));

    public static final SccHolder<BlockEntityType<SccWirelessTransmitterBlockEntity>> SCC_WIRELESS_TRANSMITTER =
            PlatformRegistry.registerBlockEntity(
                    "scc_wireless_transmitter",
                    SccWirelessTransmitterBlockEntity::new,
                    SccNetworkBlocks.WIRELESS_TRANSMITTER.get());

    public static final SccHolder<BlockEntityType<SccWirelessReceiverBlockEntity>> SCC_WIRELESS_RECEIVER =
            PlatformRegistry.registerBlockEntity(
                    "scc_wireless_receiver",
                    SccWirelessReceiverBlockEntity::new,
                    SccNetworkBlocks.WIRELESS_RECEIVER.get());

    public static final SccHolder<BlockEntityType<SccNetworkAntennaBlockEntity>> SCC_NETWORK_ANTENNA =
            PlatformRegistry.registerBlockEntity(
                    "scc_network_antenna",
                    SccNetworkAntennaBlockEntity::new,
                    SccNetworkBlocks.NETWORK_ANTENNA.get());

    private SccBlockEntities() { }

    public static void init() { /* triggers static registration */ }
}
