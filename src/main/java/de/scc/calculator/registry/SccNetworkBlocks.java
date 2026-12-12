package de.scc.calculator.registry;

import de.scc.calculator.network.SccCableBlock;
import de.scc.calculator.network.SccCableBusBlock;
import de.scc.calculator.network.SccCalculationCrafterBlock;
import de.scc.calculator.network.SccStorageConnectorBlock;
import de.scc.calculator.network.SccRedstoneEmitterBlock;
import de.scc.calculator.network.SccRequesterBlock;
import de.scc.calculator.network.SccWallRedstoneEmitterBlock;
import de.scc.calculator.network.SccTerminalBlock;
import de.scc.calculator.network.SccCraftingTerminalBlock;
import de.scc.calculator.network.SccWallTerminalBlock;
import de.scc.calculator.network.SccWallCraftingTerminalBlock;
import de.scc.calculator.network.SccWirelessReceiverBlock;
import de.scc.calculator.network.SccWirelessTransmitterBlock;
import de.scc.calculator.network.SccNetworkAntennaBlock;
import de.scc.calculator.network.StellarDistributorBlock;
import de.scc.calculator.network.DistributorScan;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.QuarryMarkerBlock;
import de.scc.calculator.network.StarQuarryBlock;
import de.scc.calculator.network.InterfaceBlock;
import de.scc.calculator.network.MatterLinkBlock;
import de.scc.calculator.network.ToggleBusBlock;
import de.scc.calculator.network.CreativeStorageBlock;
import de.scc.calculator.network.SecurityTerminalBlock;
import de.scc.calculator.network.ConstructorBlock;
import de.scc.calculator.network.DestructorBlock;
import de.scc.calculator.network.ItemCollectorBlock;
import de.scc.calculator.network.EnergizingSocketBlock;
import de.scc.calculator.network.GravityLiftBlock;
import de.scc.calculator.network.JobAcceleratorBlock;
import de.scc.calculator.network.FocusPylonBlock;
import de.scc.calculator.network.ConfinementCoilBlock;
import de.scc.calculator.network.HarvesterMastBlock;
import de.scc.calculator.network.SccGreatCrafterBlock;
import de.scc.calculator.network.SccMultiblockDeckBlock;
import de.scc.calculator.network.SccMultiblockPillarBlock;
import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

import java.util.List;

/** Registry for the non-combat network conduit block. */
public final class SccNetworkBlocks {
    public static final SccHolder<SccCableBusBlock> CABLE_BUS = PlatformRegistry.registerBlockWithItem(
            "cable_bus", () -> new SccCableBusBlock(SccCableBusBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SccStorageConnectorBlock> STORAGE_CONNECTOR = PlatformRegistry.registerBlockWithItem(
            "storage_connector", () -> new SccStorageConnectorBlock(SccStorageConnectorBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SccRedstoneEmitterBlock> REDSTONE_EMITTER = PlatformRegistry.registerBlockWithItem(
            "redstone_emitter", () -> new SccRedstoneEmitterBlock(SccRedstoneEmitterBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SccWallRedstoneEmitterBlock> WALL_REDSTONE_EMITTER = PlatformRegistry.registerBlockWithItem(
            "wall_redstone_emitter", () -> new SccWallRedstoneEmitterBlock(SccRedstoneEmitterBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SccRequesterBlock> REQUESTER = PlatformRegistry.registerBlockWithItem(
            "requester", () -> new SccRequesterBlock(SccRequesterBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SccCalculationCrafterBlock> CALCULATION_CRAFTER =
            crafter("calculation_crafter", SccTier.BASIC);
    public static final SccHolder<SccCalculationCrafterBlock> CALCULATION_CRAFTER_RED_DWARF =
            crafter("calculation_crafter_red_dwarf", SccTier.RED_DWARF);
    public static final SccHolder<SccCalculationCrafterBlock> CALCULATION_CRAFTER_YELLOW_STAR =
            crafter("calculation_crafter_yellow_star", SccTier.YELLOW_STAR);
    public static final SccHolder<SccCalculationCrafterBlock> CALCULATION_CRAFTER_BLUE_GIANT =
            crafter("calculation_crafter_blue_giant", SccTier.BLUE_GIANT);
    public static final SccHolder<SccCalculationCrafterBlock> CALCULATION_CRAFTER_NEUTRON_STAR =
            crafter("calculation_crafter_neutron_star", SccTier.NEUTRON_STAR);
    public static final SccHolder<SccCalculationCrafterBlock> CALCULATION_CRAFTER_SINGULARITY =
            crafter("calculation_crafter_singularity", SccTier.SINGULARITY);

    public static final SccHolder<SccMultiblockDeckBlock> CRAFTER_LATTICE =
            PlatformRegistry.registerBlockWithItem("crafter_lattice",
                    () -> new SccMultiblockDeckBlock(SccMultiblockDeckBlock.deviceProperties()),
                    new Item.Properties());
    public static final SccHolder<SccMultiblockPillarBlock> CRAFTER_SPIRE =
            PlatformRegistry.registerBlockWithItem("crafter_spire",
                    () -> new SccMultiblockPillarBlock(SccMultiblockPillarBlock.deviceProperties()),
                    new Item.Properties());

    public static final SccHolder<SccGreatCrafterBlock> BIG_CALCULATION_CRAFTER =
            greatCrafter("big_calculation_crafter", SccTier.BASIC, 3);
    public static final SccHolder<SccGreatCrafterBlock> BIG_CALCULATION_CRAFTER_RED_DWARF =
            greatCrafter("big_calculation_crafter_red_dwarf", SccTier.RED_DWARF, 3);
    public static final SccHolder<SccGreatCrafterBlock> BIG_CALCULATION_CRAFTER_YELLOW_STAR =
            greatCrafter("big_calculation_crafter_yellow_star", SccTier.YELLOW_STAR, 3);
    public static final SccHolder<SccGreatCrafterBlock> BIG_CALCULATION_CRAFTER_BLUE_GIANT =
            greatCrafter("big_calculation_crafter_blue_giant", SccTier.BLUE_GIANT, 3);
    public static final SccHolder<SccGreatCrafterBlock> BIG_CALCULATION_CRAFTER_NEUTRON_STAR =
            greatCrafter("big_calculation_crafter_neutron_star", SccTier.NEUTRON_STAR, 3);
    public static final SccHolder<SccGreatCrafterBlock> BIG_CALCULATION_CRAFTER_SINGULARITY =
            greatCrafter("big_calculation_crafter_singularity", SccTier.SINGULARITY, 3);

    public static final SccHolder<SccGreatCrafterBlock> HUGE_CALCULATION_CRAFTER =
            greatCrafter("huge_calculation_crafter", SccTier.BASIC, 5);
    public static final SccHolder<SccGreatCrafterBlock> HUGE_CALCULATION_CRAFTER_RED_DWARF =
            greatCrafter("huge_calculation_crafter_red_dwarf", SccTier.RED_DWARF, 5);
    public static final SccHolder<SccGreatCrafterBlock> HUGE_CALCULATION_CRAFTER_YELLOW_STAR =
            greatCrafter("huge_calculation_crafter_yellow_star", SccTier.YELLOW_STAR, 5);
    public static final SccHolder<SccGreatCrafterBlock> HUGE_CALCULATION_CRAFTER_BLUE_GIANT =
            greatCrafter("huge_calculation_crafter_blue_giant", SccTier.BLUE_GIANT, 5);
    public static final SccHolder<SccGreatCrafterBlock> HUGE_CALCULATION_CRAFTER_NEUTRON_STAR =
            greatCrafter("huge_calculation_crafter_neutron_star", SccTier.NEUTRON_STAR, 5);
    public static final SccHolder<SccGreatCrafterBlock> HUGE_CALCULATION_CRAFTER_SINGULARITY =
            greatCrafter("huge_calculation_crafter_singularity", SccTier.SINGULARITY, 5);

    public static final SccHolder<InterfaceBlock> INTERFACE = PlatformRegistry.registerBlockWithItem(
            "interface", () -> new InterfaceBlock(InterfaceBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<MatterLinkBlock> MATTER_LINK = PlatformRegistry.registerBlockWithItem(
            "matter_link", () -> new MatterLinkBlock(MatterLinkBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<ToggleBusBlock> TOGGLE_BUS = PlatformRegistry.registerBlockWithItem(
            "toggle_bus", () -> new ToggleBusBlock(ToggleBusBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<CreativeStorageBlock> CREATIVE_STORAGE = PlatformRegistry.registerBlockWithItem(
            "creative_storage", () -> new CreativeStorageBlock(CreativeStorageBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SecurityTerminalBlock> SECURITY_TERMINAL = PlatformRegistry.registerBlockWithItem(
            "security_terminal", () -> new SecurityTerminalBlock(SecurityTerminalBlock.deviceProperties()), new Item.Properties());

    public static final SccHolder<ConstructorBlock> CONSTRUCTOR = PlatformRegistry.registerBlockWithItem(
            "constructor", () -> new ConstructorBlock(ConstructorBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<DestructorBlock> DESTRUCTOR = PlatformRegistry.registerBlockWithItem(
            "destructor", () -> new DestructorBlock(DestructorBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<ItemCollectorBlock> ITEM_COLLECTOR = PlatformRegistry.registerBlockWithItem(
            "item_collector", () -> new ItemCollectorBlock(ItemCollectorBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<EnergizingSocketBlock> ENERGIZING_SOCKET = PlatformRegistry.registerBlockWithItem(
            "energizing_socket", () -> new EnergizingSocketBlock(EnergizingSocketBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<GravityLiftBlock> GRAVITY_LIFT = PlatformRegistry.registerBlockWithItem(
            "gravity_lift", () -> new GravityLiftBlock(GravityLiftBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<JobAcceleratorBlock> JOB_ACCELERATOR = PlatformRegistry.registerBlockWithItem(
            "job_accelerator", () -> new JobAcceleratorBlock(JobAcceleratorBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<FocusPylonBlock> FOCUS_PYLON = PlatformRegistry.registerBlockWithItem(
            "focus_pylon", () -> new FocusPylonBlock(FocusPylonBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<ConfinementCoilBlock> CONFINEMENT_COIL = PlatformRegistry.registerBlockWithItem(
            "confinement_coil", () -> new ConfinementCoilBlock(ConfinementCoilBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<HarvesterMastBlock> HARVESTER_MAST = PlatformRegistry.registerBlockWithItem(
            "harvester_mast", () -> new HarvesterMastBlock(HarvesterMastBlock.deviceProperties()), new Item.Properties());

    public static final SccHolder<SccCableBlock> CABLE = PlatformRegistry.registerBlockWithItem(
            "network_cable", () -> new SccCableBlock(SccCableBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SccTerminalBlock> TERMINAL = PlatformRegistry.registerBlockWithItem(
            "terminal", () -> new SccTerminalBlock(SccTerminalBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SccCraftingTerminalBlock> CRAFTING_TERMINAL = PlatformRegistry.registerBlockWithItem(
            "crafting_terminal", () -> new SccCraftingTerminalBlock(SccCraftingTerminalBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SccWallTerminalBlock> WALL_TERMINAL = PlatformRegistry.registerBlockWithItem(
            "wall_terminal", () -> new SccWallTerminalBlock(SccWallTerminalBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SccWallCraftingTerminalBlock> WALL_CRAFTING_TERMINAL = PlatformRegistry.registerBlockWithItem(
            "wall_crafting_terminal", () -> new SccWallCraftingTerminalBlock(SccWallCraftingTerminalBlock.deviceProperties()), new Item.Properties());

    public static final SccHolder<SccWirelessTransmitterBlock> WIRELESS_TRANSMITTER = PlatformRegistry.registerBlockWithItem(
            "wireless_transmitter", () -> new SccWirelessTransmitterBlock(SccWirelessTransmitterBlock.deviceProperties()), new Item.Properties());
    public static final SccHolder<SccWirelessReceiverBlock> WIRELESS_RECEIVER = PlatformRegistry.registerBlockWithItem(
            "wireless_receiver", () -> new SccWirelessReceiverBlock(SccWirelessReceiverBlock.deviceProperties()), new Item.Properties());

    public static final SccHolder<SccNetworkAntennaBlock> NETWORK_ANTENNA = PlatformRegistry.registerBlockWithItem(
            "network_antenna", () -> new SccNetworkAntennaBlock(SccNetworkAntennaBlock.deviceProperties()), new Item.Properties());

    public static final SccHolder<StellarDistributorBlock> STELLAR_DISTRIBUTOR =
            distributor("stellar_distributor");
    public static final SccHolder<StellarDistributorBlock> STELLAR_DISTRIBUTOR_RED_DWARF =
            distributor("stellar_distributor_red_dwarf");
    public static final SccHolder<StellarDistributorBlock> STELLAR_DISTRIBUTOR_YELLOW_STAR =
            distributor("stellar_distributor_yellow_star");
    public static final SccHolder<StellarDistributorBlock> STELLAR_DISTRIBUTOR_BLUE_GIANT =
            distributor("stellar_distributor_blue_giant");
    public static final SccHolder<StellarDistributorBlock> STELLAR_DISTRIBUTOR_NEUTRON_STAR =
            distributor("stellar_distributor_neutron_star");
    public static final SccHolder<StellarDistributorBlock> STELLAR_DISTRIBUTOR_SINGULARITY =
            distributor("stellar_distributor_singularity");

    public static final SccHolder<StarQuarryBlock> STAR_QUARRY = quarry("star_quarry", SccTier.BASIC);
    public static final SccHolder<StarQuarryBlock> STAR_QUARRY_RED_DWARF = quarry("star_quarry_red_dwarf", SccTier.RED_DWARF);
    public static final SccHolder<StarQuarryBlock> STAR_QUARRY_YELLOW_STAR = quarry("star_quarry_yellow_star", SccTier.YELLOW_STAR);
    public static final SccHolder<StarQuarryBlock> STAR_QUARRY_BLUE_GIANT = quarry("star_quarry_blue_giant", SccTier.BLUE_GIANT);
    public static final SccHolder<StarQuarryBlock> STAR_QUARRY_NEUTRON_STAR = quarry("star_quarry_neutron_star", SccTier.NEUTRON_STAR);
    public static final SccHolder<StarQuarryBlock> STAR_QUARRY_SINGULARITY = quarry("star_quarry_singularity", SccTier.SINGULARITY);
    public static final SccHolder<QuarryMarkerBlock> QUARRY_MARKER = PlatformRegistry.registerBlockWithItem(
            "quarry_marker", () -> new QuarryMarkerBlock(QuarryMarkerBlock.markerProperties()), new Item.Properties());

    private static SccHolder<SccCalculationCrafterBlock> crafter(String name, SccTier tier) {
        return PlatformRegistry.registerBlockWithItem(name,
                () -> new SccCalculationCrafterBlock(SccCalculationCrafterBlock.deviceProperties(), tier),
                new Item.Properties());
    }

    public static List<SccHolder<SccCalculationCrafterBlock>> crafterBlocks() {
        return List.of(CALCULATION_CRAFTER, CALCULATION_CRAFTER_RED_DWARF,
                CALCULATION_CRAFTER_YELLOW_STAR, CALCULATION_CRAFTER_BLUE_GIANT,
                CALCULATION_CRAFTER_NEUTRON_STAR, CALCULATION_CRAFTER_SINGULARITY);
    }

    private static SccHolder<SccGreatCrafterBlock> greatCrafter(String name, SccTier tier, int size) {
        int light = size == 5 ? 9 : 7;
        return PlatformRegistry.registerBlockWithItem(name,
                () -> new SccGreatCrafterBlock(SccGreatCrafterBlock.deviceProperties(light), tier, size),
                new Item.Properties());
    }

    public static List<SccHolder<SccGreatCrafterBlock>> greatCrafterBlocks() {
        return List.of(BIG_CALCULATION_CRAFTER, BIG_CALCULATION_CRAFTER_RED_DWARF,
                BIG_CALCULATION_CRAFTER_YELLOW_STAR, BIG_CALCULATION_CRAFTER_BLUE_GIANT,
                BIG_CALCULATION_CRAFTER_NEUTRON_STAR, BIG_CALCULATION_CRAFTER_SINGULARITY,
                HUGE_CALCULATION_CRAFTER, HUGE_CALCULATION_CRAFTER_RED_DWARF,
                HUGE_CALCULATION_CRAFTER_YELLOW_STAR, HUGE_CALCULATION_CRAFTER_BLUE_GIANT,
                HUGE_CALCULATION_CRAFTER_NEUTRON_STAR, HUGE_CALCULATION_CRAFTER_SINGULARITY);
    }

    private static SccHolder<StarQuarryBlock> quarry(String name, SccTier tier) {
        return PlatformRegistry.registerBlockWithItem(name,
                () -> new StarQuarryBlock(StarQuarryBlock.deviceProperties(), tier), new Item.Properties());
    }

    private static SccHolder<StellarDistributorBlock> distributor(String name) {
        return PlatformRegistry.registerBlockWithItem(name,
                () -> new StellarDistributorBlock(StellarDistributorBlock.deviceProperties()), new Item.Properties());
    }

    public static List<SccHolder<StellarDistributorBlock>> distributorBlocks() {
        return List.of(STELLAR_DISTRIBUTOR, STELLAR_DISTRIBUTOR_RED_DWARF, STELLAR_DISTRIBUTOR_YELLOW_STAR,
                STELLAR_DISTRIBUTOR_BLUE_GIANT, STELLAR_DISTRIBUTOR_NEUTRON_STAR, STELLAR_DISTRIBUTOR_SINGULARITY);
    }

    public static List<SccHolder<StarQuarryBlock>> quarryBlocks() {
        return List.of(STAR_QUARRY, STAR_QUARRY_RED_DWARF, STAR_QUARRY_YELLOW_STAR,
                STAR_QUARRY_BLUE_GIANT, STAR_QUARRY_NEUTRON_STAR, STAR_QUARRY_SINGULARITY);
    }

    public static SccTier tierOf(Block block) {
        for (SccHolder<StarQuarryBlock> holder : quarryBlocks()) {
            if (holder.isBound() && holder.get() == block) return holder.get().tier();
        }
        return SccTier.BASIC;
    }

    private SccNetworkBlocks() { }

    public static void init() {
        // The distributor scan needs chunk lifecycle events; registry init is the
        // earliest common hook that runs once before any world is loaded.
        DistributorScan.install();
    }
}
