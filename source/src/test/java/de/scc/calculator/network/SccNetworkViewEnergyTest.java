package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SccNetworkViewEnergyTest {
    @Test
    void emptyNetworkReportsRealZeroEnergyInsteadOfTheSandboxSentinel() {
        SccNetworkView view = SccNetworkView.empty(null, BlockPos.ZERO);
        // The machine-facing supply is always Long.MAX_VALUE; the network's own
        // stored energy must not inherit that sentinel.
        assertEquals(Long.MAX_VALUE, view.energyTransferStorage().getAmount());
        assertEquals(0L, view.energyStored());
        assertTrue(view.empty());
        assertEquals(0L, view.giveEnergy(100L, true));
        assertEquals(0L, view.drawEnergy(100L, true));
    }

    @Test
    void sandboxSupplyStillProvidesUnlimitedMachineExtraction() {
        SccNetworkView view = SccNetworkView.empty(null, BlockPos.ZERO);
        assertEquals(500L, view.energyTransferStorage().extract(500L, null));
        assertEquals(Long.MAX_VALUE, view.energyTransferStorage().getCapacity());
    }
}
