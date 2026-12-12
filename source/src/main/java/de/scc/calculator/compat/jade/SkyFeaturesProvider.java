package de.scc.calculator.compat.jade;

import de.scc.calculator.SccServerConfig;
import de.scc.calculator.network.GravityLiftBlockEntity;
import de.scc.calculator.network.SccNetworkView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

/**
 * Jade tooltip for the sky features that exist in the port: the Gravity Lift.
 * The original also covered the Sky Sensor and the Planetarium, which are part
 * of the star system and are not ported.
 */
final class SkyFeaturesProvider extends SccJadeProvider {
    SkyFeaturesProvider() {
        super("sky_features");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (!(entity instanceof GravityLiftBlockEntity lift)) return;
        data.putBoolean("lift", true);
        data.putInt("fe", (int) Math.min(Integer.MAX_VALUE, lift.energy()));
        data.putInt("cap", GravityLiftBlockEntity.BUFFER);
        SccNetworkView view = network(entity);
        data.putBoolean("net", view != null && view.online());
        data.putBoolean("free", !SccServerConfig.get().power);
        data.putInt("ride", 50 + 5 * Math.max(1, lift.up()));
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        if (!data.getBoolean("lift") || data.getBoolean("free")) return;
        line(tooltip, "scc.jade.lift.energy", data.getInt("fe"), data.getInt("cap"));
        if (data.getBoolean("net")) {
            line(tooltip, "scc.jade.lift.net");
        } else if (data.getInt("fe") < data.getInt("ride")) {
            line(tooltip, "scc.jade.lift.nopower");
        }
    }
}
