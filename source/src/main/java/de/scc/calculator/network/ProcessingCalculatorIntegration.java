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
 * Registers the calculator families with the port's machine adapter registry.
 *
 * <p>The adapter is what makes a calculator position visible to the network
 * scanner and gives the autocrafting scheduler a real processor. Registration
 * is explicit and idempotent; the integration owner calls {@link #register()}
 * once during mod initialization after {@code SccMachineAdapters}' built-ins.</p>
 */
public final class ProcessingCalculatorIntegration {
    public static final ResourceLocation PROCESSING_ALIAS = ResourceLocation.parse("scc:processing_calculator");
    public static final ResourceLocation TRANSFER_ALIAS = ResourceLocation.parse("scc:transfer_calculator");
    private static boolean registered;

    private ProcessingCalculatorIntegration() { }

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        SccMachineAdapters.register(PROCESSING_ALIAS, new SccMachineAdapters.Adapter() {
            @Override public ResourceLocation machineAlias(Level level, BlockPos pos) {
                // A calculator may be a part hosted by a Cable Bus, so the world
                // BlockEntity at pos is not necessarily the calculator itself.
                return ProcessingCalculatorBlockEntity.findAt(level, pos) != null
                        ? PROCESSING_ALIAS : null;
            }

            @Override public SccMachineProcessor processor(Level level, BlockPos pos) {
                return machineAlias(level, pos) == null ? null : ProcessingCalculatorProcessor.INSTANCE;
            }

            @Override public SccItemHandler items(Level level, BlockPos pos, Supplier<String> recipeId,
                                                  Supplier<Set<StackKey>> inputs, Supplier<StackKey> output) {
                return ProcessingCalculatorBlockEntity.findAt(level, pos)
                        instanceof ProcessingCalculatorMachineBlockEntity calculator
                        ? calculator.machineHandler() : null;
            }
        });
        SccMachineAdapters.register(TRANSFER_ALIAS, new SccMachineAdapters.Adapter() {
            @Override public ResourceLocation machineAlias(Level level, BlockPos pos) {
                return level != null && pos != null
                        && level.getBlockEntity(pos) instanceof TransferCalculatorBlockEntity
                        ? TRANSFER_ALIAS : null;
            }

            @Override public SccItemHandler items(Level level, BlockPos pos, Supplier<String> recipeId,
                                                  Supplier<Set<StackKey>> inputs, Supplier<StackKey> output) {
                return null;
            }
        });
    }
}
