package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SccTerminalBlockEntity;
import de.scc.calculator.network.SccTerminalView;
import de.scc.calculator.network.WirelessAccess;
import de.scc.calculator.platform.PlatformNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Client-to-server request to locate several stack keys at once, matching the
 * SCC 1.6.5 {@code LocateSearchPayload} contract.
 *
 * <p>Like {@link LocatePayload}, the original bound the request to the open
 * terminal menu on the same position. The answer reuses
 * {@link LocateResultPayload} with the synthetic key {@code search:<query>}.
 * The key list is capped by the codec at {@link #MAX_KEYS}; duplicate or
 * undecodable keys are dropped on the server.</p>
 */
public record LocateSearchPayload(BlockPos pos, String query, List<String> keys)
        implements CustomPacketPayload {
    public static final int MAX_KEYS = 256;
    private static final int MAX_SPOTS = 64;
    public static final String PREFIX = "search:";
    public static final Type<LocateSearchPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("locate_search"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LocateSearchPayload> STREAM_CODEC =
            StreamCodec.composite(BlockPos.STREAM_CODEC, LocateSearchPayload::pos,
                    ByteBufCodecs.stringUtf8(64), LocateSearchPayload::query,
                    ByteBufCodecs.stringUtf8(4096).apply(ByteBufCodecs.list(MAX_KEYS)),
                    LocateSearchPayload::keys,
                    LocateSearchPayload::new);

    public LocateSearchPayload {
        if (pos == null) throw new IllegalArgumentException("Locate search needs a position");
        pos = pos.immutable();
        query = query == null ? "" : query;
        keys = keys == null ? List.of()
                : keys.stream().filter(key -> key != null).limit(MAX_KEYS).toList();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Server receiver; register with {@code PlatformNetwork.handleC2S(TYPE, LocateSearchPayload::handle)}. */
    public static void handle(LocateSearchPayload payload, ServerPlayer player) {
        if (!(player.containerMenu instanceof SccTerminalView menu)
                || !menu.pos().equals(payload.pos())) {
            return;
        }
        ServerLevel level = WirelessAccess.networkLevel(player, payload.pos());
        if (level == null || !level.hasChunkAt(payload.pos())) {
            return;
        }
        SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, payload.pos());
        if (terminal == null) {
            return;
        }
        Set<StackKey> wanted = new HashSet<>();
        for (String encoded : payload.keys()) {
            StackKey key = StackKey.decode(encoded);
            if (key != null) wanted.add(key);
        }
        if (wanted.isEmpty()) {
            return;
        }

        List<LocatePayload.Spot> spots = LocatePayload.scan(terminal.network(), level, wanted);
        long total = 0L;
        List<String> dims = new ArrayList<>();
        List<BlockPos> positions = new ArrayList<>();
        List<Long> counts = new ArrayList<>();
        List<String> blocks = new ArrayList<>();
        for (LocatePayload.Spot spot : spots) {
            total += spot.count();
            if (positions.size() >= MAX_SPOTS) continue;
            dims.add(spot.dim());
            positions.add(spot.pos());
            counts.add(spot.count());
            blocks.add(spot.block());
        }
        PlatformNetwork.sendToPlayer(player, new LocateResultPayload(PREFIX + payload.query(), total,
                spots.size(), dims, positions, counts, blocks));
    }
}
