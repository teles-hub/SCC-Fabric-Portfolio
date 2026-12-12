package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.MagnetPickup;
import de.scc.calculator.network.RestockConfig;
import de.scc.calculator.network.SccNotices;
import de.scc.calculator.network.SccWire;
import de.scc.calculator.network.WirelessAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Client-to-server save of the restock settings edited in {@code RestockScreen}.
 *
 * <p>The config is the compact text form of {@link RestockConfig}; the server
 * applies it to the wireless terminal the player carries and drops the magnet
 * cache so the new filter takes effect immediately.</p>
 */
public record RestockPayload(String config) implements CustomPacketPayload {
    public static final Type<RestockPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("restock"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RestockPayload> STREAM_CODEC =
            StreamCodec.composite(SccWire.TEXT, RestockPayload::config, RestockPayload::new);

    public RestockPayload {
        config = config == null ? "" : config;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Server receiver; register with {@code PlatformNetwork.handleC2S(TYPE, RestockPayload::handle)}. */
    public static void handle(RestockPayload payload, ServerPlayer player) {
        ItemStack terminal = WirelessAccess.findAny(player);
        if (terminal.isEmpty()) {
            SccNotices.say(player, Component.translatable("scc.msg.wireless.none"));
            return;
        }
        RestockConfig.decode(payload.config()).saveTo(terminal);
        MagnetPickup.forget(player);
    }
}
