package de.scc.calculator.compat.jade;

import de.scc.calculator.network.SccCableBusBlockEntity;
import de.scc.calculator.network.SccNetworkBlockEntity;
import de.scc.calculator.network.SccParts;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

import java.util.List;

final class CableBusProvider extends SccJadeProvider {
    private final SccJadeProvider cable;
    private final SccJadeProvider processor;
    private final SccJadeProvider terminal;
    private final SccJadeProvider transfer;
    private final SccJadeProvider security;
    private final SccJadeProvider connector;
    private final SccJadeProvider emitter;

    CableBusProvider(SccJadeProvider cable, SccJadeProvider processor, SccJadeProvider terminal,
                     SccJadeProvider transfer, SccJadeProvider security, SccJadeProvider connector,
                     SccJadeProvider emitter) {
        super("cable_bus");
        this.cable = cable;
        this.processor = processor;
        this.terminal = terminal;
        this.transfer = transfer;
        this.security = security;
        this.connector = connector;
        this.emitter = emitter;
    }

    @Nullable
    private SccJadeProvider forPart(@Nullable BlockEntity part) {
        if (part == null) return cable;
        if (part instanceof de.scc.calculator.network.ProcessingCalculatorBlockEntity) return processor;
        if (part instanceof de.scc.calculator.network.SccTerminalBlockEntity) return terminal;
        if (part instanceof de.scc.calculator.network.TransferCalculatorBlockEntity) return transfer;
        if (part instanceof de.scc.calculator.network.SecurityTerminalBlockEntity) return security;
        if (part instanceof de.scc.calculator.network.SccStorageConnectorBlockEntity) return connector;
        return part instanceof de.scc.calculator.network.SccRedstoneEmitterBlockEntity ? emitter : null;
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (!(entity instanceof SccCableBusBlockEntity bus)) return;
        BlockEntity part = SccParts.at(accessor.getLevel(), accessor.getPosition(), accessor.getHitResult());
        SccJadeProvider provider = forPart(part);
        if (provider == null) return;
        CompoundTag inner = new CompoundTag();
        if (part instanceof SccNetworkBlockEntity network) {
            if (!network.label().isEmpty()) inner.putString("sccLabel", network.label());
            data.putString("part", String.valueOf(BuiltInRegistries.BLOCK.getKey(network.getBlockState().getBlock())));
        }
        provider.collect(inner, part == null ? bus : part, accessor);
        data.putString("who", provider.key());
        data.put("inner", inner);
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        String partId = data.getString("part");
        if (!partId.isEmpty()) {
            ResourceLocation id = ResourceLocation.tryParse(partId);
            if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) {
                tooltip.add(BuiltInRegistries.BLOCK.get(id).getName());
            }
        }
        String who = data.getString("who");
        CompoundTag inner = data.getCompound("inner");
        for (SccJadeProvider provider : List.of(cable, processor, terminal, transfer, security, connector, emitter)) {
            if (!provider.key().equals(who)) continue;
            String label = inner.getString("sccLabel");
            if (!label.isEmpty()) line(tooltip, "scc.jade.label", label);
            provider.show(tooltip, inner, accessor);
            return;
        }
    }
}
