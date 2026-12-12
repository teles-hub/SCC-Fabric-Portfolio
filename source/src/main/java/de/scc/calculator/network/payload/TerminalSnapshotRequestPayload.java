package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client request for the bounded terminal grid snapshot. */
public record TerminalSnapshotRequestPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<TerminalSnapshotRequestPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("terminal_snapshot_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TerminalSnapshotRequestPayload> STREAM_CODEC =
            StreamCodec.of(TerminalSnapshotRequestPayload::encode,
                    TerminalSnapshotRequestPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buffer, TerminalSnapshotRequestPayload payload) {
        buffer.writeBlockPos(payload.pos());
    }

    private static TerminalSnapshotRequestPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        if (pos == null) throw new IllegalArgumentException("Terminal snapshot request requires a position");
        return new TerminalSnapshotRequestPayload(pos);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
