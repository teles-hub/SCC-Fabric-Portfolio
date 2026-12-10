package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import org.jetbrains.annotations.Nullable;
import team.reborn.energy.api.EnergyStorage;

/**
 * Fabric port of SCC's item charging helper.
 *
 * <p>The original mutated a NeoForge {@code IEnergyStorage} obtained from the
 * item stack. The Fabric Energy API resolves item storages through a
 * {@link ContainerItemContext}, so the caller passes the context of the real
 * inventory slot and the charge is written back to that slot.</p>
 */
public final class ItemCharging {
    private ItemCharging() {
    }

    @Nullable
    public static EnergyStorage battery(ContainerItemContext context) {
        if (context == null || context.getAmount() != 1L || context.getItemVariant().isBlank()) {
            return null;
        }
        EnergyStorage storage = context.find(EnergyStorage.ITEM);
        if (storage == null || !storage.supportsInsertion()) {
            return null;
        }
        return storage.getCapacity() - storage.getAmount() <= 0L ? null : storage;
    }

    public static long charge(ContainerItemContext context, long amount, int loss, Draw draw) {
        EnergyStorage storage = battery(context);
        if (storage == null || amount <= 0L) {
            return 0L;
        }
        long room = storage.getCapacity() - storage.getAmount();
        long wanted = Math.min(Math.min(room, amount), Integer.MAX_VALUE);
        if (wanted <= 0L) {
            return 0L;
        }

        long accepted;
        try (Transaction transaction = SccTransactions.open()) {
            accepted = storage.insert(wanted, transaction);
            // No commit: closing the transaction reverts the simulated insertion.
        }
        if (accepted <= 0L) {
            return 0L;
        }

        long drawn = draw.draw(withLoss(accepted, loss), true);
        if (drawn <= 0L) {
            return 0L;
        }

        long usable = Math.min(accepted, afterLoss(drawn, loss));
        if (usable <= 0L) {
            return 0L;
        }

        long inserted;
        try (Transaction transaction = SccTransactions.open()) {
            inserted = storage.insert(usable, transaction);
            if (inserted <= 0L) {
                return 0L;
            }
            long paid = Math.min(drawn, withLoss(inserted, loss));
            long taken = draw.draw(paid, false);
            if (taken < paid) {
                return 0L;
            }
            transaction.commit();
        }
        return Math.min(drawn, withLoss(inserted, loss));
    }

    public static long withLoss(long amount, int loss) {
        if (loss > 0 && amount > 0L) {
            int kept = Math.max(1, 100 - Math.min(99, loss));
            return amount > 46116860184273879L ? 4611686018427387903L : (amount * 100L + kept - 1L) / kept;
        }
        return Math.max(0L, amount);
    }

    public static long afterLoss(long amount, int loss) {
        if (loss > 0 && amount > 0L) {
            int kept = Math.max(1, 100 - Math.min(99, loss));
            return amount > 92233720368547758L ? amount / 100L * kept : amount * kept / 100L;
        }
        return Math.max(0L, amount);
    }

    @FunctionalInterface
    public interface Draw {
        long draw(long amount, boolean simulate);
    }
}
