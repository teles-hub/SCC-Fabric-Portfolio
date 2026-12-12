package de.scc.calculator.compat.jade;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.SccNetworkBlockEntity;
import de.scc.calculator.network.SccNetworkCache;
import de.scc.calculator.network.SccNetworkView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

/**
 * Common base for SCC's Jade providers: collects a small NBT payload on the
 * server and renders the same payload on the client. The port keeps the
 * original uid/key contract ("scc" namespace, "scc_&lt;name&gt;" payload key).
 */
abstract class SccJadeProvider implements IServerDataProvider<BlockAccessor>, IBlockComponentProvider {
    private final ResourceLocation uid;
    private final String key;

    SccJadeProvider(String name) {
        this.uid = ResourceLocation.fromNamespaceAndPath("scc", name);
        this.key = "scc_" + name;
    }

    @Override
    public final ResourceLocation getUid() {
        return uid;
    }

    final String key() {
        return key;
    }

    @Override
    public final void appendServerData(CompoundTag data, BlockAccessor accessor) {
        BlockEntity entity = accessor.getBlockEntity();
        if (entity == null) return;
        try {
            CompoundTag inner = new CompoundTag();
            if (entity instanceof SccNetworkBlockEntity network && !network.label().isEmpty()) {
                inner.putString("sccLabel", network.label());
            }
            collect(inner, entity, accessor);
            if (!inner.isEmpty()) data.put(key, inner);
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.debug("[SCC] Jade data for {} not readable", key, error);
        }
    }

    abstract void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor);

    @Override
    public final void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        CompoundTag serverData = accessor.getServerData();
        CompoundTag data = serverData == null ? new CompoundTag() : serverData.getCompound(key);
        if (data.isEmpty()) return;
        try {
            String label = data.getString("sccLabel");
            if (!label.isEmpty()) line(tooltip, "scc.jade.label", label);
            show(tooltip, data, accessor);
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.debug("[SCC] Jade line for {} not renderable", key, error);
        }
    }

    abstract void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor);

    static void line(ITooltip tooltip, String key, Object... args) {
        tooltip.add(Component.translatable(key, args));
    }

    /** The original read the live NetworkView from the block entity; the port resolves it through the cache. */
    static SccNetworkView network(BlockEntity entity) {
        return entity == null || entity.getLevel() == null
                ? null : SccNetworkCache.view(entity.getLevel(), entity.getBlockPos());
    }

    static void writeNetwork(CompoundTag data, SccNetworkView view) {
        if (view == null) return;
        data.putInt("nodes", view.nodeCount());
        data.putBoolean("online", view.online());
        data.putString("why", view.offlineReason());
    }

    static void showNetwork(ITooltip tooltip, CompoundTag data) {
        line(tooltip, "scc.jade.network.nodes", JadeText.shortNumber(data.getInt("nodes")));
        if (data.getBoolean("online")) {
            line(tooltip, "scc.jade.network.online");
        } else {
            String why = data.getString("why");
            line(tooltip, "scc.jade.network.offline",
                    Component.translatable("scc.jade.reason." + (why.isEmpty() ? "unknown" : why)));
        }
    }
}
