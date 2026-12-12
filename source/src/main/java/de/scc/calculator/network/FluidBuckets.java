package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageUtil;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/** Registry-backed fluid identifier bridge used by the calculator's synthetic fluid keys. */
public final class FluidBuckets {
    public static final int BUCKET = 1000;

    private FluidBuckets() { }

    public static Fluid parse(String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        try {
            ResourceLocation id = ResourceLocation.parse(rawId);
            return BuiltInRegistries.FLUID.getOptional(id).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** Fabric equivalent of the original {@code FluidUtil.getFluidContained}. */
    @Nullable
    public static Fluid fluidOf(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        Fluid substance = SubstanceItem.fluidOf(stack);
        if (substance != null) return substance;
        try {
            Storage<FluidVariant> storage = ContainerItemContext.withConstant(stack).find(FluidStorage.ITEM);
            if (storage == null) return null;
            try (Transaction transaction = Transaction.openOuter()) {
                for (StorageView<FluidVariant> view : storage) {
                    if (!view.isResourceBlank() && view.getAmount() > 0L) return view.getResource().getFluid();
                }
            }
        } catch (Throwable ignored) {
            // Unregistered item or no fluid component.
        }
        return null;
    }

    /**
     * Original {@code FluidBuckets.emptyFromStorage}: takes full container items from the
     * network, pours their fluid into the network tanks and gives the empty containers back.
     * Returns how many containers were emptied.
     */
    public static int emptyFromStorage(SccNetworkView view, StackKey key, int max,
                                       @Nullable Level level, @Nullable BlockPos pos) {
        if (view == null || view.truncated() || key == null || max <= 0) return 0;
        Storage<FluidVariant> network = view.fluidTransferStorage();
        if (network == null) return 0;
        int emptied = 0;
        for (int i = 0; i < max; i++) {
            ItemStack taken = view.extractFree(key, key.display(), 1, false);
            if (taken.isEmpty()) break;
            SccItemStackHandler slot = new SccItemStackHandler(1);
            slot.setStackInSlot(0, taken.copyWithCount(1));
            Storage<FluidVariant> tank = null;
            try {
                tank = ContainerItemContext.ofSingleSlot(slot.getSlot(0)).find(FluidStorage.ITEM);
            } catch (Throwable ignored) {
                // Not a fluid container.
            }
            boolean moved = false;
            if (tank != null) {
                try (Transaction transaction = SccTransactions.open()) {
                    moved = StorageUtil.move(tank, network, variant -> true, Long.MAX_VALUE, transaction) > 0L;
                    if (moved) transaction.commit();
                } catch (Throwable ignored) {
                    moved = false;
                }
            }
            if (!moved) {
                giveBack(view, taken, level, pos);
                break;
            }
            emptied++;
            giveBack(view, slot.getStackInSlot(0), level, pos);
        }
        return emptied;
    }

    private static void giveBack(SccNetworkView view, ItemStack stack,
                                 @Nullable Level level, @Nullable BlockPos pos) {
        if (stack == null || stack.isEmpty()) return;
        ItemStack remainder = view.insert(stack, false);
        if (remainder.isEmpty()) return;
        if (level != null && pos != null) Block.popResource(level, pos, remainder);
    }
}
