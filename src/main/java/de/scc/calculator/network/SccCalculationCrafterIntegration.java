package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.SccMachineAdapters;
import de.scc.calculator.platform.SccMachineProcessor;
import de.scc.calculator.platform.storage.SccItemHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.Set;
import java.util.function.Supplier;

/**
 * Registers the Calculation Crafter machine adapter without making the generic
 * adapter registry depend on the crafter's block, block entity or recipe code.
 *
 * <p>This keeps the narrow adapter harnesses compilable with only the generic
 * machine contract and lets the main initializer opt into the concrete machine.</p>
 */
public final class SccCalculationCrafterIntegration {
    public static final ResourceLocation ALIAS = ResourceLocation.parse("scc:calculation_crafter");
    private static boolean registered;

    private SccCalculationCrafterIntegration() { }

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        SccMachineAdapters.register(ALIAS, new SccMachineAdapters.Adapter() {
            @Override
            public ResourceLocation machineAlias(Level level, BlockPos pos) {
                return level != null && pos != null
                        && level.getBlockEntity(pos) instanceof SccCalculationCrafterBlockEntity
                        ? ALIAS : null;
            }

            @Override
            public SccMachineProcessor processor(Level level, BlockPos pos) {
                return machineAlias(level, pos) == null
                        ? null : SccCalculationCrafterProcessor.INSTANCE;
            }

            @Override
            public SccItemHandler items(Level level, BlockPos pos, Supplier<String> recipeId,
                                        Supplier<Set<StackKey>> inputs, Supplier<StackKey> output) {
                return null;
            }
        });
    }
}
