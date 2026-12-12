package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Original {@code ConnectorFilterPayload}, used by the connector and quarry
 * filter editors: one filter slot (-1 = blacklist flag) of the card at
 * {@code pos}.
 */
public record ConnectorFilterPayload(BlockPos pos, int slot, String value) implements CustomPacketPayload {
    public static final int MAX_VALUE_CHARS = 200;

    public static final Type<ConnectorFilterPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("connector_filter"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ConnectorFilterPayload> STREAM_CODEC =
            StreamCodec.of(ConnectorFilterPayload::encode, ConnectorFilterPayload::decode);

    public ConnectorFilterPayload {
        value = value == null ? "" : value;
        if (value.length() > MAX_VALUE_CHARS) value = value.substring(0, MAX_VALUE_CHARS);
    }

    private static void encode(RegistryFriendlyByteBuf buffer, ConnectorFilterPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeVarInt(payload.slot());
        buffer.writeUtf(payload.value(), MAX_VALUE_CHARS);
    }

    private static ConnectorFilterPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        int slot = buffer.readVarInt();
        if (slot < -1 || slot > 27) {
            throw new IllegalArgumentException("connector filter: slot " + slot);
        }
        return new ConnectorFilterPayload(pos, slot, buffer.readUtf(MAX_VALUE_CHARS));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
