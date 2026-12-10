package de.scc.calculator.compat.jade;

import de.scc.calculator.calc.StackKey;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

final class JadeText {
    private JadeText() {
    }

    static String shortNumber(long value) {
        if (value < 0L) {
            return String.valueOf(value);
        } else if (value < 1000L) {
            return String.valueOf(value);
        } else if (value < 1000000L) {
            return value / 1000L + "K";
        } else {
            return value < 1000000000L ? value / 1000000L + "M" : value / 1000000000L + "B";
        }
    }

    static int percent(long value, long max) {
        return max <= 0L ? 0 : (int) Math.min(100L, Math.max(0L, Math.round(value * 100.0 / max)));
    }

    static String rate(long hundredths) {
        return hundredths % 100L == 0L
                ? String.valueOf(hundredths / 100L)
                : String.format(Locale.ROOT, "%.2f", hundredths / 100.0);
    }

    @Nullable
    static Component item(String encoded) {
        if (encoded == null || encoded.isEmpty()) return null;
        StackKey key = StackKey.decode(encoded);
        if (key == null) return null;
        try {
            return key.display().getHoverName();
        } catch (Throwable error) {
            return Component.literal(encoded);
        }
    }

    static Component block(String descriptionId) {
        return descriptionId != null && !descriptionId.isEmpty()
                ? Component.translatable(descriptionId) : Component.empty();
    }

    static Component machine(String id) {
        if (id == null || id.isEmpty()) return Component.empty();
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location != null) {
            Block block = BuiltInRegistries.BLOCK.get(location);
            if (block != null && block != Blocks.AIR) return block.getName();
        }
        return Component.literal(id);
    }
}
