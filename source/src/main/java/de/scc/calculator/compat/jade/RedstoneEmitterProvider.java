package de.scc.calculator.compat.jade;

import de.scc.calculator.network.SccRedstoneEmitterBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class RedstoneEmitterProvider extends SccJadeProvider {
    RedstoneEmitterProvider() {
        super("emitter");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof SccRedstoneEmitterBlockEntity emitter) {
            if (emitter.item() != null) {
                data.putString("item", emitter.item().encode());
                data.putLong("have", emitter.have());
                data.putLong("want", emitter.amount());
                data.putInt("mode", emitter.mode());
            }
            data.putBoolean("lit", emitter.lit());
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        Component item = JadeText.item(data.getString("item"));
        if (item == null) {
            line(tooltip, "scc.jade.emitter.noitem");
        } else {
            line(tooltip,
                    data.getInt("mode") == 1 ? "scc.jade.emitter.most" : "scc.jade.emitter.least",
                    item,
                    JadeText.shortNumber(data.getLong("have")),
                    JadeText.shortNumber(data.getLong("want")));
            line(tooltip, data.getBoolean("lit") ? "scc.gui.emitter.on" : "scc.gui.emitter.off");
        }
    }
}
