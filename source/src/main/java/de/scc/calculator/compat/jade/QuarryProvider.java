package de.scc.calculator.compat.jade;

import de.scc.calculator.network.StarQuarryBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class QuarryProvider extends SccJadeProvider {
    QuarryProvider() {
        super("quarry");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof StarQuarryBlockEntity quarry) {
            data.putString("tier", quarry.tier().id());
            String status = quarry.status();
            if (!quarry.running() && !status.equals("done")) {
                status = quarry.cursor() > 0L ? "paused" : "idle";
            }
            if (status.equals("done") && quarry.refillPit()) status = "donefilled";
            data.putString("why", status);
            if (quarry.orbital()) {
                data.putBoolean("orbital", true);
                data.putLong("hauls", quarry.mined());
            } else {
                long total = Math.max(1L, quarry.estimate());
                data.putInt("permille", (int) Math.min(1000L, Math.max(0L, quarry.cursor() * 1000L / total)));
            }
            int period = Math.max(1, quarry.orbital()
                    ? quarry.profile().orbitalTicks() : quarry.profile().ticksPerOperation());
            long cost = quarry.energyCost();
            data.putLong("rate", quarry.orbital()
                    ? Math.max(0L, cost / period) : quarry.profile().fePerTick(cost));
            data.putLong("block", quarry.lastCost() > 0 ? quarry.lastCost() : cost);
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        line(tooltip, "scc.jade.quarry.tier", Component.translatable("scc.tier." + data.getString("tier")));
        String why = data.getString("why");
        line(tooltip, "scc.jade.state",
                Component.translatable("scc.gui.quarry.st." + (why.isEmpty() ? "idle" : why)));
        if (data.getBoolean("orbital")) {
            line(tooltip, "scc.jade.quarry.hauls", JadeText.shortNumber(data.getLong("hauls")));
        } else {
            int permille = data.getInt("permille");
            line(tooltip, "scc.jade.quarry.progress",
                    permille % 10 == 0 ? String.valueOf(permille / 10) : permille / 10 + "." + permille % 10);
        }
        line(tooltip, "scc.jade.quarry.power",
                JadeText.shortNumber(data.getLong("rate")),
                JadeText.shortNumber(data.getLong("block")));
    }
}
