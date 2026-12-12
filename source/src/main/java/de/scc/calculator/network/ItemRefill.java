package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Fabric port of SCC's tank refill helper.
 *
 * <p>The original used the NeoForge {@code IFluidHandlerItem} capability; this
 * port queries {@link FluidStorage#ITEM} through the caller's
 * {@link ContainerItemContext} so the refilled stack is written back to the
 * player's inventory slot. Mekanism chemicals have no Fabric equivalent here
 * and are not refilled.</p>
 */
public final class ItemRefill {
    private ItemRefill() {
    }

    /** Returns true when the stack is a single tank container that was considered for a refill. */
    public static boolean refill(ContainerItemContext context, SccNetworkView network) {
        if (context == null || network == null
                || context.getAmount() != 1L || context.getItemVariant().isBlank()) {
            return false;
        }
        Storage<FluidVariant> item = context.find(FluidStorage.ITEM);
        if (item == null || !hasTank(item)) {
            return false;
        }
        Storage<FluidVariant> source = network.fluidTransferStorage();
        boolean bucket = context.getItemVariant().getItem() instanceof BucketItem;
        FluidVariant chosen = contained(item);
        if (chosen == null) {
            // Like the original: an empty bucket is a container to keep, not a tank to fill.
            if (bucket) {
                return false;
            }
            chosen = onlyFluid(item, source);
            if (chosen == null) {
                return false;
            }
        }
        fill(item, source, chosen);
        return true;
    }

    private static boolean hasTank(Storage<FluidVariant> item) {
        for (StorageView<FluidVariant> ignored : item) {
            return true;
        }
        return false;
    }

    @Nullable
    private static FluidVariant contained(Storage<FluidVariant> item) {
        for (StorageView<FluidVariant> view : item) {
            if (!view.isResourceBlank()) {
                return view.getResource();
            }
        }
        return null;
    }

    /**
     * An empty tank is only filled when exactly one candidate fluid fits, like
     * the original: a tank that would accept several fluids stays empty.
     */
    @Nullable
    private static FluidVariant onlyFluid(Storage<FluidVariant> item, Storage<FluidVariant> source) {
        Set<FluidVariant> candidates = new LinkedHashSet<>();
        for (StorageView<FluidVariant> view : source) {
            if (!view.isResourceBlank()) {
                candidates.add(view.getResource());
            }
        }
        candidates.add(FluidVariant.of(Fluids.WATER));
        candidates.add(FluidVariant.of(Fluids.LAVA));
        FluidVariant found = null;
        for (FluidVariant candidate : candidates) {
            if (candidate.isBlank() || !accepts(item, candidate)) {
                continue;
            }
            if (available(source, candidate) <= 0L) {
                continue;
            }
            if (found != null) {
                return null;
            }
            found = candidate;
        }
        return found;
    }

    private static boolean accepts(Storage<FluidVariant> item, FluidVariant variant) {
        try (Transaction transaction = SccTransactions.open()) {
            return item.insert(variant, 1L, transaction) > 0L;
        }
    }

    private static long available(Storage<FluidVariant> source, FluidVariant variant) {
        try (Transaction transaction = SccTransactions.open()) {
            return source.extract(variant, 1L, transaction);
        }
    }

    private static void fill(Storage<FluidVariant> item, Storage<FluidVariant> source, FluidVariant variant) {
        long wanted;
        try (Transaction transaction = SccTransactions.open()) {
            wanted = item.insert(variant, FluidConstants.BUCKET, transaction);
        }
        if (wanted <= 0L) {
            return;
        }

        try (Transaction transaction = SccTransactions.open()) {
            long taken = source.extract(variant, wanted, transaction);
            if (taken <= 0L) {
                return;
            }
            long inserted = item.insert(variant, taken, transaction);
            if (inserted != taken) {
                return;
            }
            transaction.commit();
        }
    }
}
