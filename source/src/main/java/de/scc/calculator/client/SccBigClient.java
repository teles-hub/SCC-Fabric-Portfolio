package de.scc.calculator.client;

import de.scc.calculator.network.SccBig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.Nullable;

/**
 * Client half of the original {@code SccBig.toServer} path.
 *
 * <p>Fabric keeps the common {@code SccBig} free of client-only classes, so the
 * client registry access and the serverbound send live here. The wire
 * machinery, limits and reassembly stay in {@link SccBig}.</p>
 */
public final class SccBigClient {
    private SccBigClient() {
    }

    public static void toServer(CustomPacketPayload payload) {
        if (payload == null) return;
        RegistryAccess registryAccess = registryAccess();
        if (registryAccess == null) return;
        SccBig.sendParts(payload, registryAccess, SccBigClient::send);
    }

    @Nullable
    private static RegistryAccess registryAccess() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection == null ? null : connection.registryAccess();
    }

    private static void send(CustomPacketPayload payload) {
        PlatformNetworkClient.sendToServer(payload);
    }
}
