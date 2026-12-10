package de.scc.calculator.compat.jade;

import de.scc.calculator.network.SccNetworkAntennaBlockEntity;
import de.scc.calculator.network.SccPower;
import de.scc.calculator.network.SccWirelessReceiverBlockEntity;
import de.scc.calculator.network.SccWirelessTransmitterBlockEntity;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class WirelessProvider extends SccJadeProvider {
    WirelessProvider() {
        super("wireless");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof SccNetworkAntennaBlockEntity antenna) {
            data.putInt("range", antenna.range());
            data.putBoolean("any", antenna.dimensional());
            data.putBoolean("dim", antenna.infinite());
            data.putInt("fe", SccPower.costOf(antenna));
        } else if (entity instanceof SccWirelessTransmitterBlockEntity transmitter) {
            data.putInt("range", transmitter.range());
            data.putBoolean("any", transmitter.dimensional());
            data.putBoolean("dim", transmitter.infinite());
            data.putInt("rx", transmitter.receiverCount());
            data.putInt("fe", SccPower.costOf(transmitter));
        } else if (entity instanceof SccWirelessReceiverBlockEntity receiver) {
            data.putString("state", receiver.state().name().toLowerCase(Locale.ROOT));
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        if (data.contains("state")) {
            line(tooltip, "scc.jade.state",
                    Component.translatable("scc.msg.receiver.state." + data.getString("state")));
        } else {
            if (data.getBoolean("any")) {
                line(tooltip, "scc.gui.antenna.range.infinite");
            } else if (data.getBoolean("dim")) {
                line(tooltip, "scc.gui.antenna.range.dimension");
            } else {
                line(tooltip, "scc.gui.antenna.range", data.getInt("range"), Component.empty());
            }
            if (data.contains("rx")) line(tooltip, "scc.jade.wireless.receivers", data.getInt("rx"));
            if (data.contains("fe")) line(tooltip, "scc.jade.wireless.power", SccPower.format(data.getInt("fe")));
        }
    }
}
