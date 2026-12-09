package de.scc.calculator.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Autocrafting order timeouts, ported from SCC 1.6.5 {@code OrderTimeouts}.
 *
 * <p>The original read {@code SccServerConfig.orderTimeout/orderTimeoutMax} and
 * pushed the player's choice with a NeoForge payload. Those config fields do not
 * exist in the port's {@link de.scc.calculator.SccConfig} yet, so the defaults
 * are mutable fields that the integration can wire later, and the payload is
 * sent through a hook instead of {@code PacketDistributor}.</p>
 */
public final class OrderTimeouts {
    public static final int NEVER = 536_870_911;
    public static final int[] CHOICES = {0, 30, 60, 120, 300, 600, 1800, -1};
    public static final String[] NAMES = {"default", "30s", "1m", "2m", "5m", "10m", "30m", "never"};

    private static final Map<UUID, Integer> PLAYERS = new ConcurrentHashMap<>();

    /** Replaces SccServerConfig.orderTimeout (seconds, 0 = built-in default). */
    public static volatile int defaultSeconds;
    /** Replaces SccServerConfig.orderTimeoutMax (seconds, 0 = no limit). */
    public static volatile int maxSeconds;
    /** Replaces PacketDistributor.sendToServer for the player's timeout choice. */
    @Nullable public static volatile Consumer<Payload> sender;

    private OrderTimeouts() { }

    @Nullable
    public static Integer playerCode(@Nullable UUID player) {
        return player == null ? null : PLAYERS.get(player);
    }

    public static int ticks(int timeout, int fallback) {
        return ticks(timeout, 0, fallback);
    }

    public static int ticks(int timeout, int playerChoice, int fallback) {
        int seconds = timeout != 0 ? timeout : (playerChoice != 0 ? playerChoice : fallback);
        if (seconds == 0) seconds = defaultSeconds;
        if (seconds == 0) return 0;
        int ticks = seconds < 0 ? NEVER : (int) Math.min(NEVER, seconds * 20L);
        if (maxSeconds > 0) ticks = (int) Math.min(ticks, maxSeconds * 20L);
        return ticks;
    }

    public static boolean never(int ticks) {
        return ticks >= NEVER;
    }

    public static int clamp(int seconds) {
        return seconds < 0 ? -1 : Math.min(seconds, 604_800);
    }

    public static int codeOf(@Nullable String name) {
        for (int index = 0; index < NAMES.length; index++) {
            if (NAMES[index].equals(name)) return CHOICES[index];
        }
        return 0;
    }

    public static String nameOf(int seconds) {
        if (seconds < 0) return "never";
        if (seconds == 0) return "default";
        for (int index = 1; index < CHOICES.length - 1; index++) {
            if (seconds <= CHOICES[index]) return NAMES[index];
        }
        return NAMES[NAMES.length - 2];
    }

    public static int next(int seconds, boolean backwards) {
        String name = nameOf(seconds);
        int index = 0;
        for (int candidate = 0; candidate < NAMES.length; candidate++) {
            if (NAMES[candidate].equals(name)) index = candidate;
        }
        index = Math.floorMod(index + (backwards ? -1 : 1), CHOICES.length);
        return CHOICES[index];
    }

    /** Original OrderTimeouts.sendMine; does nothing until a sender is installed. */
    public static void sendMine() {
        Consumer<Payload> target = sender;
        if (target != null) {
            try {
                target.accept(new Payload(clamp(defaultSeconds)));
            } catch (RuntimeException ignored) {
                // The original swallowed transport failures too.
            }
        }
    }

    /** Client-to-server timeout choice (original OrderTimeouts.Payload). */
    public record Payload(int seconds) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(de.scc.calculator.SuperCoolCalculator.id("order_timeout"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC =
                StreamCodec.of((buffer, payload) -> buffer.writeVarInt(payload.seconds()),
                        buffer -> new Payload(buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        /** Server-side handler; registration belongs to the integration layer. */
        public static void handle(Payload payload, ServerPlayer player) {
            if (player != null) PLAYERS.put(player.getUUID(), clamp(payload.seconds()));
        }
    }
}
