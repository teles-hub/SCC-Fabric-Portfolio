package de.scc.calculator.compat.jade;

import de.scc.calculator.network.SccStorageBlockEntity;
import de.scc.calculator.network.SccStorageConnectorBlockEntity;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class StorageConnectorProvider extends SccJadeProvider {
    StorageConnectorProvider() {
        super("storage_connector");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof SccStorageConnectorBlockEntity connector
                && !(entity instanceof SccStorageBlockEntity)) {
            BlockState front = connector.getLevel() == null ? null
                    : connector.getLevel().getBlockState(connector.getBlockPos().relative(connector.facing()));
            data.putBoolean("linked",
                    connector.hasItemEndpoint() || connector.hasFluidEndpoint() || connector.hasEnergyEndpoint());
            if (front != null && !front.isAir()) {
                data.putString("front", front.getBlock().getDescriptionId());
            }
            writeShared(data, connector);
            data.putInt("voided", (int) Math.min(Integer.MAX_VALUE, connector.voidedItems()));
            if (connector.filterReads() && !connector.filterEmpty()) data.putBoolean("partition", true);
        }
    }

    static void writeShared(CompoundTag data, SccStorageConnectorBlockEntity connector) {
        data.putInt("prio", connector.priority());
        data.putString("flow", connector.flow().name().toLowerCase(Locale.ROOT));
        if (!connector.filterEmpty()) data.putBoolean("blacklist", connector.blacklist());
    }

    static void writeShared(CompoundTag data, SccStorageBlockEntity storage) {
        writeShared(data, (SccStorageConnectorBlockEntity) storage);
        long[] usage = storage.slotUsage();
        data.putLong("used", usage[0]);
        data.putLong("slots", usage[1]);

        int kinds = storage.storage().itemSummary(Integer.MAX_VALUE).size();
        if (storage.isFluid()) kinds += storage.storage().fluids().usedTanks();
        Map<String, Long> chemicals = new LinkedHashMap<>();
        storage.storage().collectChemicals(chemicals);
        kinds += chemicals.size();
        data.putInt("kinds", kinds);

        long sourceCapacity = storage.storage().source().capacity();
        if (sourceCapacity > 0L) {
            data.putLong("source", storage.storage().source().stored());
            data.putLong("sourcecap", sourceCapacity);
        }
        long soulCapacity = storage.storage().souls().capacity();
        if (soulCapacity > 0L) {
            data.putLong("souls", storage.storage().souls().stored());
            data.putLong("soulcap", soulCapacity);
        }
        if (!chemicals.isEmpty()) {
            long total = 0L;
            for (long amount : chemicals.values()) total += amount;
            data.putInt("chemkinds", chemicals.size());
            data.putLong("chem", total);
            if (chemicals.size() == 1) data.putString("chemname", chemicals.keySet().iterator().next());
        }
    }

    static void showShared(ITooltip tooltip, CompoundTag data) {
        long slots = data.getLong("slots");
        int kinds = data.getInt("kinds");
        if (slots > 0L) {
            line(tooltip, "scc.jade.connector.kinds", kinds,
                    JadeText.shortNumber(data.getLong("used")), JadeText.shortNumber(slots));
        } else if (kinds > 0) {
            line(tooltip, "scc.jade.connector.kinds.only", kinds);
        }
        line(tooltip, "scc.jade.connector.flow",
                Component.translatable("scc.gui.connector.flow." + data.getString("flow")));
        line(tooltip, "scc.gui.connector.priority", data.getInt("prio"));
        if (data.contains("chem")) {
            if (data.contains("chemname")) {
                line(tooltip, "scc.jade.connector.chemical.one",
                        data.getString("chemname"), JadeText.shortNumber(data.getLong("chem")));
            } else {
                line(tooltip, "scc.jade.connector.chemical",
                        data.getInt("chemkinds"), JadeText.shortNumber(data.getLong("chem")));
            }
        }
        if (data.contains("source")) {
            line(tooltip, "scc.jade.connector.source",
                    JadeText.shortNumber(data.getLong("source")),
                    JadeText.shortNumber(data.getLong("sourcecap")));
        }
        if (data.contains("souls")) {
            line(tooltip, "scc.jade.connector.souls",
                    JadeText.shortNumber(data.getLong("souls")),
                    JadeText.shortNumber(data.getLong("soulcap")));
        }
        if (data.contains("blacklist")) {
            line(tooltip, "scc.jade.connector.filter",
                    Component.translatable(data.getBoolean("blacklist")
                            ? "scc.gui.transfer.blacklist" : "scc.gui.transfer.whitelist"));
        }
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        line(tooltip, "scc.jade.connector.target",
                data.contains("front")
                        ? JadeText.block(data.getString("front"))
                        : Component.translatable("scc.jade.connector.none"));
        if (!data.getBoolean("linked")) line(tooltip, "scc.jade.connector.nostore");
        if (data.getBoolean("partition")) line(tooltip, "scc.jade.connector.partition");
        showShared(tooltip, data);
        int voided = data.getInt("voided");
        if (voided > 0) line(tooltip, "scc.jade.connector.voids", voided);
    }
}
