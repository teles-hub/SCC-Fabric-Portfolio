package de.scc.calculator.network;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * A real SCC module item. The processing modules carry the bit used by
 * {@link ProcessingCalculatorBlockEntity}; the distributor modules (FE, Source,
 * Charging) are registered for completeness but have no host in the non-combat
 * Fabric scope yet.
 */
public final class SccModuleItem extends Item {
    public enum Kind {
        ROUTING("routing_module", 1),
        SUPPLY("supply_module", 2),
        PATTERN("pattern_module", 4),
        FE("fe_module", 0),
        SOURCE("source_module", 0),
        CHARGING("charging_module", 0);

        private final String id;
        private final int bit;

        Kind(String id, int bit) {
            this.id = id;
            this.bit = bit;
        }

        public String id() { return id; }
        public int bit() { return bit; }
    }

    private final Kind kind;

    public SccModuleItem(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    public Kind kind() { return kind; }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("scc.tip." + kind.id()).withStyle(ChatFormatting.GRAY));
    }
}
