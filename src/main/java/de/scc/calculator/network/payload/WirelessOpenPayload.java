package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.WirelessAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client-to-server request to reopen the wireless terminal from the restock
 * screen's "back" button, ported from SCC 1.6.5 {@code WirelessOpenPayload}.
 */
public record WirelessOpenPayload(boolean crafting) implements CustomPacketPayload {
    public static final Type<WirelessOpenPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("wireless_open"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WirelessOpenPayload> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.BOOL, WirelessOpenPayload::crafting,
                    WirelessOpenPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Server receiver; register with {@code PlatformNetwork.handleC2S(TYPE, WirelessOpenPayload::handle)}. */
    public static void handle(WirelessOpenPayload payload, ServerPlayer player) {
        WirelessAccess.openFromInventory(player, payload.crafting());
    }
}
