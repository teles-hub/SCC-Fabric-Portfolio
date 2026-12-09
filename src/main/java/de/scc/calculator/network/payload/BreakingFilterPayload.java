package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.ItemFilter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client-to-server edit of one Breaking Calculator filter slot; an empty entry clears it. */
public record BreakingFilterPayload(BlockPos pos, int slot, String entry) implements CustomPacketPayload {
    public static final Type<BreakingFilterPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("breaking_filter"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BreakingFilterPayload> STREAM_CODEC =
            StreamCodec.of(BreakingFilterPayload::encode, BreakingFilterPayload::decode);

    public BreakingFilterPayload {
        entry = entry == null ? "" : entry;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, BreakingFilterPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeVarInt(payload.slot());
        buffer.writeUtf(payload.entry(), ItemFilter.MAX_LENGTH);
    }

    private static BreakingFilterPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        int slot = buffer.readVarInt();
        if (slot < 0 || slot >= 27) throw new IllegalArgumentException("Invalid breaking filter slot");
        String entry = buffer.readUtf(ItemFilter.MAX_LENGTH);
        if (entry.length() > ItemFilter.MAX_LENGTH) throw new IllegalArgumentException("Breaking filter entry too long");
        return new BreakingFilterPayload(pos, slot, entry);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
