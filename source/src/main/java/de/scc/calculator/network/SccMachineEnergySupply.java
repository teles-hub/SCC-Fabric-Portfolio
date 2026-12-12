package de.scc.calculator.network;

import net.fabricmc.fabric.api.transfer.v1.storage.StoragePreconditions;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import team.reborn.energy.api.EnergyStorage;

/**
 * Machine-facing energy view that is always full and never limits work.
 *
 * <p>The real SCC energy stores remain registered and transactional: external
 * energy can still be deposited into them through {@link #insert}. Extraction,
 * however, represents the sandbox rule requested for this port - machines see
 * an unlimited, permanently maximum supply and do not consume stored energy.
 * This keeps the energy mechanic visible without gating any machine.</p>
 */
public final class SccMachineEnergySupply implements EnergyStorage {
    private final EnergyStorage delegate;

    public SccMachineEnergySupply(EnergyStorage delegate) {
        this.delegate = delegate;
    }

    @Override
    public long insert(long maxAmount, TransactionContext transaction) {
        StoragePreconditions.notNegative(maxAmount);
        if (maxAmount <= 0L || delegate == null) return 0L;
        return delegate.insert(maxAmount, transaction);
    }

    @Override
    public long extract(long maxAmount, TransactionContext transaction) {
        StoragePreconditions.notNegative(maxAmount);
        return Math.max(0L, maxAmount);
    }

    @Override
    public long getAmount() {
        return Long.MAX_VALUE;
    }

    @Override
    public long getCapacity() {
        return Long.MAX_VALUE;
    }
}
