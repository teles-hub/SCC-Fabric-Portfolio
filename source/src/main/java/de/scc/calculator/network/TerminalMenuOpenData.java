package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Position, dimension, session kind and persisted grid geometry for a terminal menu. */
public record TerminalMenuOpenData(BlockPos pos, ResourceKey<Level> dimension, boolean wireless,
                                   boolean wirelessCrafting, int rows, int cols) {
    public TerminalMenuOpenData(BlockPos pos, ResourceKey<Level> dimension, boolean wireless,
                                boolean wirelessCrafting) {
        this(pos, dimension, wireless, wirelessCrafting,
                SccTerminalLayouts.DEFAULT_ROWS, SccTerminalLayouts.DEFAULT_COLS);
    }

    public TerminalMenuOpenData(BlockPos pos, ResourceKey<Level> dimension, boolean wireless) {
        this(pos, dimension, wireless, false);
    }

    /** Reuses the validated opening data with the requesting player's persisted grid geometry. */
    public TerminalMenuOpenData withLayout(int rows, int cols) {
        return new TerminalMenuOpenData(pos, dimension, wireless, wirelessCrafting, rows, cols);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, TerminalMenuOpenData> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, value) -> {
                        buffer.writeBlockPos(value.pos());
                        buffer.writeResourceLocation(value.dimension().location());
                        buffer.writeBoolean(value.wireless());
                        buffer.writeBoolean(value.wirelessCrafting());
                        buffer.writeVarInt(value.rows());
                        buffer.writeVarInt(value.cols());
                    },
                    buffer -> new TerminalMenuOpenData(
                            buffer.readBlockPos(),
                            ResourceKey.create(Registries.DIMENSION, buffer.readResourceLocation()),
                            buffer.readBoolean(),
                            buffer.readBoolean(),
                            buffer.readVarInt(),
                            buffer.readVarInt()));

    public TerminalMenuOpenData {
        if (pos == null || dimension == null) {
            throw new IllegalArgumentException("Terminal menu opening data requires position and dimension");
        }
        pos = pos.immutable();
        rows = wirelessCrafting
                ? SccTerminalLayouts.clampCraftingRows(rows)
                : SccTerminalLayouts.clampRows(rows);
        cols = SccTerminalLayouts.clampCols(cols);
    }
}
