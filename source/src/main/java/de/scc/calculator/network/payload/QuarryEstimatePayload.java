package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * Bounded quarry ore-estimate view. The server samples the work area and sends
 * this to players tracking the quarry (the original synced its block entity
 * NBT); the screen lists the entries and the unknown/sampled hints.
 */
public record QuarryEstimatePayload(
        BlockPos pos, boolean done, int step, int unknown,
        List<String> ores, List<Integer> counts
) implements CustomPacketPayload {
    public static final int MAX_ORES = 256;
    public static final int MAX_ID_CHARS = 256;

    public static final Type<QuarryEstimatePayload> TYPE =
            new Type<>(SuperCoolCalculator.id("quarry_estimate"));
    public static final StreamCodec<RegistryFriendlyByteBuf, QuarryEstimatePayload> STREAM_CODEC =
            StreamCodec.of(QuarryEstimatePayload::encode, QuarryEstimatePayload::decode);

    public QuarryEstimatePayload {
        step = Math.max(1, step);
        unknown = Math.max(0, unknown);
        ores = ores == null ? List.of() : List.copyOf(ores);
        counts = counts == null ? List.of() : List.copyOf(counts);
    }

    private static void encode(RegistryFriendlyByteBuf buffer, QuarryEstimatePayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeBoolean(payload.done());
        buffer.writeVarInt(payload.step());
        buffer.writeVarInt(payload.unknown());
        int size = Math.min(payload.ores().size(), MAX_ORES);
        buffer.writeVarInt(size);
        for (int index = 0; index < size; index++) {
            buffer.writeUtf(payload.ores().get(index), MAX_ID_CHARS);
            buffer.writeVarInt(Math.max(0, index < payload.counts().size() ? payload.counts().get(index) : 0));
        }
    }

    private static QuarryEstimatePayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        boolean done = buffer.readBoolean();
        int step = buffer.readVarInt();
        int unknown = buffer.readVarInt();
        int size = buffer.readVarInt();
        if (size < 0 || size > MAX_ORES) {
            throw new IllegalArgumentException("quarry estimate: " + size + " entries");
        }
        List<String> ores = new ArrayList<>(size);
        List<Integer> counts = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            ores.add(buffer.readUtf(MAX_ID_CHARS));
            counts.add(buffer.readVarInt());
        }
        return new QuarryEstimatePayload(pos, done, step, unknown, ores, counts);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
