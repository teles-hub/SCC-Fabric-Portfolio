package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.platform.PlatformNetwork;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Splits payloads larger than the Minecraft packet limit into parts.
 *
 * <p>Ported from the original SCC 1.7.1 {@code SccBig}. The NeoForge
 * {@code PacketDistributor} calls became {@link PlatformNetwork#sendToPlayer}
 * and {@link PlatformNetworkClient#sendToServer}; NeoForge's
 * {@code ConnectionType} is not needed on Fabric because
 * {@link RegistryFriendlyByteBuf} only carries the registry access. The
 * payload registrations that feed {@link #allow} live in
 * {@code PlatformNetwork.registerPayloads} in the original; this slice keeps
 * the wire machinery itself.</p>
 */
public final class SccBig {
    static final int WHOLE_UP_TO = 262144;
    static final int PART = 262144;
    static final int MAX_PARTS = 128;
    private static final long TTL = 60000L;
    private static final int MAX_OPEN = 8;
    /** Bound for the bytes held by unfinished transfers; the oldest are evicted first. */
    private static final long MAX_OPEN_BYTES = 64L * 1024 * 1024;
    private static final Map<ResourceLocation, Known> KNOWN = new ConcurrentHashMap<>();
    private static final Map<Key, Open> OPEN = new ConcurrentHashMap<>();
    private static final AtomicInteger NEXT = new AtomicInteger();
    private static final AtomicLong OPEN_BYTES = new AtomicLong();

    private SccBig() {
    }

    public static <T extends CustomPacketPayload> void allow(Type<T> type,
                                                            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
                                                            PacketFlow flow) {
        // The map is heterogeneous: each entry decodes back to its own payload
        // type, and only the caller that registered it knows that type.
        @SuppressWarnings("unchecked")
        StreamCodec<? super RegistryFriendlyByteBuf, CustomPacketPayload> widened =
                (StreamCodec<? super RegistryFriendlyByteBuf, CustomPacketPayload>) codec;
        KNOWN.put(type.id(), new Known(widened, flow));
    }

    public static void toPlayer(ServerPlayer player, CustomPacketPayload payload) {
        if (player == null || payload == null) {
            return;
        }
        sendParts(payload, player.registryAccess(), part -> PlatformNetwork.sendToPlayer(player, part));
    }

    /**
     * Encodes {@code payload} and hands it (or its parts) to {@code sender}.
     * The client-side sender lives in {@code de.scc.calculator.client.SccBigClient}
     * so this common class never references client-only types.
     */
    public static void sendParts(CustomPacketPayload payload, RegistryAccess registryAccess,
                                 Consumer<CustomPacketPayload> sender) {
        if (payload == null || registryAccess == null || sender == null) {
            return;
        }
        byte[] encoded = encode(payload, registryAccess);
        if (encoded == null) {
            return;
        }
        if (encoded.length <= WHOLE_UP_TO) {
            sender.accept(payload);
        } else {
            for (Part part : split(payload, encoded)) {
                sender.accept(part);
            }
        }
    }

    @Nullable
    private static byte[] encode(CustomPacketPayload payload, RegistryAccess registryAccess) {
        Known known = KNOWN.get(payload.type().id());
        if (known == null) {
            SccLog.warn("wire", "not allowed in parts, sent as is: " + payload.type().id());
            return new byte[0];
        }

        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registryAccess);
        try {
            known.codec().encode(buffer, payload);
            byte[] bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            if (bytes.length > 33554432) {
                SccLog.warn("wire", payload.type().id() + " is " + bytes.length
                        + " bytes - too big even in parts, not sent");
                return null;
            }
            return bytes;
        } catch (Throwable failure) {
            SccLog.error("wire", payload.type().id() + " could not be packed, not sent", failure);
            return null;
        } finally {
            buffer.release();
        }
    }

    private static List<Part> split(CustomPacketPayload payload, byte[] encoded) {
        int total = (encoded.length + PART - 1) / PART;
        int transfer = NEXT.incrementAndGet();
        List<Part> parts = new ArrayList<>(total);
        for (int index = 0; index < total; index++) {
            int from = index * PART;
            byte[] data = Arrays.copyOfRange(encoded, from, Math.min(encoded.length, from + PART));
            parts.add(new Part(transfer, index, total, payload.type().id(), data));
        }
        SccLog.info("wire", payload.type().id() + ": " + encoded.length + " bytes in " + total + " parts");
        return parts;
    }

    /**
     * Platform-neutral core of the original {@code receive}: reassembles a
     * transfer and hands the decoded payload back to the caller.
     */
    public static void receive(Part part, PacketFlow flow, @Nullable ServerPlayer player,
                               RegistryAccess registryAccess, Consumer<CustomPacketPayload> handle) {
        Known known = KNOWN.get(part.payload());
        if (known == null || known.flow() != flow) {
            SccLog.warn("wire", "part of unknown or wrong-way payload ignored: " + part.payload());
            return;
        }
        if (part.total() < 1 || part.total() > MAX_PARTS || part.index() < 0 || part.index() >= part.total()) {
            SccLog.warn("wire", "broken part ignored: " + part.index() + "/" + part.total());
            return;
        }

        String from = flow == PacketFlow.SERVERBOUND && player != null ? player.getStringUUID() : "server";
        long now = System.currentTimeMillis();
        for (Map.Entry<Key, Open> entry : OPEN.entrySet()) {
            if (now - entry.getValue().started > TTL) drop(entry.getKey(), entry.getValue());
        }
        Key key = new Key(from, part.transfer());
        Open open = OPEN.get(key);
        if (open == null) {
            long pending = OPEN.keySet().stream().filter(existing -> existing.from().equals(from)).count();
            if (pending >= MAX_OPEN) {
                SccLog.warn("wire", "too many unfinished transfers from " + from + ", part ignored");
                return;
            }
            open = new Open(part.payload(), part.total());
            OPEN.put(key, open);
        }

        if (!open.type.equals(part.payload()) || open.parts.length != part.total()) {
            drop(key, open);
            SccLog.warn("wire", "parts of transfer " + part.transfer() + " do not match, dropped");
            return;
        }

        if (open.parts[part.index()] == null) {
            open.parts[part.index()] = part.data();
            open.received++;
            open.bytes += part.data().length;
            OPEN_BYTES.addAndGet(part.data().length);
            evictToCap();
            if (OPEN.get(key) != open) return; // the cap evicted this transfer
        }
        if (open.received < open.parts.length) {
            return;
        }

        drop(key, open);
        int size = 0;
        for (byte[] data : open.parts) {
            size += data.length;
        }
        byte[] whole = new byte[size];
        int offset = 0;
        for (byte[] data : open.parts) {
            System.arraycopy(data, 0, whole, offset, data.length);
            offset += data.length;
        }

        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(whole), registryAccess);
        try {
            CustomPacketPayload payload = known.codec().decode(buffer);
            SccLog.info("wire", part.payload() + ": " + size + " bytes received in " + open.parts.length + " parts");
            handle.accept(payload);
        } catch (Throwable failure) {
            SccLog.error("wire", part.payload() + " from " + size + " bytes could not be read", failure);
        }
    }

    /** Convenience for a client receiver: the player is implicit and no server context exists. */
    public static void receiveOnClient(Part part, RegistryAccess registryAccess,
                                       Consumer<CustomPacketPayload> handle) {
        receive(part, PacketFlow.CLIENTBOUND, null, registryAccess, handle);
    }

    /** Convenience for a server receiver: the sending player owns the registry access. */
    public static void receiveOnServer(Part part, ServerPlayer player,
                                       Consumer<CustomPacketPayload> handle) {
        receive(part, PacketFlow.SERVERBOUND, player, player.registryAccess(), handle);
    }

    /** Removes one transfer exactly once and returns its bytes to the budget. */
    private static void drop(Key key, Open open) {
        if (OPEN.remove(key, open)) {
            OPEN_BYTES.addAndGet(-open.bytes);
        }
    }

    /** Evicts the oldest transfers while the open part bytes exceed the cap. */
    private static void evictToCap() {
        while (OPEN_BYTES.get() > MAX_OPEN_BYTES) {
            Key oldestKey = null;
            Open oldest = null;
            for (Map.Entry<Key, Open> entry : OPEN.entrySet()) {
                if (oldest == null || entry.getValue().started < oldest.started) {
                    oldestKey = entry.getKey();
                    oldest = entry.getValue();
                }
            }
            if (oldest == null || !OPEN.remove(oldestKey, oldest)) return;
            OPEN_BYTES.addAndGet(-oldest.bytes);
        }
    }

    /** Drops the unfinished transfers of one player, e.g. on logout. */
    public static void clearPlayer(UUID playerId) {
        if (playerId == null) return;
        String from = playerId.toString();
        for (Map.Entry<Key, Open> entry : OPEN.entrySet()) {
            if (entry.getKey().from().equals(from)) drop(entry.getKey(), entry.getValue());
        }
    }

    /**
     * Drops every unfinished transfer. KNOWN is deliberately kept: payload
     * registration is one-shot, so clearing it would silently break split
     * sends for the rest of the JVM.
     */
    public static void clearAll() {
        OPEN.clear();
        OPEN_BYTES.set(0L);
    }

    private record Key(String from, int transfer) {
    }

    private record Known(StreamCodec<? super RegistryFriendlyByteBuf, CustomPacketPayload> codec,
                         PacketFlow flow) {
    }

    private static final class Open {
        final ResourceLocation type;
        final byte[][] parts;
        final long started = System.currentTimeMillis();
        int received;
        long bytes;

        Open(ResourceLocation type, int total) {
            this.type = type;
            this.parts = new byte[total][];
        }
    }

    public record Part(int transfer, int index, int total, ResourceLocation payload, byte[] data)
            implements CustomPacketPayload {
        public static final Type<Part> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("scc", "part"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Part> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Part::transfer,
                ByteBufCodecs.VAR_INT, Part::index,
                ByteBufCodecs.VAR_INT, Part::total,
                ResourceLocation.STREAM_CODEC, Part::payload,
                ByteBufCodecs.byteArray(PART), Part::data,
                Part::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
