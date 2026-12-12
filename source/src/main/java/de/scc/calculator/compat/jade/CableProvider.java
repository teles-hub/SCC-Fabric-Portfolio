package de.scc.calculator.compat.jade;

import de.scc.calculator.network.SccCableBlockEntity;
import de.scc.calculator.network.SccCableBusBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class CableProvider extends SccJadeProvider {
    CableProvider() {
        super("cable");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof SccCableBlockEntity || entity instanceof SccCableBusBlockEntity) {
            writeNetwork(data, network(entity));
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        showNetwork(tooltip, data);
    }
}
