package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.BlockGetter;
import org.jetbrains.annotations.Nullable;

/** Player-visible names of network parts, falling back to a translation key. */
public final class SccLabels {
    private SccLabels() {
    }

    public static Component title(@Nullable BlockGetter level, @Nullable BlockPos pos, String fallbackKey) {
        String label = labelAt(level, pos);
        return label.isEmpty() ? Component.translatable(fallbackKey) : Component.literal(label);
    }

    public static Component title(@Nullable BlockGetter level, @Nullable BlockPos pos, int side, String fallbackKey) {
        String label = level != null && pos != null
                ? (SccParts.at(level, pos, side) instanceof SccNetworkBlockEntity entity ? entity.label() : "")
                : "";
        return label.isEmpty() ? Component.translatable(fallbackKey) : Component.literal(label);
    }

    public static String labelAt(@Nullable BlockGetter level, @Nullable BlockPos pos) {
        if (level != null && pos != null) {
            return level.getBlockEntity(pos) instanceof SccNetworkBlockEntity entity ? entity.label() : "";
        }
        return "";
    }
}
