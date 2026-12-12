package de.scc.calculator.compat.jade;

import de.scc.calculator.network.BreakingCalculatorBlockEntity;
import de.scc.calculator.network.BreakingOverdrive;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class BreakingCalculatorProvider extends SccJadeProvider {
    BreakingCalculatorProvider() {
        super("breaking");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof BreakingCalculatorBlockEntity breaking) {
            String status = breaking.status();
            data.putString("why", status != null && !status.isBlank() ? status : "idle");
            if (breaking.overdriveOn() && BreakingOverdrive.available(breaking.grade())) {
                data.putString("odRate", BreakingOverdrive.shown(breaking.currentRate()));
                data.putInt("odCost", breaking.currentChrononCost());
                data.putBoolean("odStarved", breaking.overdriveStarved() && breaking.overdriveStep() == 0);
            }
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        line(tooltip, "scc.jade.state", Component.translatable("scc.gui.breaking.state." + data.getString("why")));
        if (data.contains("odRate")) {
            line(tooltip,
                    data.getBoolean("odStarved") ? "scc.gui.breaking.rate.starved" : "scc.gui.breaking.rate.od",
                    data.getString("odRate"),
                    data.getInt("odCost"));
        }
    }
}
