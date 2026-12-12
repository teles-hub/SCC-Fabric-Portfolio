package de.scc.calculator.network;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;

import java.util.List;

/** Functional identity and surcharge metadata for Star Quarry module cards. */
public final class QuarryCardItem extends Item {
    public static final String FILTER_KEY = "QuarryFilter";
    private final Kind kind;

    public QuarryCardItem(Kind kind, Properties properties) {
        super(properties);
        if (kind == null) throw new IllegalArgumentException("Quarry card kind cannot be null");
        this.kind = kind;
    }

    public Kind kind() { return kind; }

    /** Reads the 9-slot quarry filter stored on the card. */
    public static ItemFilter filterOf(ItemStack stack) {
        ItemFilter filter = new ItemFilter();
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null) filter.load(data.copyTag().getCompound(FILTER_KEY));
        return filter;
    }

    /** Writes the quarry filter back, dropping the component when the filter is empty. */
    public static void writeFilter(ItemStack stack, ItemFilter filter) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        CompoundTag saved = new CompoundTag();
        filter.save(saved);
        if (filter.isEmpty() && !filter.blacklist()) {
            tag.remove(FILTER_KEY);
        } else {
            tag.put(FILTER_KEY, saved);
        }
        if (tag.isEmpty()) {
            stack.remove(DataComponents.CUSTOM_DATA);
        } else {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("scc.tip.quarry_card." + kind.id()).withStyle(ChatFormatting.GRAY));
        if (kind == Kind.FILTER) {
            ItemFilter filter = filterOf(stack);
            int filled = 0;
            for (int slot = 0; slot < filter.size(); slot++) {
                String entry = filter.entry(slot);
                if (entry == null) continue;
                filled++;
                String tag = ItemFilter.tagOf(entry);
                Item icon = ItemFilter.iconOf(entry);
                tooltip.add(Component.literal(" " + (tag != null ? "#" + tag
                        : (icon == null ? entry : new ItemStack(icon).getHoverName().getString())))
                        .withStyle(ChatFormatting.AQUA));
            }
            tooltip.add(Component.translatable(filled == 0 ? "scc.tip.quarry_card.filter.empty"
                            : (filter.blacklist() ? "scc.tip.quarry_card.filter.black"
                            : "scc.tip.quarry_card.filter.white"))
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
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
        SMELT("smelt", 25),
        ORBITAL("orbital", 0),
        FILTER("filter", 10);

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
