package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

/**
 * Server-to-client wireless pose update, ported from SCC 1.7.1.
 *
 * <p>The original {@code handle} enqueued {@code WirelessPoseClient.accept} on
 * the client thread through {@code IPayloadContext}. Fabric payloads are pure
 * data: register the type with
 * {@code PlatformNetwork.registerS2C(TYPE, STREAM_CODEC)} and the receiver with
 * {@code PlatformNetworkClient.handleS2C(TYPE, (payload, context) ->
 * WirelessPoseClient.accept(payload.player(), payload.kind()))} (the Fabric API
 * receiver already runs on the client thread).</p>
 *
 * <p>The original packet id {@code scc:wireless_pose} is kept.</p>
 */
public record WirelessPosePayload(UUID player, byte kind) implements CustomPacketPayload {
    public static final Type<WirelessPosePayload> TYPE =
            new Type<>(SuperCoolCalculator.id("wireless_pose"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WirelessPosePayload> STREAM_CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, WirelessPosePayload::player,
                    ByteBufCodecs.BYTE, WirelessPosePayload::kind,
                    WirelessPosePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
