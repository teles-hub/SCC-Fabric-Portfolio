package de.scc.calculator.network;

import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Self-contained registration for the Logic Calculator, following the family
 * pattern of {@link ProcessingCalculatorRegistry}: the shared registry files
 * stay owned by the integration layer and {@link #init()} only triggers this
 * class's static registration during mod initialization.
 */
public final class LogicCalculatorRegistry {
    public static final SccHolder<LogicCalculatorBlock> LOGIC_CALCULATOR =
            PlatformRegistry.registerBlockWithItem("logic_calculator",
                    () -> new LogicCalculatorBlock(BlockBehaviour.Properties.of()
                            .strength(2.0F, 6.0F).sound(SoundType.METAL)),
                    new Item.Properties());

    public static final SccHolder<BlockEntityType<LogicCalculatorBlockEntity>> LOGIC_CALCULATOR_BE =
            PlatformRegistry.registerBlockEntity("logic_calculator", LogicCalculatorBlockEntity::new,
                    LOGIC_CALCULATOR.get());

    private static boolean initialized;

    private LogicCalculatorRegistry() {
    }

    /** Triggers static registration; call once from mod init. */
    public static void init() {
        if (initialized) return;
        initialized = true;
    }
}
