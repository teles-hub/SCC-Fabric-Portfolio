package de.scc.calculator.compat.jade;

import de.scc.calculator.network.TransferCalculatorBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class TransferCalculatorProvider extends SccJadeProvider {
    TransferCalculatorProvider() {
        super("transfer");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof TransferCalculatorBlockEntity transfer) {
            data.putInt("mode", transfer.mode());
            data.putBoolean("fe", transfer.energyMode());
            data.putInt("batch", transfer.batch());
            data.putInt("every", Math.max(1, transfer.tierFromBlock().ticksPerOperation));
            String status = transfer.status();
            data.putString("why", status != null && !status.isBlank() ? status : "idle");
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        line(tooltip, "scc.jade.transfer.mode", Component.translatable("scc.gui.transfer.mode." + data.getInt("mode")));
        line(tooltip, "scc.jade.state", Component.translatable("scc.jade.transfer.state." + data.getString("why")));
        line(tooltip, "scc.gui.transfer.rate", data.getInt("batch"), data.getInt("every"));
        if (data.getBoolean("fe")) line(tooltip, "scc.jade.transfer.energy");
    }
}
