package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.PlatformCapabilities;
import de.scc.calculator.platform.SccMachineAdapters;
import de.scc.calculator.platform.SccMachineProcessor;
import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import de.scc.calculator.platform.storage.SccItemHandler;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Self-contained registration of the Chisel Calculator.
 *
 * <p>The shared registries are owned by the integration layer, so this family
 * registers its own block, block entity, menu, item capability and machine
 * adapter behind a single {@link #init()} call. The integration owner calls
 * {@code init()} during mod initialization (before the creative tab is built
 * and <b>before</b> {@code ProcessingCalculatorIntegration.register()}, so the
 * chisel adapter is consulted first) and registers
 * {@link de.scc.calculator.client.screen.ChiselCalculatorScreen} on the
 * client.</p>
 */
public final class ChiselCalculatorRegistry {
    public static final SccHolder<ChiselCalculatorBlock> CHISEL_CALCULATOR =
            PlatformRegistry.registerBlockWithItem("chisel_calculator",
                    () -> new ChiselCalculatorBlock(ProcessingCalculatorBlock.deviceProperties()),
                    new Item.Properties());

    public static final SccHolder<BlockEntityType<ChiselCalculatorBlockEntity>> CHISEL_CALCULATOR_BE =
            PlatformRegistry.registerBlockEntity("chisel_calculator", ChiselCalculatorBlockEntity::new,
                    CHISEL_CALCULATOR.get());

    public static final SccHolder<ExtendedScreenHandlerType<ChiselCalculatorMenu, BlockPos>> CHISEL_CALCULATOR_MENU =
            PlatformRegistry.registerBlockMenu("chisel_calculator", ChiselCalculatorMenu::new);

    private static boolean initialized;

    private ChiselCalculatorRegistry() { }

    /** Registers the station item capability and the Chisel machine adapter. */
    public static void init() {
        if (initialized) return;
        initialized = true;
        PlatformCapabilities.registerItemStorage(CHISEL_CALCULATOR_BE.get(),
                (ChiselCalculatorBlockEntity calculator, Direction side) -> calculator.itemStorage(side));
        SccMachineAdapters.register(ResourceLocation.parse("scc:chisel_calculator"),
                new SccMachineAdapters.Adapter() {
                    @Override public ResourceLocation machineAlias(Level level, BlockPos pos) {
                        return chiselAt(level, pos) != null
                                ? ProcessingCalculatorIntegration.PROCESSING_ALIAS : null;
                    }

                    @Override public SccMachineProcessor processor(Level level, BlockPos pos) {
                        return chiselAt(level, pos) != null ? ChiselCalculatorProcessor.INSTANCE : null;
                    }

                    @Override public SccItemHandler items(Level level, BlockPos pos,
                                                          Supplier<String> recipeId,
                                                          Supplier<Set<StackKey>> inputs,
                                                          Supplier<StackKey> output) {
                        ChiselCalculatorBlockEntity calculator = chiselAt(level, pos);
                        return calculator == null ? null : calculator.machineHandler();
                    }
                });
    }

    private static ChiselCalculatorBlockEntity chiselAt(Level level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return null;
        return ProcessingCalculatorBlockEntity.findAt(level, pos)
                instanceof ChiselCalculatorBlockEntity chisel ? chisel : null;
    }

    public static List<SccHolder<? extends Block>> allBlocks() {
        return List.of(CHISEL_CALCULATOR);
    }
}
