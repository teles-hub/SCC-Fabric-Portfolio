package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Order-book snapshot, matching the SCC 1.6.5 {@code OrderBookSyncPayload}
 * contract: the terminal position plus one {@link CompoundTag}.
 *
 * <p>The tag carries {@code lists} (the persisted order lists), {@code watch}
 * (client view of watched stacks, omitted for save/delete/clipboard/blueprint),
 * {@code tpm} (ticks per minute), {@code select} (id to select after a save),
 * {@code nocontroller} and {@code clip} (clipboard/blueprint reply).</p>
 */
public record OrderBookSyncPayload(BlockPos pos, CompoundTag data) implements CustomPacketPayload {
    public static final Type<OrderBookSyncPayload> TYPE = new Type<>(SuperCoolCalculator.id("order_book_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OrderBookSyncPayload> STREAM_CODEC =
            StreamCodec.of(OrderBookSyncPayload::encode, OrderBookSyncPayload::decode);

    public OrderBookSyncPayload {
        if (pos == null) throw new IllegalArgumentException("Missing terminal position");
        data = data == null ? new CompoundTag() : data.copy();
    }

    private static void encode(RegistryFriendlyByteBuf buffer, OrderBookSyncPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeNbt(payload.data());
    }

    private static OrderBookSyncPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        CompoundTag data = buffer.readNbt();
        if (data == null) throw new IllegalArgumentException("Missing order-book snapshot");
        return new OrderBookSyncPayload(pos, data);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
