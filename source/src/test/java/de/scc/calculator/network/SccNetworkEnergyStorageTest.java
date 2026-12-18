package de.scc.calculator.network;

import org.junit.jupiter.api.Test;
import team.reborn.energy.api.EnergyStorage;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SccNetworkEnergyStorageTest {
    private static EnergyStorage store(long amount, long capacity) {
        return new EnergyStorage() {
            private long stored = amount;

            @Override public long insert(long maxAmount, net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext transaction) {
                long moved = Math.min(maxAmount, capacity - stored);
                stored += moved;
                return moved;
            }

            @Override public long extract(long maxAmount, net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext transaction) {
                long moved = Math.min(maxAmount, stored);
                stored -= moved;
                return moved;
            }

            @Override public long getAmount() { return stored; }
            @Override public long getCapacity() { return capacity; }
        };
    }

    @Test
    void aggregatesAmountAndCapacity() {
        SccNetworkEnergyStorage network = new SccNetworkEnergyStorage(List.of(store(100, 400), store(250, 1000)));
        assertEquals(350, network.getAmount());
        assertEquals(1400, network.getCapacity());
    }

    @Test
    void saturatesInsteadOfOverflowing() {
        EnergyStorage huge = new EnergyStorage() {
            @Override public long insert(long maxAmount, net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext transaction) { return 0; }
            @Override public long extract(long maxAmount, net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext transaction) { return 0; }
            @Override public long getAmount() { return Long.MAX_VALUE; }
            @Override public long getCapacity() { return Long.MAX_VALUE; }
        };
        SccNetworkEnergyStorage network = new SccNetworkEnergyStorage(List.of(huge, store(1, 1)));
        assertEquals(Long.MAX_VALUE, network.getAmount());
        assertEquals(Long.MAX_VALUE, network.getCapacity());
        assertTrue(network.getAmount() > 0);
    }
}
