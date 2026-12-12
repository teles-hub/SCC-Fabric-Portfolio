package de.scc.calculator.compat.jade;

import de.scc.calculator.network.SccCalculationCrafterBlockEntity;
import de.scc.calculator.network.SccCalculationCrafterLedger;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class CalculationCrafterProvider extends SccJadeProvider {
    CalculationCrafterProvider() {
        super("crafter");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof SccCalculationCrafterBlockEntity crafter) {
            data.putInt("busy", busy(crafter.getLevel(), crafter.getBlockPos()));
            data.putInt("cap", crafter.capacity());
            data.putLong("left", crafter.remainingTicks());
        }
    }

    /** Mirrors the package-private machine key used by the crafter ledger. */
    private static int busy(Level level, BlockPos pos) {
        if (level == null) return 0;
        SccCalculationCrafterLedger ledger = SccCalculationCrafterLedger.peek(level);
        return ledger == null ? 0 : ledger.busyCount(pos.getX() + "," + pos.getY() + "," + pos.getZ());
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        line(tooltip, "scc.jade.crafter.slots", data.getInt("busy"), data.getInt("cap"));
        long left = data.getLong("left");
        if (left > 0L) line(tooltip, "scc.jade.crafter.left", JadeText.shortNumber(left));
    }
}
