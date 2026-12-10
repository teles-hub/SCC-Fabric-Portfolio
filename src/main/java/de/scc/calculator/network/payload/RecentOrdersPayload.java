package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * Recent-order request/reply, matching the SCC 1.6.5 {@code RecentOrdersPayload}
 * contract.
 *
 * <p>The client sends {@link #OP_GET} to list, {@link #OP_FORGET} to drop keys and
 * {@link #OP_WISH} to announce the amount it expects next; the server answers
 * with {@link #OP_LIST}, the bounded key/amount pairs. The original registered
 * this payload bidirectionally, so the port registers it as both C2S and S2C.</p>
 *
 * <p>The original NeoForge codec was a composite of {@code VAR_INT},
 * {@code stringUtf8(1024).apply(list(10))} and
 * {@code VAR_LONG.apply(list(10))}; the manual codec below is the same wire
 * format adapted to the port's payload convention.</p>
 */
public record RecentOrdersPayload(int op, List<String> keys, List<Long> amounts)
        implements CustomPacketPayload {
    public static final int OP_GET = 0;
    public static final int OP_FORGET = 1;
    public static final int OP_LIST = 2;
    public static final int OP_WISH = 3;
    public static final int MAX_ROWS = 10;
    public static final int MAX_KEY_CHARS = 1024;
    public static final Type<RecentOrdersPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("recent_orders"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RecentOrdersPayload> STREAM_CODEC =
            StreamCodec.of(RecentOrdersPayload::encode, RecentOrdersPayload::decode);

    public RecentOrdersPayload {
        keys = keys == null ? List.of() : List.copyOf(keys);
        amounts = amounts == null ? List.of() : List.copyOf(amounts);
        if (keys.size() > MAX_ROWS || amounts.size() > MAX_ROWS) {
            throw new IllegalArgumentException("recent orders: more than " + MAX_ROWS + " rows");
        }
    }

    private static void encode(RegistryFriendlyByteBuf buffer, RecentOrdersPayload payload) {
        buffer.writeVarInt(payload.op());
        buffer.writeVarInt(payload.keys().size());
        for (String key : payload.keys()) {
            buffer.writeUtf(key, MAX_KEY_CHARS);
        }
        buffer.writeVarInt(payload.amounts().size());
        for (long amount : payload.amounts()) {
            buffer.writeVarLong(amount);
        }
    }

    private static RecentOrdersPayload decode(RegistryFriendlyByteBuf buffer) {
        int op = buffer.readVarInt();
        int keyCount = buffer.readVarInt();
        if (keyCount < 0 || keyCount > MAX_ROWS) {
            throw new IllegalArgumentException("recent orders: " + keyCount + " keys");
        }
        List<String> keys = new ArrayList<>(keyCount);
        for (int index = 0; index < keyCount; index++) {
            keys.add(buffer.readUtf(MAX_KEY_CHARS));
        }
        int amountCount = buffer.readVarInt();
        if (amountCount < 0 || amountCount > MAX_ROWS) {
            throw new IllegalArgumentException("recent orders: " + amountCount + " amounts");
        }
        List<Long> amounts = new ArrayList<>(amountCount);
        for (int index = 0; index < amountCount; index++) {
            amounts.add(buffer.readVarLong());
        }
        return new RecentOrdersPayload(op, keys, amounts);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
