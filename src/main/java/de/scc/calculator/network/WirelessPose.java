package de.scc.calculator.network;

import de.scc.calculator.network.payload.WirelessPosePayload;

import de.scc.calculator.platform.PlatformNetwork;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side wireless-terminal pose state, ported from SCC 1.7.1.
 *
 * <p>The pose tells every client which terminal (plain or crafting) a player
 * has open, so the player model can raise the arm and the terminal item model
 * can flip open. Values are the original {@link #NONE}, {@link #PLAIN} and
 * {@link #CRAFTING} bytes carried by {@link WirelessPosePayload}.</p>
 *
 * <p>Fabric adaptations: NeoForge's {@code PacketDistributor} becomes
 * {@link PlatformNetwork#sendToPlayer} plus {@link PlayerLookup}, and the
 * {@code @EventBusSubscriber} methods of {@code SccEvents} become
 * {@link #register()}:</p>
 * <ul>
 *    <li>{@code StartTracking} -> {@link EntityTrackingEvents#START_TRACKING};</li>
 *    <li>{@code PlayerRespawnEvent} -> {@link ServerPlayerEvents#COPY_FROM};</li>
 *    <li>{@code PlayerChangedDimensionEvent} ->
 *        {@link ServerEntityWorldChangeEvents#AFTER_PLAYER_CHANGE_WORLD};</li>
 *    <li>{@code PlayerLoggedOutEvent} -> {@link ServerPlayConnectionEvents#DISCONNECT};</li>
 *    <li>{@code ServerStoppedEvent} -> {@link ServerLifecycleEvents#SERVER_STOPPING}.</li>
 * </ul>
 * <p>The original only tracked players, so only players are handled here.</p>
 */
public final class WirelessPose {
    public static final byte NONE = 0;
    public static final byte PLAIN = 1;
    public static final byte CRAFTING = 2;

    private static final Map<UUID, Byte> ACTIVE = new ConcurrentHashMap<>();

    private WirelessPose() {
    }

    /** Marks the player's open terminal and broadcasts it when the kind changed. */
    public static void set(ServerPlayer player, boolean crafting) {
        byte kind = crafting ? CRAFTING : PLAIN;
        Byte previous = ACTIVE.put(player.getUUID(), kind);
        if (previous == null || previous != kind) {
            broadcast(player, kind);
        }
    }

    /** Clears the player's pose and tells viewers to lower the arm. */
    public static void clear(ServerPlayer player) {
        if (ACTIVE.remove(player.getUUID()) != null) {
            broadcast(player, NONE);
        }
    }

    public static void forget(UUID player) {
        ACTIVE.remove(player);
    }

    public static void clearAll() {
        ACTIVE.clear();
    }

    public static byte kind(UUID player) {
        Byte kind = ACTIVE.get(player);
        return kind == null ? NONE : kind;
    }

    /** Sends another player's current pose to a viewer that just started tracking them. */
    public static void sendTo(ServerPlayer viewer, ServerPlayer target) {
        byte kind = kind(target.getUUID());
        if (kind != NONE) {
            PlatformNetwork.sendToPlayer(viewer, new WirelessPosePayload(target.getUUID(), kind));
        }
    }

    /** Original {@code PacketDistributor.sendToPlayersTrackingEntityAndSelf}. */
    private static void broadcast(ServerPlayer player, byte kind) {
        WirelessPosePayload payload = new WirelessPosePayload(player.getUUID(), kind);
        for (ServerPlayer viewer : PlayerLookup.tracking(player)) {
            PlatformNetwork.sendToPlayer(viewer, payload);
        }
        PlatformNetwork.sendToPlayer(player, payload);
    }

    /**
     * Registers the server-side equivalents of the original event subscribers.
     * Call once from {@code PlatformEvents.registerCommonEvents()} (or another
     * common initializer) before players join.
     */
    public static void register() {
        EntityTrackingEvents.START_TRACKING.register((tracked, viewer) -> {
            if (tracked instanceof ServerPlayer target) {
                sendTo(viewer, target);
            }
        });
        ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) ->
                forget(newPlayer.getUUID()));
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) ->
                forget(player.getUUID()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                forget(handler.player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> clearAll());
    }
}
