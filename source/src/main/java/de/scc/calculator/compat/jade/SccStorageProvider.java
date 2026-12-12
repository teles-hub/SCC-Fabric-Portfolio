package de.scc.calculator.compat.jade;

import de.scc.calculator.network.SccStorageBlock;
import de.scc.calculator.network.SccStorageBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class SccStorageProvider extends SccJadeProvider {
    SccStorageProvider() {
        super("storage");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof SccStorageBlockEntity storage) {
            data.putString("kind", storage.kind().name());
            data.putString("grade", storage.grade().id());
            data.putLong("fill", storage.fillUsed());
            data.putLong("cap", storage.fillTotal());
            StorageConnectorProvider.writeShared(data, storage);
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        long fill = data.getLong("fill");
        long capacity = data.getLong("cap");
        String unit = unitKey(data.getString("kind"));
        if (capacity <= 0L) {
            line(tooltip, "scc.gui.connector.fill.endless",
                    Component.translatable(unit, JadeText.shortNumber(fill)));
        } else {
            line(tooltip, "scc.jade.storage.fill",
                    Component.translatable(unit, JadeText.shortNumber(fill)),
                    Component.translatable(unit, JadeText.shortNumber(capacity)),
                    JadeText.percent(fill, capacity));
        }
        line(tooltip, "scc.gui.monitor.tier", Component.translatable("scc.tier." + data.getString("grade")));
        StorageConnectorProvider.showShared(tooltip, data);
    }

    private static String unitKey(String kind) {
        if (SccStorageBlock.Kind.FLUID.name().equals(kind) || SccStorageBlock.Kind.CHEMICAL.name().equals(kind)) {
            return "scc.gui.connector.fill.mb";
        } else if (SccStorageBlock.Kind.ENERGY.name().equals(kind)) {
            return "scc.gui.connector.fill.fe";
        } else if (SccStorageBlock.Kind.SOURCE.name().equals(kind)) {
            return "scc.gui.connector.fill.source";
        } else {
            return SccStorageBlock.Kind.SOUL.name().equals(kind)
                    ? "scc.gui.connector.fill.souls" : "scc.gui.connector.fill.items";
        }
    }
}
