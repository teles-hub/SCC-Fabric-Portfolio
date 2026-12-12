package de.scc.calculator.compat.jade;

import de.scc.calculator.network.CalculatorMonitorBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class CalculatorMonitorProvider extends SccJadeProvider {
    CalculatorMonitorProvider() {
        super("monitor");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof CalculatorMonitorBlockEntity monitor) {
            if (monitor.jobSteps() > 0 && !monitor.jobItem().isEmpty()) {
                data.putString("item", monitor.jobItem());
                data.putLong("done", monitor.jobDone());
                data.putLong("total", monitor.jobTotal());
            }
            String report = monitor.report();
            data.putInt("notes", report.isBlank() ? 0 : report.split("\n").length);
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        Component item = JadeText.item(data.getString("item"));
        if (item != null) {
            line(tooltip, "scc.jade.monitor.job", item,
                    JadeText.shortNumber(data.getLong("done")),
                    JadeText.shortNumber(data.getLong("total")));
        }
        int notes = data.getInt("notes");
        if (notes > 0) {
            line(tooltip, "scc.jade.monitor.notes", notes);
        } else if (item == null) {
            line(tooltip, "scc.gui.monitor.clean");
        }
    }
}
