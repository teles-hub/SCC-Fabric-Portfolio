package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server-to-client request to open the SCC Manual at a chapter/head anchor,
 * ported from SCC 1.6.5 {@code GuideOpenPayload}. The original registered it
 * with {@code playToClient}; the Fabric port registers it with
 * {@code PlatformNetwork.registerS2C} and handles it in
 * {@code PlatformNetworkClient}.
 */
public record GuideOpenPayload(String chapter, String head) implements CustomPacketPayload {

    public static final Type<GuideOpenPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("guide_open"));
    public static final StreamCodec<RegistryFriendlyByteBuf, GuideOpenPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.stringUtf8(64), GuideOpenPayload::chapter,
                    ByteBufCodecs.stringUtf8(64), GuideOpenPayload::head,
                    GuideOpenPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
