package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client request for the bounded terminal grid snapshot.
 *
 * <p>{@code baseRevision} is the revision of the complete snapshot the client
 * already holds for this position, or {@code 0} for a full request. The server
 * answers with a delta only when it still has that exact base.</p>
 */
public record TerminalSnapshotRequestPayload(BlockPos pos, int baseRevision) implements CustomPacketPayload {
    public static final Type<TerminalSnapshotRequestPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("terminal_snapshot_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TerminalSnapshotRequestPayload> STREAM_CODEC =
            StreamCodec.of(TerminalSnapshotRequestPayload::encode,
                    TerminalSnapshotRequestPayload::decode);

    public TerminalSnapshotRequestPayload {
        baseRevision = Math.max(0, baseRevision);
    }

    /** Full request: no base snapshot. */
    public TerminalSnapshotRequestPayload(BlockPos pos) {
        this(pos, 0);
    }

    private static void encode(RegistryFriendlyByteBuf buffer, TerminalSnapshotRequestPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeVarInt(payload.baseRevision());
    }

    private static TerminalSnapshotRequestPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        if (pos == null) throw new IllegalArgumentException("Terminal snapshot request requires a position");
        int baseRevision = Math.max(0, buffer.readVarInt());
        return new TerminalSnapshotRequestPayload(pos, baseRevision);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
