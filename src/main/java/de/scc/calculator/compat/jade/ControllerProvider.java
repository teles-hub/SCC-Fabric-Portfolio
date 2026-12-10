package de.scc.calculator.compat.jade;

import de.scc.calculator.network.CalculatorControllerBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class ControllerProvider extends SccJadeProvider {
    ControllerProvider() {
        super("controller");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof CalculatorControllerBlockEntity controller) {
            data.putInt("fe", (int) Math.min(Integer.MAX_VALUE, controller.stored()));
            data.putInt("max", controller.capacity());
            data.putLong("rate", controller.ratePerTick());
            data.putLong("netfe", controller.networkStored());
            data.putLong("netmax", controller.networkCapacity());
            long generated = 0L;
            for (long value : controller.ledger().fedRate().values()) generated += value;
            data.putLong("gen", generated);
            data.putInt("shed", controller.ledger().shed().size());
            writeNetwork(data, controller.network());
            if (!controller.leadAt().isEmpty()) data.putString("lead", controller.leadAt());
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        line(tooltip, "scc.jade.controller.energy",
                JadeText.shortNumber(data.getInt("fe")),
                JadeText.shortNumber(data.getInt("max")),
                JadeText.percent(data.getInt("fe"), data.getInt("max")));
        if (data.getLong("netmax") > 0L) {
            line(tooltip, "scc.jade.controller.storages",
                    JadeText.shortNumber(data.getLong("netfe")),
                    JadeText.shortNumber(data.getLong("netmax")));
        }
        line(tooltip, "scc.jade.controller.rate", JadeText.rate(data.getLong("rate")));
        long generated = data.getLong("gen");
        if (generated > 0L) {
            line(tooltip, "scc.jade.controller.gen",
                    generated >= 10000L ? String.valueOf(generated / 100L) : JadeText.rate(generated));
        }
        if (data.getInt("shed") > 0) {
            line(tooltip, "scc.jade.controller.shed", data.getInt("shed"));
        }
        showNetwork(tooltip, data);
        String lead = data.getString("lead");
        if (!lead.isEmpty()) {
            tooltip.add(Component.translatable("scc.jade.controller.idle", lead).withStyle(ChatFormatting.YELLOW));
        }
    }
}
