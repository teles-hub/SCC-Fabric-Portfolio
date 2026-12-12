package de.scc.calculator.network;

import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Fluid view of an Interface. Fluids piped in are inserted into the network;
 * only fluids listed as templates can be drained back out, matching the
 * original Interface fluid handler.
 */
public final class InterfaceFluidStorage implements Storage<FluidVariant> {
    private final InterfaceBlockEntity owner;

    InterfaceFluidStorage(InterfaceBlockEntity owner) {
        this.owner = owner;
    }

    @Override
    public long insert(FluidVariant resource, long maxAmount, TransactionContext transaction) {
        if (resource == null || resource.isBlank() || maxAmount <= 0L) return 0L;
        Storage<FluidVariant> network = owner.networkFluids();
        return network == null ? 0L : network.insert(resource, maxAmount, transaction);
    }

    @Override
    public long extract(FluidVariant resource, long maxAmount, TransactionContext transaction) {
        if (resource == null || resource.isBlank() || maxAmount <= 0L) return 0L;
        if (!owner.exportedFluids().contains(resource.getFluid())) return 0L;
        Storage<FluidVariant> network = owner.networkFluids();
        return network == null ? 0L : network.extract(resource, maxAmount, transaction);
    }

    @Override
    public Iterator<StorageView<FluidVariant>> iterator() {
        List<StorageView<FluidVariant>> views = new ArrayList<>();
        Storage<FluidVariant> network = owner.networkFluids();
        if (network == null) return views.iterator();
        for (Fluid fluid : owner.exportedFluids()) {
            FluidVariant variant = FluidVariant.of(fluid);
            long amount = count(network, variant);
            if (amount > 0L) views.add(new TemplateView(variant, amount));
        }
        return views.iterator();
    }

    private static long count(Storage<FluidVariant> storage, FluidVariant variant) {
        long total = 0L;
        for (StorageView<FluidVariant> view : storage) {
            if (view.isResourceBlank() || !view.getResource().equals(variant)) continue;
            long amount = view.getAmount();
            total = amount > Long.MAX_VALUE - total ? Long.MAX_VALUE : total + amount;
        }
        return total;
    }

    private final class TemplateView implements StorageView<FluidVariant> {
        private final FluidVariant variant;
        private final long amount;

        private TemplateView(FluidVariant variant, long amount) {
            this.variant = variant;
            this.amount = amount;
        }

        @Override public long extract(FluidVariant resource, long maxAmount, TransactionContext transaction) {
            return InterfaceFluidStorage.this.extract(resource, maxAmount, transaction);
        }
        @Override public boolean isResourceBlank() { return variant.isBlank(); }
        @Override public FluidVariant getResource() { return variant; }
        @Override public long getAmount() { return amount; }
        @Override public long getCapacity() { return Long.MAX_VALUE; }
    }
}
