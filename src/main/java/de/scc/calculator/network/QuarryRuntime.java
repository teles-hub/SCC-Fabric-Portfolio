package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

/**
 * Installs the real quarry engine and conservative runtime providers.
 *
 * <p>Power is drawn transactionally from the always-full machine-facing SCC
 * energy supply, so empty or absent battery blocks never gate work. The real
 * energy stores and their transfer API remain registered. Protection uses
 * vanilla {@code mayInteract} for the online owner only. Cobbleverse claim
 * checks are intentionally not emulated because no Fabric claim API is
 * guaranteed to exist.</p>
 */
public final class QuarryRuntime {
    private static volatile boolean installed;

    private QuarryRuntime() { }

    public static synchronized void install() {
        if (installed) return;
        QuarryExecutionAccess.register(new QuarryMiningEngine());
        QuarryPowerAccess.register(QuarryRuntime::drawEnergy);
        QuarryProtection.register(QuarryRuntime::vanillaProtection);
        installed = true;
    }

    private static long drawEnergy(SccNetworkView network, String group, long amount, boolean simulate) {
        if (network == null || amount <= 0L || network.energyStored() < amount) return 0L;
        try (Transaction transaction = SccTransactions.open()) {
            long drawn = network.energyTransferStorage().extract(amount, transaction);
            if (drawn < amount) return 0L;
            if (!simulate) transaction.commit();
            return drawn;
        }
    }

    private static boolean vanillaProtection(ServerLevel level, java.util.UUID owner, net.minecraft.core.BlockPos pos) {
        if (level == null || owner == null || pos == null) return false;
        Player player = level.getServer().getPlayerList().getPlayer(owner);
        return player != null && level.mayInteract(player, pos);
    }
}
