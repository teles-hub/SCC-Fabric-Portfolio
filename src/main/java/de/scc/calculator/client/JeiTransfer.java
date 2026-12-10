package de.scc.calculator.client;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SubstanceItem;
import de.scc.calculator.platform.storage.SccFluidStack;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Recipe-viewer transfer queue, ported from SCC 1.6.5 {@code client/JeiTransfer}.
 *
 * <p>Fabric adaptation: NeoForge's {@code FluidStack} became
 * {@link SccFluidStack}, the port's millibucket fluid representation. The
 * queue is viewer-agnostic: JEI, EMI and REI handlers offer a recipe and the
 * terminal or requester screen consumes it on the next tick.</p>
 */
public final class JeiTransfer {
    @Nullable
    private static Recipe pending;

    private JeiTransfer() {
    }

    public static ItemStack substanceOf(@Nullable SccFluidStack fluid) {
        if (fluid != null && !fluid.isEmpty()) {
            ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid.getFluid());
            StackKey key = id == null ? null : SubstanceItem.fluidKey(id.toString());
            return key == null ? ItemStack.EMPTY : key.stack(Math.max(1, Math.min(1000000, fluid.getAmount())));
        }
        return ItemStack.EMPTY;
    }

    public static synchronized void offer(Recipe recipe) {
        pending = recipe;
    }

    @Nullable
    public static synchronized Recipe take(int containerId) {
        if (pending != null && pending.containerId() == containerId) {
            Recipe taken = pending;
            pending = null;
            return taken;
        }
        return null;
    }

    public record Recipe(int containerId, List<ItemStack> outputs, List<ItemStack> inputs,
                         List<SccFluidStack> fluids, boolean shift) {
        public ItemStack mainOutput() {
            for (ItemStack output : this.outputs) {
                if (!output.isEmpty()) {
                    return output;
                }
            }
            return ItemStack.EMPTY;
        }
    }
}
