package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import team.reborn.energy.api.EnergyStorage;

import java.util.ArrayList;
import java.util.List;

/**
 * Item, fluid and energy movement for one Transfer Calculator pass.
 *
 * <p>Every mutation is transactional and every transfer is bounded by the
 * tier's batch size. Capacity is probed in an aborted transaction before any
 * resource is committed, so a full destination never voids items or fluid.</p>
 */
final class TransferCalculatorMovement {
    private final TransferCalculatorBlockEntity be;

    TransferCalculatorMovement(TransferCalculatorBlockEntity be) {
        this.be = be;
    }

    boolean work(Level level) {
        if (!redstoneOk(level)) { be.setStatus("redstone"); return false; }
        if (!level.hasChunkAt(be.machinePos())) { be.setStatus("notarget"); return false; }
        SccNetworkView view = be.networkView();
        if (!view.online()) { be.setStatus("offline"); return false; }
        Storage<ItemVariant> items = be.targetItems(level);
        Storage<FluidVariant> fluids = be.targetFluids(level);
        EnergyStorage energy = be.energyMode ? be.targetEnergy(level) : null;
        if (items == null && fluids == null && energy == null) { be.setStatus("notarget"); return false; }

        int budget = be.batch();
        boolean moved = false;
        if (items != null) {
            if (be.mode == TransferCalculatorBlockEntity.MODE_IMPORT
                    || be.mode == TransferCalculatorBlockEntity.MODE_BOTH) moved |= pullIn(view, items, budget);
            if (be.mode == TransferCalculatorBlockEntity.MODE_EXPORT
                    || be.mode == TransferCalculatorBlockEntity.MODE_BOTH) moved |= pushOut(view, items, budget);
        }
        if (fluids != null) moved |= moveFluids(level, view, fluids);
        if (energy != null) moved |= moveEnergy(view, energy);
        be.setStatus(moved ? "working" : idleReason());
        return moved;
    }

    private boolean redstoneOk(Level level) {
        if (be.redstone == TransferCalculatorBlockEntity.REDSTONE_IGNORE) return true;
        boolean powered = level.hasNeighborSignal(be.getBlockPos());
        return be.redstone == TransferCalculatorBlockEntity.REDSTONE_HIGH ? powered : !powered;
    }

    private String idleReason() {
        return switch (be.status) {
            case "", "working", "nostorage", "offline", "notarget", "redstone" -> "idle";
            default -> be.status;
        };
    }

    private boolean pullIn(SccNetworkView view, Storage<ItemVariant> items, int budget) {
        int moved = 0;
        Slotted slots = Slotted.of(items);
        if (slots.size() <= 0) return false;
        int start = Math.floorMod(be.nextImport, slots.size());
        for (int offset = 0; offset < slots.size() && moved < budget; offset++) {
            int slot = (start + offset) % slots.size();
            ItemStack stack = slots.stack(slot);
            if (stack.isEmpty() || !be.allowed(TransferCalculatorBlockEntity.LIST_IMPORT, stack)) continue;
            int filterSlot = be.indexOfFilter(TransferCalculatorBlockEntity.LIST_IMPORT, stack);
            int keepCount = filterSlot < 0 ? 0 : be.keep(TransferCalculatorBlockEntity.LIST_IMPORT, filterSlot);
            if (keepCount > 0 && countIn(items, stack) <= keepCount) continue;
            ItemStack simulated = view.insert(stack, true);
            int accepted = Math.min(budget - moved, stack.getCount() - simulated.getCount());
            if (accepted <= 0) continue;
            ItemStack extracted = slots.extract(slot, accepted, false);
            if (extracted.isEmpty()) continue;
            ItemStack remaining = view.insert(extracted, false);
            if (!remaining.isEmpty()) insertInto(items, remaining, false);
            moved += extracted.getCount() - remaining.getCount();
            be.nextImport = slot + 1;
        }
        return moved > 0;
    }

    private boolean pushOut(SccNetworkView view, Storage<ItemVariant> items, int budget) {
        int moved = 0;
        int rounds = 0;
        for (var entry : view.itemContents().entrySet()) {
            if (moved >= budget || rounds++ >= 16) break;
            StackKey key = entry.getKey();
            if (key == null) continue;
            ItemStack exemplar = key.stack(1);
            if (exemplar.isEmpty() || !be.allowed(TransferCalculatorBlockEntity.LIST_EXPORT, exemplar)) continue;
            int wanted = (int) Math.min(budget - moved, Math.min(entry.getValue(), 4096L));
            if (wanted <= 0) continue;
            ItemStack simulated = insertInto(items, exemplar.copyWithCount(wanted), true);
            int accepted = wanted - simulated.getCount();
            if (accepted <= 0) continue;
            ItemStack pulled = view.extract(key, exemplar, accepted, false);
            if (pulled.isEmpty()) continue;
            ItemStack remaining = insertInto(items, pulled, false);
            if (!remaining.isEmpty()) view.insert(remaining, false);
            moved += pulled.getCount() - remaining.getCount();
        }
        be.orderMissingExports(view, items, budget - moved);
        return moved > 0;
    }

    private boolean moveFluids(Level level, SccNetworkView view, Storage<FluidVariant> machineSideStorage) {
        boolean moved = false;
        Direction machineSide = be.facing().getOpposite();
        for (Direction side : Direction.values()) {
            Storage<FluidVariant> endpoint = side == machineSide
                    ? machineSideStorage
                    : FluidStorage.SIDED.find(level, be.machinePos(), side);
            if (endpoint == null) continue;
            if (be.sides.input(ProcessingCalculatorSideModes.RESOURCE_FLUID, side, machineSide)) {
                moved |= drainFluid(endpoint, view.fluidTransferStorage());
            }
            if (be.sides.output(ProcessingCalculatorSideModes.RESOURCE_FLUID, side, machineSide)) {
                moved |= drainFluid(view.fluidTransferStorage(), endpoint);
            }
        }
        return moved;
    }

    private static boolean drainFluid(Storage<FluidVariant> from, Storage<FluidVariant> to) {
        boolean moved = false;
        for (StorageView<FluidVariant> source : from) {
            if (source.isResourceBlank() || source.getAmount() <= 0) continue;
            FluidVariant resource = source.getResource();
            long accepted;
            try (Transaction probe = SccTransactions.open()) {
                accepted = to.insert(resource, source.getAmount(), probe);
            }
            if (accepted <= 0) continue;
            try (Transaction transaction = SccTransactions.open()) {
                long extracted = source.extract(resource, accepted, transaction);
                long inserted = to.insert(resource, extracted, transaction);
                if (inserted > 0) {
                    transaction.commit();
                    moved = true;
                }
            }
        }
        return moved;
    }

    private boolean moveEnergy(SccNetworkView view, EnergyStorage target) {
        long amount = Math.max(1L, be.tierFromBlock().energyRate());
        boolean moved = false;
        if (be.mode == TransferCalculatorBlockEntity.MODE_IMPORT
                || be.mode == TransferCalculatorBlockEntity.MODE_BOTH) {
            long available;
            try (Transaction probe = SccTransactions.open()) {
                available = target.extract(amount, probe);
            }
            if (available > 0) {
                long accepted;
                try (Transaction probe = SccTransactions.open()) {
                    accepted = view.energyTransferStorage().insert(available, probe);
                }
                long move = Math.min(available, accepted);
                if (move > 0) {
                    try (Transaction transaction = SccTransactions.open()) {
                        long got = target.extract(move, transaction);
                        long put = view.energyTransferStorage().insert(got, transaction);
                        if (put > 0) {
                            transaction.commit();
                            moved = true;
                        }
                    }
                }
            }
        }
        if (be.mode == TransferCalculatorBlockEntity.MODE_EXPORT
                || be.mode == TransferCalculatorBlockEntity.MODE_BOTH) {
            long drawn = be.drawNetworkEnergy(amount, true);
            if (drawn > 0) {
                long accepted;
                try (Transaction probe = SccTransactions.open()) {
                    accepted = target.insert(drawn, probe);
                }
                if (accepted > 0) {
                    long real = be.drawNetworkEnergy(accepted, false);
                    if (real > 0) {
                        try (Transaction transaction = SccTransactions.open()) {
                            long put = target.insert(real, transaction);
                            if (put > 0) {
                                transaction.commit();
                                moved = true;
                            }
                        }
                    }
                }
            }
        }
        return moved;
    }

    private static long countIn(Storage<ItemVariant> storage, ItemStack exemplar) {
        long total = 0;
        for (StorageView<ItemVariant> view : storage) {
            if (view.isResourceBlank() || view.getAmount() <= 0) continue;
            if (ItemStack.isSameItemSameComponents(view.getResource().toStack(1), exemplar)) {
                total += view.getAmount();
            }
        }
        return total;
    }

    static ItemStack insertInto(Storage<ItemVariant> storage, ItemStack stack, boolean simulate) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        try (Transaction transaction = SccTransactions.open()) {
            long inserted = storage.insert(ItemVariant.of(stack), stack.getCount(), transaction);
            if (!simulate) transaction.commit();
            return inserted >= stack.getCount() ? ItemStack.EMPTY
                    : stack.copyWithCount(stack.getCount() - (int) inserted);
        }
    }

    /** Slot-shaped view over a Fabric storage so movement is bounded per slot. */
    private record Slotted(List<StorageView<ItemVariant>> views) {
        static Slotted of(Storage<ItemVariant> storage) {
            List<StorageView<ItemVariant>> views = new ArrayList<>();
            for (StorageView<ItemVariant> view : storage) views.add(view);
            return new Slotted(views);
        }
        int size() { return views.size(); }
        ItemStack stack(int slot) {
            StorageView<ItemVariant> view = views.get(slot);
            return view.isResourceBlank() || view.getAmount() <= 0 ? ItemStack.EMPTY
                    : view.getResource().toStack((int) Math.min(view.getAmount(), Integer.MAX_VALUE));
        }
        ItemStack extract(int slot, int amount, boolean simulate) {
            StorageView<ItemVariant> view = views.get(slot);
            if (view.isResourceBlank()) return ItemStack.EMPTY;
            ItemVariant variant = view.getResource();
            try (Transaction transaction = SccTransactions.open()) {
                long extracted = view.extract(variant, amount, transaction);
                if (!simulate) transaction.commit();
                return extracted <= 0 ? ItemStack.EMPTY : variant.toStack((int) extracted);
            }
        }
    }
}
