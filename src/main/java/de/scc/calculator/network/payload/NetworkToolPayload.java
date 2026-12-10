package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.SccWire;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server-to-client network-tool report, ported from SCC 1.6.5.
 *
 * <p>The text keeps the original {@code <tone>|<line>} wire format through
 * {@link SccWire#TEXT}. Opening the screen is a client concern and lives in
 * {@code PlatformNetworkClient}.</p>
 */
public record NetworkToolPayload(String text) implements CustomPacketPayload {

    public static final Type<NetworkToolPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("network_tool"));
    public static final StreamCodec<RegistryFriendlyByteBuf, NetworkToolPayload> STREAM_CODEC =
            StreamCodec.composite(SccWire.TEXT, NetworkToolPayload::text, NetworkToolPayload::new);

    public NetworkToolPayload {
        text = text == null ? "" : text;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
