package de.scc.calculator.network;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

/**
 * Per-scope radio channels used by the logic calculator's radio nodes.
 *
 * <p>Scoping follows the original: a value is visible for {@link #FRESH} ticks
 * inside the same scope. The FTB Teams scope from the original
 * {@code LogicRadio.scope} (LogicRadio.java:27-34) is omitted because this port
 * has no FTB Teams bridge; a player always gets their own private scope.</p>
 */
public final class LogicRadio {
    public static final int FRESH = 25;
    private static final Map<MinecraftServer, Map<String, Map<String, Sent>>> CHANNELS = new WeakHashMap<>();

    private LogicRadio() {
    }

    @Nullable
    public static String scope(@Nullable UUID player) {
        return player == null ? null : "p" + player;
    }

    private static String key(String scope, String channel) {
        return scope + "\u0000" + channel.trim().toLowerCase(Locale.ROOT);
    }

    public static synchronized void send(MinecraftServer server, String scope, String channel,
                                         String sender, long value, long gameTime) {
        if (!channel.isBlank()) {
            CHANNELS.computeIfAbsent(server, ignored -> new HashMap<>())
                    .computeIfAbsent(key(scope, channel), ignored -> new HashMap<>())
                    .put(sender, new Sent(value, gameTime));
        }
    }

    public static synchronized long read(MinecraftServer server, String scope, String channel, long gameTime) {
        Map<String, Map<String, Sent>> scopes = CHANNELS.get(server);
        if (scopes == null || channel.isBlank()) {
            return 0L;
        }
        Map<String, Sent> senders = scopes.get(key(scope, channel));
        if (senders == null) {
            return 0L;
        }
        long value = 0L;
        boolean seen = false;
        Iterator<Sent> iterator = senders.values().iterator();
        while (iterator.hasNext()) {
            Sent sent = iterator.next();
            if (gameTime - sent.at() <= FRESH && sent.at() <= gameTime) {
                value = seen ? Math.max(value, sent.value()) : sent.value();
                seen = true;
            } else {
                iterator.remove();
            }
        }
        return value;
    }

    public static synchronized int senders(MinecraftServer server, String scope, String channel, long gameTime) {
        Map<String, Map<String, Sent>> scopes = CHANNELS.get(server);
        if (scopes == null) {
            return 0;
        }
        Map<String, Sent> senders = scopes.get(key(scope, channel));
        if (senders == null) {
            return 0;
        }
        int count = 0;
        for (Sent sent : senders.values()) {
            if (gameTime - sent.at() <= FRESH && sent.at() <= gameTime) {
                count++;
            }
        }
        return count;
    }

    private record Sent(long value, long at) {
    }
}
