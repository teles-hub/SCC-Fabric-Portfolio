package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.Set;

/**
 * Order-book request, matching the SCC 1.6.5 {@code OrderBookPayload} contract:
 * a terminal position, an operation name and a {@link CompoundTag} whose keys
 * depend on the operation.
 *
 * <p>Original operations and their tag keys:</p>
 * <ul>
 *   <li>{@code open} - no keys;</li>
 *   <li>{@code save} - {@code id/name/topup/lines} (an order list, see {@code OrderBook.OrderList});</li>
 *   <li>{@code delete} - {@code id};</li>
 *   <li>{@code watch} - {@code k/on};</li>
 *   <li>{@code watchcfg} - {@code k/alarm/min/stall};</li>
 *   <li>{@code order} - {@code plans/name/skipped}. This port also accepts
 *       {@code list} with the id of a saved order list, because its client
 *       planner is server-authoritative;</li>
 *   <li>{@code clipboard} - {@code name};</li>
 *   <li>{@code blueprint} - no keys.</li>
 * </ul>
 *
 * <p>The original NeoForge codec was a composite of {@code BlockPos},
 * {@code stringUtf8(32)} and {@code COMPOUND_TAG}; the manual codec below is
 * the same wire format adapted to the port's payload convention.</p>
 */
public record OrderBookPayload(BlockPos pos, String op, CompoundTag data) implements CustomPacketPayload {
    public static final int MAX_OP = 32;
    public static final Set<String> OPS = Set.of(
            "open", "save", "delete", "watch", "watchcfg", "order", "clipboard", "blueprint");
    public static final Type<OrderBookPayload> TYPE = new Type<>(SuperCoolCalculator.id("order_book"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OrderBookPayload> STREAM_CODEC =
            StreamCodec.of(OrderBookPayload::encode, OrderBookPayload::decode);

    public OrderBookPayload {
        if (pos == null) throw new IllegalArgumentException("Missing terminal position");
        if (op == null || !OPS.contains(op)) throw new IllegalArgumentException("Unsupported order-book operation");
        data = data == null ? new CompoundTag() : data.copy();
    }

    private static void encode(RegistryFriendlyByteBuf buffer, OrderBookPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeUtf(payload.op(), MAX_OP);
        buffer.writeNbt(payload.data());
    }

    private static OrderBookPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        String op = buffer.readUtf(MAX_OP);
        CompoundTag data = buffer.readNbt();
        if (data == null) throw new IllegalArgumentException("Missing order-book data");
        return new OrderBookPayload(pos, op, data);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
