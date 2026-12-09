package de.scc.calculator.network;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** Functional identity and surcharge metadata for Star Quarry module cards. */
public final class QuarryCardItem extends Item {
    private final Kind kind;

    public QuarryCardItem(Kind kind, Properties properties) {
        super(properties);
        if (kind == null) throw new IllegalArgumentException("Quarry card kind cannot be null");
        this.kind = kind;
    }

    public Kind kind() { return kind; }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("scc.tip.quarry_card." + kind.id()).withStyle(ChatFormatting.GRAY));
        if (kind != Kind.ORBITAL) {
            tooltip.add(Component.translatable("scc.tip.quarry_card.cost", kind.surcharge())
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    public enum Kind {
        VOID("void", 10),
        SILK("silk", 50),
        FORTUNE("fortune", 100),
        ORES("ores", 10),
        FLUIDS("fluids", 25),
        FILL("fill", 25),
        ORBITAL("orbital", 0);

        public final String id;
        public final int surcharge;

        Kind(String id, int surcharge) {
            this.id = id;
            this.surcharge = surcharge;
        }

        public String id() { return id; }
        public int surcharge() { return surcharge; }
        public String itemName() { return "quarry_card_" + id; }

        /** These cards are excluded from the shared percentage surcharge. */
        public boolean contributesSurcharge() {
            return this != FILL && this != FLUIDS && this != ORBITAL;
        }
    }
}
