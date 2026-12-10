package de.scc.calculator.client;

import de.scc.calculator.SccServerConfig;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.StockHistoryPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Client cache for stock-history replies, ported from SCC 1.6.5
 * {@code StockHistoryClient}.
 *
 * <p>{@link #get} marks the hovered stack as wanted at most every
 * {@link #RETRY_MS}; {@link #init} flushes it to the server every 5 ticks.
 * NeoForge's tick/logout events become Fabric's {@code END_CLIENT_TICK} and
 * {@code DISCONNECT}. The original gated on the client {@code SccConfig};
 * this port's client settings have no such field, so the existing
 * {@link SccServerConfig#stockHistory} flag is used on both sides.</p>
 */
public final class StockHistoryClient {
    static final long FRESH_MS = 5000L;
    private static final long RETRY_MS = 2000L;
    private static final int MAX_CACHE = 512;
    private static final Map<String, History> CACHE = new HashMap<>();
    private static final Map<String, Long> ASKED = new HashMap<>();
    @Nullable private static String wanted;
    private static int ticks;
    private static boolean initialized;

    private StockHistoryClient() {
    }

    /** Registers the Fabric client events. Call once from client init. */
    public static void init() {
        if (initialized) return;
        initialized = true;
        ClientTickEvents.END_CLIENT_TICK.register(client -> onTick());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onLogout());
    }

    @Nullable
    public static History get(@Nullable StackKey key) {
        if (key == null || !SccServerConfig.get().stockHistory) return null;
        String encoded = key.encode();
        if (encoded == null || encoded.length() > StockHistoryPayload.MAX_KEY_CHARS) return null;
        long now = System.currentTimeMillis();
        History history = CACHE.get(encoded);
        if (history == null || now - history.at() > FRESH_MS) {
            Long asked = ASKED.get(encoded);
            if (asked == null || now - asked > RETRY_MS) wanted = encoded;
        }
        return history != null && history.count() >= 0L ? history : null;
    }

    private static void onTick() {
        if (++ticks % 5 != 0 || wanted == null) return;
        String key = wanted;
        wanted = null;
        if (Minecraft.getInstance().getConnection() == null) return;
        ASKED.put(key, System.currentTimeMillis());
        PlatformNetworkClient.sendToServer(StockHistoryPayload.ask(key));
    }

    public static void receive(StockHistoryPayload payload) {
        if (CACHE.size() > MAX_CACHE) {
            CACHE.clear();
            ASKED.clear();
        }
        CACHE.put(payload.key(), new History(payload.count(), payload.rate(), payload.sampleTicks(),
                payload.fine(), payload.coarse(), System.currentTimeMillis()));
        ASKED.remove(payload.key());
    }

    private static void onLogout() {
        CACHE.clear();
        ASKED.clear();
        wanted = null;
    }

    public static String dev(StackKey key) {
        History history = key == null ? null : CACHE.get(key.encode());
        return history == null
                ? "none (" + CACHE.size() + " known)"
                : "count " + history.count()
                        + ", rate " + (history.rate() == Long.MIN_VALUE ? "?" : history.rate()) + "/h"
                        + ", fine " + Arrays.toString(history.fine()).replace(String.valueOf(Long.MIN_VALUE), "_")
                        + ", coarse known " + Arrays.stream(history.coarse())
                                .filter(value -> value != Long.MIN_VALUE).count();
    }

    public record History(long count, long rate, int sampleTicks, long[] fine, long[] coarse, long at) {
    }
}
