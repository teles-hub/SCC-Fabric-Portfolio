package de.scc.calculator.network;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Original {@code EnchantedUse}: per-player permission to use enchanted copies
 * as ingredients, plus the per-thread context of the job being executed.
 */
public final class EnchantedUse {
    private static final Set<UUID> ALLOWED = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Boolean> CURRENT = new ThreadLocal<>();

    private EnchantedUse() { }

    public static void handle(Payload payload, ServerPlayer player) {
        if (player == null || payload == null) return;
        boolean changed = payload.on() ? ALLOWED.add(player.getUUID()) : ALLOWED.remove(player.getUUID());
        if (changed) {
            de.scc.calculator.SccLog.info("enchanted", player.getScoreboardName() + " "
                    + (payload.on() ? "allows" : "no longer allows") + " enchanted items as ingredients");
        }
    }

    public static boolean allows(UUID player) {
        return player != null && ALLOWED.contains(player);
    }

    public static boolean current() {
        Boolean value = CURRENT.get();
        return value != null && value;
    }

    public static Boolean enter(boolean allowed) {
        Boolean previous = CURRENT.get();
        CURRENT.set(allowed);
        return previous;
    }

    public static void leave(Boolean previous) {
        if (previous == null) CURRENT.remove();
        else CURRENT.set(previous);
    }

    /** Original EnchantedUse.Payload, registered as a C2S payload. */
    public record Payload(boolean on) implements CustomPacketPayload {
        public static final Type<Payload> TYPE =
                new Type<>(SuperCoolCalculator.id("enchanted_use"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC =
                StreamCodec.of((buffer, payload) -> buffer.writeBoolean(payload.on()),
                        buffer -> new Payload(buffer.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
