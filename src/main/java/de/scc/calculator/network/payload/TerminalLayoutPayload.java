package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.SccTerminalLayouts;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client request to persist and apply a resized terminal grid layout.
 *
 * <p>The original 1.6.5 payload carries the terminal kind so the server can
 * write the storage and crafting buckets independently and reopen the matching
 * menu. The port keeps the block position as an additional validation guard.</p>
 */
public record TerminalLayoutPayload(BlockPos pos, int kind, int rows, int cols)
        implements CustomPacketPayload {
    public static final int CRAFTING = 0;
    public static final int PLAIN = 1;

    public static final Type<TerminalLayoutPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("terminal_layout"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TerminalLayoutPayload> STREAM_CODEC =
            StreamCodec.of(TerminalLayoutPayload::encode, TerminalLayoutPayload::decode);

    public TerminalLayoutPayload {
        if (kind != CRAFTING && kind != PLAIN) {
            throw new IllegalArgumentException("Invalid SCC terminal layout kind");
        }
        rows = clampRows(kind, rows);
        cols = SccTerminalLayouts.clampCols(cols);
    }

    public static int clampRows(int kind, int value) {
        return kind == CRAFTING
                ? SccTerminalLayouts.clampCraftingRows(value)
                : SccTerminalLayouts.clampRows(value);
    }

    public static int clampCols(int value) {
        return SccTerminalLayouts.clampCols(value);
    }

    private static void encode(RegistryFriendlyByteBuf buffer, TerminalLayoutPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeVarInt(payload.kind());
        buffer.writeVarInt(payload.rows());
        buffer.writeVarInt(payload.cols());
    }

    private static TerminalLayoutPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        int kind = buffer.readVarInt();
        int rows = buffer.readVarInt();
        int cols = buffer.readVarInt();
        if ((kind != CRAFTING && kind != PLAIN)
                || rows < SccTerminalLayouts.CRAFTING_MIN_ROWS
                || rows > SccTerminalLayouts.MAX_ROWS
                || cols < SccTerminalLayouts.MIN_COLS
                || cols > SccTerminalLayouts.MAX_COLS) {
            throw new IllegalArgumentException("Invalid SCC terminal layout");
        }
        if (kind == PLAIN && rows < SccTerminalLayouts.MIN_ROWS) {
            throw new IllegalArgumentException("Invalid SCC storage terminal layout");
        }
        if (kind == CRAFTING && rows > SccTerminalLayouts.CRAFTING_MAX_ROWS) {
            throw new IllegalArgumentException("Invalid SCC crafting terminal layout");
        }
        return new TerminalLayoutPayload(pos, kind, rows, cols);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
