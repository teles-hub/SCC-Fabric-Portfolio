package de.scc.calculator.compat.vanilla;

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
 * Optional adapter that exposes vanilla furnace-family blocks to SCC.
 *
 * <p>Registered explicitly by the mod initializer so the generic adapter
 * registry and its unit harness stay loader-neutral. Discovery never loads a
 * chunk and never claims an inventory bridge; only a real processor is exposed.</p>
 */
public final class SccVanillaFurnaceAdapter {
    public static final ResourceLocation ID = ResourceLocation.parse("scc:vanilla_furnaces");

    private static boolean registered;

    private SccVanillaFurnaceAdapter() { }

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        SccMachineAdapters.register(ID, new SccMachineAdapters.Adapter() {
            @Override
            public ResourceLocation machineAlias(Level level, BlockPos pos) {
                return SccVanillaFurnaceKind.alias(level, pos);
            }

            @Override
            public SccMachineProcessor processor(Level level, BlockPos pos) {
                return SccVanillaFurnaceKind.alias(level, pos) == null
                        ? null : SccVanillaFurnaceProcessor.INSTANCE;
            }

            @Override
            public SccItemHandler items(Level level, BlockPos pos, Supplier<String> recipeId,
                                        Supplier<Set<StackKey>> inputs, Supplier<StackKey> output) {
                return null;
            }
        });
    }
}
