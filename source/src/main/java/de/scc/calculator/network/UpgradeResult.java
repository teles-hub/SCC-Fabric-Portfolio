package de.scc.calculator.network;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Encoded outcome of a network upgrade: {@code kind|tier|reached|target|stone|missing}.
 * Ported from the original so the terminal and the preview panel share one format.
 */
public final class UpgradeResult {
    public static final String DONE = "done";
    public static final String NOCRAFT = "nocraft";
    public static final String NOPLANNER = "noplanner";
    public static final String FAILED = "failed";

    private UpgradeResult() {
    }

    public static String encode(String kind, SccTier tier, int reached, int total,
                                String stone, String missing) {
        return kind + "|" + tier.id() + "|" + reached + "|" + total + "|"
                + (stone == null ? "" : stone) + "|" + (missing == null ? "" : missing);
    }

    public static String kind(@Nullable String encoded) {
        if (encoded == null || encoded.isEmpty()) return "";
        int separator = encoded.indexOf('|');
        return separator < 0 ? "" : encoded.substring(0, separator);
    }

    public static Component message(@Nullable String encoded) {
        String[] parts = encoded == null ? new String[0] : encoded.split("\\|", 6);
        if (parts.length < 4) return Component.empty();
        MutableComponent tier = Component.translatable("scc.tier." + parts[1]);
        int reached = number(parts[2]);
        int total = number(parts[3]);
        Component stone = stoneName(parts.length > 4 ? parts[4] : "");
        if (DONE.equals(parts[0])) {
            return reached >= total
                    ? Component.translatable("scc.msg.upgrade.net.done", reached, tier)
                    : Component.translatable("scc.msg.upgrade.net.done.rest", reached, total, tier, total - reached);
        }
        MutableComponent result = Component.translatable(
                "scc.msg.upgrade.net.halt." + parts[0], reached, total, tier, stone);
        Component missing = parts.length > 5 ? missingText(parts[5]) : null;
        if (missing != null) {
            result.append(" ").append(Component.translatable("scc.msg.upgrade.net.halt.missing", missing));
        }
        return result;
    }

    public static Component brief(@Nullable String encoded) {
        String[] parts = encoded == null ? new String[0] : encoded.split("\\|", 6);
        if (parts.length < 4) return Component.empty();
        MutableComponent tier = Component.translatable("scc.tier." + parts[1]);
        return Component.translatable(
                DONE.equals(parts[0]) ? "scc.gui.controller.upgrade.last.done"
                        : "scc.gui.controller.upgrade.last.halt",
                number(parts[2]), number(parts[3]), tier);
    }

    private static int number(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static Component stoneName(String encoded) {
        ResourceLocation id = encoded.isEmpty() ? null : ResourceLocation.tryParse(encoded);
        Item item = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
        return item == Items.AIR ? Component.literal("?") : item.getDescription();
    }

    @Nullable
    public static Component missingText(@Nullable String encoded) {
        if (encoded == null || encoded.isEmpty()) return null;
        MutableComponent result = Component.empty();
        int count = 0;
        for (String part : encoded.split(",")) {
            if (part.startsWith("@")) continue;
            int separator = part.lastIndexOf('*');
            if (separator <= 0) continue;
            ResourceLocation id = ResourceLocation.tryParse(part.substring(0, separator));
            if (id == null) continue;
            Item item = BuiltInRegistries.ITEM.get(id);
            if (item == Items.AIR) continue;
            long amount;
            try {
                amount = Long.parseLong(part.substring(separator + 1));
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (count++ > 0) result.append(", ");
            result.append(String.format(Locale.ROOT, "%,d", amount)).append("× ")
                    .append(item.getDescription());
        }
        return count == 0 ? null : result;
    }
}
