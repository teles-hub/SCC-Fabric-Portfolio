package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccFluidStack;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Mending-by-XP-fluid support of the original SCC Breaking Calculator. The
 * experience fluid is identified by its registry path because vanilla does not
 * ship one; any fluid whose id path is {@code experience} or {@code xp} counts.
 */
final class XpRepair {
    static final int MB_PER_XP = 20;

    private XpRepair() {
    }

    static boolean wants(ServerLevel level, ItemStack stack) {
        if (stack.isEmpty() || !stack.isDamaged()) return false;
        if (!EnchantmentHelper.has(stack, EnchantmentEffectComponents.REPAIR_WITH_XP)) return false;
        return EnchantmentHelper.modifyDurabilityToRepairFromXp(level, stack, 1) > 0;
    }

    static boolean isExperience(Fluid fluid) {
        if (fluid == null) return false;
        var id = BuiltInRegistries.FLUID.getKey(fluid);
        if (id == null) return false;
        String path = id.getPath();
        return path.equals("experience") || path.equals("xp") || path.endsWith("_experience");
    }

    static List<Fluid> fluids(SccNetworkView view) {
        List<Fluid> result = new ArrayList<>(2);
        for (Map.Entry<Fluid, Long> entry : view.fluidContents().entrySet()) {
            if (entry.getValue() >= MB_PER_XP && isExperience(entry.getKey())) result.add(entry.getKey());
        }
        return result;
    }

    static long points(SccNetworkView view) {
        long total = 0L;
        for (Map.Entry<Fluid, Long> entry : view.fluidContents().entrySet()) {
            if (isExperience(entry.getKey())) total += entry.getValue();
        }
        return total / MB_PER_XP;
    }

    private static long drain(SccNetworkView view, Fluid fluid, long millibuckets, boolean simulate) {
        if (millibuckets <= 0L) return 0L;
        Storage<FluidVariant> storage = view.fluidTransferStorage();
        if (storage == null) return 0L;
        try (Transaction transaction = SccTransactions.open()) {
            long droplets = storage.extract(FluidVariant.of(fluid),
                    millibuckets * SccFluidStack.DROPLETS_PER_MB, transaction);
            if (!simulate) transaction.commit();
            return droplets / SccFluidStack.DROPLETS_PER_MB;
        }
    }

    static boolean drainPoints(SccNetworkView view, long points, boolean simulate) {
        if (points <= 0L) return true;
        List<Fluid> fluids = fluids(view);
        long needed = points * MB_PER_XP;
        long drained = 0L;
        for (Fluid fluid : fluids) {
            if (drained >= needed) break;
            drained += drain(view, fluid, Math.min(Integer.MAX_VALUE, needed - drained), true);
        }
        if (drained < needed) return false;
        if (simulate) return true;
        long done = 0L;
        for (Fluid fluid : fluids) {
            if (done >= needed) break;
            done += drain(view, fluid, Math.min(Integer.MAX_VALUE, needed - done), false);
        }
        return done >= needed;
    }

    static long pointsForLevel(int level) {
        long total = 0L;
        for (int index = 0; index < level; index++) {
            total += index >= 30 ? 112L + (index - 30) * 9L
                    : (index >= 15 ? 37L + (index - 15) * 5L : 7L + index * 2L);
        }
        return total;
    }

    static int repair(ServerLevel level, SccNetworkView view, ItemStack stack, int points, List<Fluid> fluids) {
        if (fluids.isEmpty()) return 0;
        int perPoint = EnchantmentHelper.modifyDurabilityToRepairFromXp(level, stack, 1);
        if (perPoint <= 0) return 0;
        int wanted = Math.min(points, (stack.getDamageValue() + perPoint - 1) / perPoint);
        int repaired = 0;
        for (Fluid fluid : fluids) {
            if (repaired >= wanted) break;
            long available = drain(view, fluid, (long) (wanted - repaired) * MB_PER_XP, true) / MB_PER_XP * MB_PER_XP;
            if (available > 0L) repaired += drain(view, fluid, available, false) / MB_PER_XP;
        }
        if (repaired <= 0) {
            fluids.clear();
            return 0;
        }
        int restored = Math.min(stack.getDamageValue(),
                EnchantmentHelper.modifyDurabilityToRepairFromXp(level, stack, repaired));
        stack.setDamageValue(stack.getDamageValue() - restored);
        return repaired;
    }
}
