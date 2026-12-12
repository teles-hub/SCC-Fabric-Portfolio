package de.scc.calculator.compat.jade;

import de.scc.calculator.network.LogicCalculatorBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class LogicCalculatorProvider extends SccJadeProvider {
    LogicCalculatorProvider() {
        super("logic_calculator");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof LogicCalculatorBlockEntity logic) {
            data.putInt("nodes", logic.nodeCount());
            data.putInt("active", logic.activeActions());
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        int nodes = data.getInt("nodes");
        if (nodes == 0) {
            line(tooltip, "scc.jade.logic.empty");
        } else {
            line(tooltip, "scc.jade.logic.nodes", nodes, data.getInt("active"));
        }
    }
}
