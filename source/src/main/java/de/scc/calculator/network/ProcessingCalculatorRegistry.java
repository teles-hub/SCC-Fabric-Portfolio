package de.scc.calculator.network;

import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

/**
 * Self-contained registration for the calculator families.
 *
 * <p>The shared registry files are owned by the integration layer, so this
 * family registers its own blocks, block entities and menus behind a single
 * {@link #init()} call. The integration owner only needs to invoke
 * {@code init()} during mod initialization and register the two screens on the
 * client.</p>
 */
public final class ProcessingCalculatorRegistry {
    public static final EnumMap<SccTier, SccHolder<ProcessingCalculatorBlock>> PROCESSING = new EnumMap<>(SccTier.class);
    public static final EnumMap<SccTier, SccHolder<AdvancedProcessingCalculatorBlock>> ADVANCED = new EnumMap<>(SccTier.class);
    public static final EnumMap<SccTier, SccHolder<CustomProcessingCalculatorBlock>> CUSTOM = new EnumMap<>(SccTier.class);
    public static final EnumMap<SccTier, SccHolder<TransferCalculatorBlock>> TRANSFER = new EnumMap<>(SccTier.class);
    public static final EnumMap<SccTier, SccHolder<WallProcessingCalculatorBlock>> WALL_PROCESSING = new EnumMap<>(SccTier.class);
    public static final EnumMap<SccTier, SccHolder<WallAdvancedProcessingCalculatorBlock>> WALL_ADVANCED = new EnumMap<>(SccTier.class);
    public static final EnumMap<SccTier, SccHolder<WallCustomProcessingCalculatorBlock>> WALL_CUSTOM = new EnumMap<>(SccTier.class);
    public static final EnumMap<SccTier, SccHolder<WallTransferCalculatorBlock>> WALL_TRANSFER = new EnumMap<>(SccTier.class);

    static {
        for (SccTier tier : SccTier.values()) {
            String suffix = tier == SccTier.BASIC ? "" : "_" + tier.id();
            PROCESSING.put(tier, PlatformRegistry.registerBlockWithItem("processing_calculator" + suffix,
                    () -> new ProcessingCalculatorBlock(ProcessingCalculatorBlock.deviceProperties(), tier),
                    new Item.Properties()));
            ADVANCED.put(tier, PlatformRegistry.registerBlockWithItem("advanced_processing_calculator" + suffix,
                    () -> new AdvancedProcessingCalculatorBlock(ProcessingCalculatorBlock.deviceProperties(), tier),
                    new Item.Properties()));
            CUSTOM.put(tier, PlatformRegistry.registerBlockWithItem("custom_processing_calculator" + suffix,
                    () -> new CustomProcessingCalculatorBlock(ProcessingCalculatorBlock.deviceProperties(), tier),
                    new Item.Properties()));
            TRANSFER.put(tier, PlatformRegistry.registerBlockWithItem("transfer_calculator" + suffix,
                    () -> new TransferCalculatorBlock(TransferCalculatorBlock.deviceProperties(), tier),
                    new Item.Properties()));
            WALL_PROCESSING.put(tier, PlatformRegistry.registerBlockWithItem("wall_processing_calculator" + suffix,
                    () -> new WallProcessingCalculatorBlock(ProcessingCalculatorBlock.panelProperties(), tier),
                    new Item.Properties()));
            WALL_ADVANCED.put(tier, PlatformRegistry.registerBlockWithItem("wall_advanced_processing_calculator" + suffix,
                    () -> new WallAdvancedProcessingCalculatorBlock(ProcessingCalculatorBlock.panelProperties(), tier),
                    new Item.Properties()));
            WALL_CUSTOM.put(tier, PlatformRegistry.registerBlockWithItem("wall_custom_processing_calculator" + suffix,
                    () -> new WallCustomProcessingCalculatorBlock(ProcessingCalculatorBlock.panelProperties(), tier),
                    new Item.Properties()));
            WALL_TRANSFER.put(tier, PlatformRegistry.registerBlockWithItem("wall_transfer_calculator" + suffix,
                    () -> new WallTransferCalculatorBlock(TransferCalculatorBlock.panelProperties(), tier),
                    new Item.Properties()));
        }
    }

    public static final SccHolder<BlockEntityType<ProcessingCalculatorMachineBlockEntity>> PROCESSING_BE =
            PlatformRegistry.registerBlockEntity("processing_calculator", ProcessingCalculatorMachineBlockEntity::new,
                    blocks(PROCESSING, WALL_PROCESSING));
    public static final SccHolder<BlockEntityType<AdvancedProcessingCalculatorBlockEntity>> ADVANCED_BE =
            PlatformRegistry.registerBlockEntity("advanced_processing_calculator", AdvancedProcessingCalculatorBlockEntity::new,
                    blocks(ADVANCED, WALL_ADVANCED));
    public static final SccHolder<BlockEntityType<CustomProcessingCalculatorBlockEntity>> CUSTOM_BE =
            PlatformRegistry.registerBlockEntity("custom_processing_calculator", CustomProcessingCalculatorBlockEntity::new,
                    blocks(CUSTOM, WALL_CUSTOM));
    public static final SccHolder<BlockEntityType<TransferCalculatorBlockEntity>> TRANSFER_BE =
            PlatformRegistry.registerBlockEntity("transfer_calculator", TransferCalculatorBlockEntity::new,
                    blocks(TRANSFER, WALL_TRANSFER));

    public static final SccHolder<ExtendedScreenHandlerType<ProcessingCalculatorMenu, BlockPos>> PROCESSING_MENU =
            PlatformRegistry.registerBlockMenu("processor_config", ProcessingCalculatorMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<TransferCalculatorMenu, BlockPos>> TRANSFER_MENU =
            PlatformRegistry.registerBlockMenu("transfer_calculator", TransferCalculatorMenu::new);

    private static boolean initialized;

    private ProcessingCalculatorRegistry() { }

    /**
     * Triggers static registration and exposes the machine inventory in front
     * of each Processing Calculator to item pipes. Call once from mod init.
     */
    public static void init() {
        if (initialized) return;
        initialized = true;
        registerMachineItems(PROCESSING_BE.get());
        registerMachineItems(ADVANCED_BE.get());
        registerMachineItems(CUSTOM_BE.get());
    }

    private static <T extends ProcessingCalculatorMachineBlockEntity> void registerMachineItems(BlockEntityType<T> type) {
        de.scc.calculator.platform.PlatformCapabilities.registerItemStorage(type,
                (T calculator, net.minecraft.core.Direction side) -> {
                    ProcessingCalculatorMachine machine = calculator.machineHandler();
                    return machine == null ? null : machine.storage();
                });
    }

    public static SccTier tierOf(Block block) {
        if (block == null) return SccTier.BASIC;
        for (SccTier tier : SccTier.values()) {
            if (matches(PROCESSING.get(tier), block) || matches(ADVANCED.get(tier), block)
                    || matches(CUSTOM.get(tier), block) || matches(TRANSFER.get(tier), block)
                    || matches(WALL_PROCESSING.get(tier), block) || matches(WALL_ADVANCED.get(tier), block)
                    || matches(WALL_CUSTOM.get(tier), block) || matches(WALL_TRANSFER.get(tier), block)) {
                return tier;
            }
        }
        return SccTier.BASIC;
    }

    public static List<SccHolder<? extends Block>> allBlocks() {
        List<SccHolder<? extends Block>> blocks = new ArrayList<>(64);
        for (SccTier tier : SccTier.values()) {
            blocks.add(PROCESSING.get(tier));
            blocks.add(ADVANCED.get(tier));
            blocks.add(CUSTOM.get(tier));
            blocks.add(TRANSFER.get(tier));
            blocks.add(WALL_PROCESSING.get(tier));
            blocks.add(WALL_ADVANCED.get(tier));
            blocks.add(WALL_CUSTOM.get(tier));
            blocks.add(WALL_TRANSFER.get(tier));
        }
        return blocks;
    }

    private static boolean matches(SccHolder<? extends Block> holder, Block block) {
        return holder != null && holder.isBound() && holder.get() == block;
    }

    @SafeVarargs
    private static Block[] blocks(EnumMap<SccTier, ? extends SccHolder<? extends Block>>... families) {
        List<Block> blocks = new ArrayList<>(12);
        for (EnumMap<SccTier, ? extends SccHolder<? extends Block>> family : families) {
            for (SccTier tier : SccTier.values()) blocks.add(family.get(tier).get());
        }
        return blocks.toArray(Block[]::new);
    }
}
