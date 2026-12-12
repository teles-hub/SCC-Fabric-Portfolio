package de.scc.calculator.compat.jade;

import de.scc.calculator.network.BreakingCalculatorBlock;
import de.scc.calculator.network.BreakingCalculatorBlockEntity;
import de.scc.calculator.network.CalculatorControllerBlock;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.CalculatorMonitorBlock;
import de.scc.calculator.network.CalculatorMonitorBlockEntity;
import de.scc.calculator.network.ConstructorBlock;
import de.scc.calculator.network.ConstructorBlockEntity;
import de.scc.calculator.network.CraftingMonitorBlock;
import de.scc.calculator.network.CraftingMonitorBlockEntity;
import de.scc.calculator.network.DestructorBlock;
import de.scc.calculator.network.DestructorBlockEntity;
import de.scc.calculator.network.EnergizingSocketBlock;
import de.scc.calculator.network.EnergizingSocketBlockEntity;
import de.scc.calculator.network.FabricSccStorageBlock;
import de.scc.calculator.network.GravityLiftBlock;
import de.scc.calculator.network.GravityLiftBlockEntity;
import de.scc.calculator.network.InterfaceBlock;
import de.scc.calculator.network.InterfaceBlockEntity;
import de.scc.calculator.network.ItemCollectorBlock;
import de.scc.calculator.network.ItemCollectorBlockEntity;
import de.scc.calculator.network.JobAcceleratorBlock;
import de.scc.calculator.network.JobAcceleratorBlockEntity;
import de.scc.calculator.network.LogicCalculatorBlock;
import de.scc.calculator.network.LogicCalculatorBlockEntity;
import de.scc.calculator.network.ProcessingCalculatorBlock;
import de.scc.calculator.network.ProcessingCalculatorBlockEntity;
import de.scc.calculator.network.SccCableBlock;
import de.scc.calculator.network.SccCableBlockEntity;
import de.scc.calculator.network.SccCableBusBlock;
import de.scc.calculator.network.SccCableBusBlockEntity;
import de.scc.calculator.network.SccCalculationCrafterBlock;
import de.scc.calculator.network.SccCalculationCrafterBlockEntity;
import de.scc.calculator.network.SccCraftingTerminalBlock;
import de.scc.calculator.network.SccNetworkAntennaBlock;
import de.scc.calculator.network.SccNetworkAntennaBlockEntity;
import de.scc.calculator.network.SccRedstoneEmitterBlock;
import de.scc.calculator.network.SccRedstoneEmitterBlockEntity;
import de.scc.calculator.network.SccRequesterBlock;
import de.scc.calculator.network.SccRequesterBlockEntity;
import de.scc.calculator.network.SccStorageBlockEntity;
import de.scc.calculator.network.SccStorageConnectorBlock;
import de.scc.calculator.network.SccStorageConnectorBlockEntity;
import de.scc.calculator.network.SccTerminalBlock;
import de.scc.calculator.network.SccTerminalBlockEntity;
import de.scc.calculator.network.SccWirelessReceiverBlock;
import de.scc.calculator.network.SccWirelessReceiverBlockEntity;
import de.scc.calculator.network.SccWirelessTransmitterBlock;
import de.scc.calculator.network.SccWirelessTransmitterBlockEntity;
import de.scc.calculator.network.SecurityTerminalBlock;
import de.scc.calculator.network.SecurityTerminalBlockEntity;
import de.scc.calculator.network.StarQuarryBlock;
import de.scc.calculator.network.StarQuarryBlockEntity;
import de.scc.calculator.network.StellarDistributorBlock;
import de.scc.calculator.network.StellarDistributorBlockEntity;
import de.scc.calculator.network.StorageMonitorBlock;
import de.scc.calculator.network.StorageMonitorBlockEntity;
import de.scc.calculator.network.ToggleBusBlock;
import de.scc.calculator.network.ToggleBusBlockEntity;
import de.scc.calculator.network.TransferCalculatorBlock;
import de.scc.calculator.network.TransferCalculatorBlockEntity;
import net.minecraft.world.level.block.Block;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

@WailaPlugin("scc")
public final class SccJadePlugin implements IWailaPlugin {
    private static final CableProvider CABLE = new CableProvider();
    private static final StorageConnectorProvider CONNECTOR = new StorageConnectorProvider();
    private static final SccStorageProvider STORAGE = new SccStorageProvider();
    private static final SccStorageItemsProvider STORAGE_ITEMS = new SccStorageItemsProvider();
    private static final ProcessingCalculatorProvider PROCESSOR = new ProcessingCalculatorProvider();
    private static final CalculationCrafterProvider CRAFTER = new CalculationCrafterProvider();
    private static final TerminalProvider TERMINAL = new TerminalProvider();
    private static final ControllerProvider CONTROLLER = new ControllerProvider();
    private static final RequesterProvider REQUESTER = new RequesterProvider();
    private static final LogicCalculatorProvider LOGIC = new LogicCalculatorProvider();
    private static final TransferCalculatorProvider TRANSFER = new TransferCalculatorProvider();
    private static final ItemCollectorProvider COLLECTOR = new ItemCollectorProvider();
    private static final RedstoneEmitterProvider EMITTER = new RedstoneEmitterProvider();
    private static final WirelessProvider WIRELESS = new WirelessProvider();
    private static final CalculatorMonitorProvider MONITOR = new CalculatorMonitorProvider();
    private static final BreakingCalculatorProvider BREAKING = new BreakingCalculatorProvider();
    private static final NewBlocksProvider NEW_BLOCKS = new NewBlocksProvider();
    private static final SecurityProvider SECURITY = new SecurityProvider();
    private static final QuarryProvider QUARRY = new QuarryProvider();
    private static final SkyFeaturesProvider SKY_FEATURES = new SkyFeaturesProvider();
    private static final CableBusProvider CABLE_BUS =
            new CableBusProvider(CABLE, PROCESSOR, TERMINAL, TRANSFER, SECURITY, CONNECTOR, EMITTER);

    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(CABLE, SccCableBlockEntity.class);
        registration.registerBlockDataProvider(CABLE_BUS, SccCableBusBlockEntity.class);
        registration.registerBlockDataProvider(CONNECTOR, SccStorageConnectorBlockEntity.class);
        registration.registerBlockDataProvider(STORAGE, SccStorageBlockEntity.class);
        registration.registerItemStorage(STORAGE_ITEMS, SccStorageBlockEntity.class);
        registration.registerBlockDataProvider(PROCESSOR, ProcessingCalculatorBlockEntity.class);
        registration.registerBlockDataProvider(CRAFTER, SccCalculationCrafterBlockEntity.class);
        registration.registerBlockDataProvider(TERMINAL, SccTerminalBlockEntity.class);
        registration.registerBlockDataProvider(CONTROLLER, CalculatorControllerBlockEntity.class);
        registration.registerBlockDataProvider(REQUESTER, SccRequesterBlockEntity.class);
        registration.registerBlockDataProvider(LOGIC, LogicCalculatorBlockEntity.class);
        registration.registerBlockDataProvider(TRANSFER, TransferCalculatorBlockEntity.class);
        registration.registerBlockDataProvider(COLLECTOR, ItemCollectorBlockEntity.class);
        registration.registerBlockDataProvider(EMITTER, SccRedstoneEmitterBlockEntity.class);
        registration.registerBlockDataProvider(WIRELESS, SccNetworkAntennaBlockEntity.class);
        registration.registerBlockDataProvider(WIRELESS, SccWirelessTransmitterBlockEntity.class);
        registration.registerBlockDataProvider(WIRELESS, SccWirelessReceiverBlockEntity.class);
        registration.registerBlockDataProvider(MONITOR, CalculatorMonitorBlockEntity.class);
        registration.registerBlockDataProvider(BREAKING, BreakingCalculatorBlockEntity.class);
        registration.registerBlockDataProvider(NEW_BLOCKS, StorageMonitorBlockEntity.class);
        registration.registerBlockDataProvider(NEW_BLOCKS, CraftingMonitorBlockEntity.class);
        registration.registerBlockDataProvider(NEW_BLOCKS, InterfaceBlockEntity.class);
        registration.registerBlockDataProvider(NEW_BLOCKS, ConstructorBlockEntity.class);
        registration.registerBlockDataProvider(NEW_BLOCKS, DestructorBlockEntity.class);
        registration.registerBlockDataProvider(NEW_BLOCKS, ToggleBusBlockEntity.class);
        registration.registerBlockDataProvider(NEW_BLOCKS, JobAcceleratorBlockEntity.class);
        registration.registerBlockDataProvider(NEW_BLOCKS, StellarDistributorBlockEntity.class);
        registration.registerBlockDataProvider(NEW_BLOCKS, EnergizingSocketBlockEntity.class);
        registration.registerBlockDataProvider(SECURITY, SecurityTerminalBlockEntity.class);
        registration.registerBlockDataProvider(QUARRY, StarQuarryBlockEntity.class);
        registration.registerBlockDataProvider(SKY_FEATURES, GravityLiftBlockEntity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        show(registration, CABLE, SccCableBlock.class);
        show(registration, CABLE_BUS, SccCableBusBlock.class);
        show(registration, CONNECTOR, SccStorageConnectorBlock.class);
        show(registration, STORAGE, FabricSccStorageBlock.class);
        registration.registerItemStorageClient(STORAGE_ITEMS);
        show(registration, PROCESSOR, ProcessingCalculatorBlock.class);
        show(registration, CRAFTER, SccCalculationCrafterBlock.class);
        show(registration, TERMINAL, SccTerminalBlock.class, SccCraftingTerminalBlock.class);
        show(registration, CONTROLLER, CalculatorControllerBlock.class);
        show(registration, REQUESTER, SccRequesterBlock.class);
        show(registration, LOGIC, LogicCalculatorBlock.class);
        show(registration, TRANSFER, TransferCalculatorBlock.class);
        show(registration, COLLECTOR, ItemCollectorBlock.class);
        show(registration, EMITTER, SccRedstoneEmitterBlock.class);
        show(registration, WIRELESS, SccNetworkAntennaBlock.class, SccWirelessTransmitterBlock.class,
                SccWirelessReceiverBlock.class);
        show(registration, MONITOR, CalculatorMonitorBlock.class);
        show(registration, BREAKING, BreakingCalculatorBlock.class);
        show(registration, NEW_BLOCKS,
                StorageMonitorBlock.class,
                CraftingMonitorBlock.class,
                InterfaceBlock.class,
                ConstructorBlock.class,
                DestructorBlock.class,
                ToggleBusBlock.class,
                JobAcceleratorBlock.class,
                StellarDistributorBlock.class,
                EnergizingSocketBlock.class);
        show(registration, SECURITY, SecurityTerminalBlock.class);
        show(registration, QUARRY, StarQuarryBlock.class);
        show(registration, SKY_FEATURES, GravityLiftBlock.class);
    }

    @SafeVarargs
    private static void show(IWailaClientRegistration registration, SccJadeProvider provider,
                             Class<? extends Block>... blocks) {
        for (Class<? extends Block> block : blocks) registration.registerBlockComponent(provider, block);
    }
}
