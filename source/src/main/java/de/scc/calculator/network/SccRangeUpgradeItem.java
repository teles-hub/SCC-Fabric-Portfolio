package de.scc.calculator.network;

import de.scc.calculator.registry.SccItems;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * One of the three reach upgrades shared by the Network Antenna and the
 * Wireless Transmitter: range (+32 blocks), infinite range (whole dimension)
 * and dimensional (every dimension).
 *
 * <p>The two unique upgrades are single items (see {@code SccItems}), exactly
 * like the original mod. Applying one is always a single action - the blocks
 * that accept them go through {@link SccUpgradeGuard} so a held right button
 * cannot install the whole track at once.</p>
 */
public final class SccRangeUpgradeItem extends Item {
    public enum Kind {
        RANGE("range_upgrade"),
        INFINITE("infinite_range_upgrade"),
        DIMENSIONAL("dimensional_upgrade");

        private final String id;

        Kind(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        /** Resolved lazily: the registry holders are created around these items. */
        @Nullable
        public Item item() {
            return switch (this) {
                case RANGE -> SccItems.RANGE_UPGRADE.get();
                case INFINITE -> SccItems.INFINITE_RANGE_UPGRADE.get();
                case DIMENSIONAL -> SccItems.DIMENSIONAL_UPGRADE.get();
            };
        }
    }

    private final Kind kind;

    public SccRangeUpgradeItem(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    /** Upgrade item of an antenna/transmitter slot (0 range, 1 infinite, 2 dimensional). */
    @Nullable
    public static Item itemFor(int slot) {
        Kind[] kinds = Kind.values();
        return slot >= 0 && slot < kinds.length ? kinds[slot].item() : null;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("scc.tip." + kind.id()).withStyle(ChatFormatting.GRAY));
    }
}
