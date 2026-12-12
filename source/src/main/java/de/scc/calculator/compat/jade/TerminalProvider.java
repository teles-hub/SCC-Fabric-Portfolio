package de.scc.calculator.compat.jade;

import de.scc.calculator.network.SccCraftJobQueue;
import de.scc.calculator.network.SccTerminalBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class TerminalProvider extends SccJadeProvider {
    TerminalProvider() {
        super("terminal");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (!(entity instanceof SccTerminalBlockEntity terminal)) return;
        SccCraftJobQueue.Job current = null;
        int queued = 0;
        for (SccCraftJobQueue.Job job : terminal.craftJobs().jobs()) {
            if (job.terminal()) continue;
            if (current == null) current = job;
            else queued++;
        }
        data.putInt("queued", queued);
        data.putBoolean("job", current != null);
        if (current != null) {
            data.putInt("step", current.completedSteps());
            data.putInt("steps", current.stepCount());
            data.putString("why", stateKey(current.status()));
            data.putString("item", current.targetKey());
            data.putLong("amount", current.amount());
        }
    }

    /** Maps the port's persisted queue status to the original reason language keys. */
    private static String stateKey(String status) {
        SccCraftJobQueue.Status value = SccCraftJobQueue.Status.from(status);
        if (value == null) return "start";
        return switch (value) {
            case WAITING_FOR_MATERIALS -> "missing";
            case WAITING_FOR_MACHINE -> "waiting";
            case RUNNING -> "processing";
            case READY, PLANNED -> "waiting";
            case COMPLETED -> "done";
            case CANCELLED -> "cancelled";
            case FAILED -> "stalled";
        };
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        int queued = data.getInt("queued");
        if (!data.getBoolean("job")) {
            line(tooltip, "scc.jade.terminal.nojob");
            if (queued > 0) line(tooltip, "scc.jade.terminal.queued", queued);
            return;
        }
        Component item = JadeText.item(data.getString("item"));
        if (item != null) {
            line(tooltip, "scc.jade.terminal.job", item, JadeText.shortNumber(data.getLong("amount")));
        }
        line(tooltip, "scc.jade.terminal.step", data.getInt("step"), data.getInt("steps"));
        String why = data.getString("why");
        line(tooltip, "scc.jade.state", Component.translatable("scc.msg.job.reason." + (why.isBlank() ? "start" : why)));
        if (queued > 0) line(tooltip, "scc.jade.terminal.queued", queued);
    }
}
