package de.scc.calculator.compat.jade;

import de.scc.calculator.SccServerConfig;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.ControllerRegistry;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SccSecurity;
import de.scc.calculator.network.SecurityTerminalBlockEntity;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class SecurityProvider extends SccJadeProvider {
    SecurityProvider() {
        super("security");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (!(entity instanceof SecurityTerminalBlockEntity terminal)) return;
        data.putBoolean("on", SccServerConfig.get().security);
        SccNetworkView view = network(terminal);
        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        CalculatorControllerBlockEntity controller = controllers.isEmpty() ? null : controllers.get(0);
        if (controller == null) {
            data.putBoolean("nocontroller", true);
        } else {
            boolean mine = SccSecurity.mayManage(accessor.getPlayer(), controller);
            data.putBoolean("mine", mine);
            if (mine) data.putString("owner", controller.ownerName());
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        if (data.getBoolean("nocontroller")) {
            line(tooltip, "scc.jade.security.nocontroller");
            return;
        }
        line(tooltip, data.getBoolean("on") ? "scc.jade.security.on" : "scc.jade.security.off");
        if (!data.getBoolean("mine")) {
            line(tooltip, "scc.jade.security.notyours");
        } else {
            String owner = data.getString("owner");
            line(tooltip, "scc.jade.security.owner",
                    owner.isEmpty() ? Component.translatable("scc.gui.security.owner.none") : owner);
        }
    }
}
