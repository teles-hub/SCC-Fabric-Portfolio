package de.scc.calculator.client;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.RecentOrdersPayload;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import java.util.ArrayList;
import java.util.List;

/**
 * Client cache of the server's recent-order list, ported from SCC 1.6.5
 * {@code RecentOrdersClient}.
 *
 * <p>The request throttle, the optimistic forget, the decoded lines and the
 * wish/amount helpers are unchanged. NeoForge's {@code LoggingOut} event
 * becomes Fabric's {@code DISCONNECT}, registered by {@link #init()} from the
 * client entrypoint.</p>
 */
@Environment(EnvType.CLIENT)
public final class RecentOrdersClient {
    private static List<Line> lines = List.of();
    private static boolean received;
    private static long askedAt;
    private static int revision;
    private static boolean initialized;

    private RecentOrdersClient() {
    }

    /** Registers the Fabric disconnect event. Call once from client init. */
    public static void init() {
        if (initialized) return;
        initialized = true;
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onLogout());
    }

    public static void request() {
        long now = System.currentTimeMillis();
        if (now - askedAt >= 2000L) {
            askedAt = now;
            try {
                PlatformNetworkClient.sendToServer(
                        new RecentOrdersPayload(RecentOrdersPayload.OP_GET, List.of(), List.of()));
            } catch (Throwable ignored) {
            }
        }
    }

    public static void wish(StackKey key, long amount) {
        if (key != null && amount > 0L) {
            String encoded = key.encode();
            if (encoded != null && encoded.length() <= RecentOrdersPayload.MAX_KEY_CHARS) {
                try {
                    PlatformNetworkClient.sendToServer(new RecentOrdersPayload(
                            RecentOrdersPayload.OP_WISH, List.of(encoded), List.of(amount)));
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static void forget(StackKey key) {
        if (key != null) {
            ArrayList<Line> next = new ArrayList<>(lines);
            next.removeIf(line -> line.item().equals(key));
            lines = List.copyOf(next);
            revision++;
            try {
                PlatformNetworkClient.sendToServer(new RecentOrdersPayload(
                        RecentOrdersPayload.OP_FORGET, List.of(key.encode()), List.of()));
            } catch (Throwable ignored) {
            }
        }
    }

    public static void receive(List<String> keys, List<Long> amounts) {
        ArrayList<Line> parsed = new ArrayList<>(keys.size());
        for (int index = 0; index < keys.size(); index++) {
            StackKey key = StackKey.decode(keys.get(index));
            if (key != null) {
                parsed.add(new Line(key, index < amounts.size() ? amounts.get(index) : 1L));
            }
        }
        lines = List.copyOf(parsed);
        received = true;
        revision++;
    }

    public static boolean received() {
        return received;
    }

    public static List<Line> lines() {
        return lines;
    }

    public static int revision() {
        return revision;
    }

    public static long amountOf(StackKey key) {
        for (Line line : lines) {
            if (line.item().equals(key)) {
                return line.amount();
            }
        }
        return 0L;
    }

    private static void onLogout() {
        lines = List.of();
        received = false;
        askedAt = 0L;
        revision++;
    }

    public record Line(StackKey item, long amount) {
    }
}
