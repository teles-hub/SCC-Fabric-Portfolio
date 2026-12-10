package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Stock-history request/reply, matching the SCC 1.6.5
 * {@code StockHistoryPayload} contract.
 *
 * <p>The client sends {@link #ask(String)} with an encoded {@code StackKey}; the
 * server answers with the current count, the per-hour rate, the sampling
 * window and the fine/coarse series. The original registered this payload
 * bidirectionally, so the port registers it as both C2S and S2C. Only the last
 * {@value #MAX_POINTS} points of each series travel on the wire.</p>
 */
public record StockHistoryPayload(String key, long count, long rate, int sampleTicks,
                                  long[] fine, long[] coarse) implements CustomPacketPayload {
    public static final int MAX_KEY_CHARS = 1024;
    public static final Type<StockHistoryPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("stock_history"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StockHistoryPayload> STREAM_CODEC =
            StreamCodec.of(StockHistoryPayload::encode, StockHistoryPayload::decode);
    private static final int MAX_POINTS = 256;

    private static void encode(RegistryFriendlyByteBuf buffer, StockHistoryPayload payload) {
        buffer.writeUtf(payload.key(), MAX_KEY_CHARS);
        buffer.writeVarLong(payload.count());
        buffer.writeLong(payload.rate());
        buffer.writeVarInt(payload.sampleTicks());
        writeLongs(buffer, payload.fine());
        writeLongs(buffer, payload.coarse());
    }

    private static StockHistoryPayload decode(RegistryFriendlyByteBuf buffer) {
        String key = buffer.readUtf(MAX_KEY_CHARS);
        long count = buffer.readVarLong();
        long rate = buffer.readLong();
        int sampleTicks = buffer.readVarInt();
        long[] fine = readLongs(buffer);
        long[] coarse = readLongs(buffer);
        if (sampleTicks < 0) {
            throw new IllegalArgumentException("stock history: " + sampleTicks + " sample ticks");
        }
        return new StockHistoryPayload(key, count, rate, sampleTicks, fine, coarse);
    }

    private static void writeLongs(RegistryFriendlyByteBuf buffer, long[] values) {
        int points = Math.min(values.length, MAX_POINTS);
        buffer.writeVarInt(points);
        for (int index = values.length - points; index < values.length; index++) {
            buffer.writeLong(values[index]);
        }
    }

    private static long[] readLongs(RegistryFriendlyByteBuf buffer) {
        int points = buffer.readVarInt();
        if (points < 0 || points > MAX_POINTS) {
            throw new IllegalArgumentException("stock history: " + points + " points");
        }
        long[] values = new long[points];
        for (int index = 0; index < points; index++) {
            values[index] = buffer.readLong();
        }
        return values;
    }

    public static StockHistoryPayload ask(String key) {
        return new StockHistoryPayload(key, 0L, 0L, 0, new long[0], new long[0]);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
