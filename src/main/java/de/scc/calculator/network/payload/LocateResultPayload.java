package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Server reply for a locate request, matching the SCC 1.6.5
 * {@code LocateResultPayload} contract: the search key, the total found, the
 * number of places and one entry per place (dimension, position, count, block).
 *
 * <p>The original {@code handle(IPayloadContext)} only dispatched to
 * {@link #clientHandler} on the client. In Fabric the S2C receiver registered in
 * {@code PlatformNetworkClient} does that dispatch, so the payload keeps the
 * same mutable consumer and no NeoForge context type.</p>
 */
public record LocateResultPayload(String key, long total, int places, List<String> dims,
                                  List<BlockPos> positions, List<Long> counts, List<String> blocks)
        implements CustomPacketPayload {
    public static final Type<LocateResultPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("locate_result"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LocateResultPayload> STREAM_CODEC =
            StreamCodec.of(LocateResultPayload::encode, LocateResultPayload::decode);
    public static Consumer<LocateResultPayload> clientHandler = payload -> { };

    private static void encode(RegistryFriendlyByteBuf buffer, LocateResultPayload payload) {
        buffer.writeUtf(payload.key(), 4096);
        buffer.writeVarLong(payload.total());
        buffer.writeVarInt(payload.places());
        buffer.writeVarInt(payload.positions().size());

        for (int index = 0; index < payload.positions().size(); index++) {
            buffer.writeUtf(payload.dims().get(index), 256);
            buffer.writeBlockPos(payload.positions().get(index));
            buffer.writeVarLong(payload.counts().get(index));
            buffer.writeUtf(payload.blocks().get(index), 256);
        }
    }

    private static LocateResultPayload decode(RegistryFriendlyByteBuf buffer) {
        String key = buffer.readUtf(4096);
        long total = buffer.readVarLong();
        int places = buffer.readVarInt();
        int declared = buffer.readVarInt();
        // The original caps the reply at 64 entries; a negative count is
        // malformed and would otherwise fail inside ArrayList's constructor.
        if (declared < 0) throw new IllegalArgumentException("locate result: " + declared + " entries");
        int entries = Math.min(declared, 64);
        List<String> dims = new ArrayList<>(entries);
        List<BlockPos> positions = new ArrayList<>(entries);
        List<Long> counts = new ArrayList<>(entries);
        List<String> blocks = new ArrayList<>(entries);

        for (int index = 0; index < entries; index++) {
            dims.add(buffer.readUtf(256));
            positions.add(buffer.readBlockPos());
            counts.add(buffer.readVarLong());
            blocks.add(buffer.readUtf(256));
        }

        return new LocateResultPayload(key, total, places, dims, positions, counts, blocks);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
