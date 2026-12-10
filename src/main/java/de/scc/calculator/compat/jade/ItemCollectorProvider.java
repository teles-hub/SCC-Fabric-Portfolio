package de.scc.calculator.compat.jade;

import de.scc.calculator.network.ItemCollectorBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class ItemCollectorProvider extends SccJadeProvider {
    ItemCollectorProvider() {
        super("collector");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof ItemCollectorBlockEntity collector) {
            data.putInt("range", collector.range());
            data.putInt("every", collector.every());
            data.putLong("got", collector.collected());
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        line(tooltip, "scc.gui.collector.range", data.getInt("range"));
        line(tooltip, "scc.gui.collector.every", data.getInt("every"));
        line(tooltip, "scc.gui.collector.collected", JadeText.shortNumber(data.getLong("got")));
    }
}
