package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.LogicCalculatorBlockEntity;
import de.scc.calculator.network.LogicPlan;
import de.scc.calculator.network.SccBig;
import de.scc.calculator.network.SccSecurity;
import de.scc.calculator.network.SccWire;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client-to-server logic editor edit, matching the SCC 1.7.1
 * {@code LogicEditPayload} contract.
 *
 * <p>{@link #SAVE} carries the encoded plan, {@link #PING} keeps the live view
 * subscribed and {@link #CLOSE} unsubscribes. The original kept this payload in
 * {@code network}; the port's payload audit requires {@code network.payload}.
 * A per-player send-rate limit is added on top of the original reach and
 * security checks, because the editor pings and saves continuously.</p>
 */
public record LogicEditPayload(BlockPos pos, int mode, String text) implements CustomPacketPayload {
    public static final int SAVE = 0;
    public static final int PING = 1;
    public static final int CLOSE = 2;
    public static final Type<LogicEditPayload> TYPE = new Type<>(SuperCoolCalculator.id("logic_edit"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LogicEditPayload> STREAM_CODEC =
            StreamCodec.of(LogicEditPayload::encode, LogicEditPayload::decode);
    private static final Map<UUID, Long> LAST_SENT = new ConcurrentHashMap<>();
    private static final long MIN_GAP_NS = 50_000_000L;

    public LogicEditPayload {
        if (pos == null) {
            throw new IllegalArgumentException("Logic edit needs a position");
        }
        pos = pos.immutable();
        text = text == null ? "" : text;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, LogicEditPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeVarInt(payload.mode());
        SccWire.write(buffer, payload.text());
    }

    private static LogicEditPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        int mode = buffer.readVarInt();
        String text = SccWire.read(buffer);
        if (mode < SAVE || mode > CLOSE) {
            throw new IllegalArgumentException("Invalid SCC logic edit");
        }
        return new LogicEditPayload(pos, mode, text);
    }

    public static void handle(LogicEditPayload payload, ServerPlayer player) {
        long now = System.nanoTime();
        Long previous = LAST_SENT.put(player.getUUID(), now);
        if (previous != null && now - previous < MIN_GAP_NS) {
            return;
        }
        BlockPos pos = payload.pos();
        if (payload.mode() == CLOSE) {
            if (player.level().isLoaded(pos)
                    && player.level().getBlockEntity(pos) instanceof LogicCalculatorBlockEntity calculator) {
                calculator.unwatch(player);
            }
        } else if (withinTerminalRange(player, pos)) {
            if (player.level().getBlockEntity(pos) instanceof LogicCalculatorBlockEntity calculator) {
                if (payload.mode() == PING) {
                    // Original LogicEditPayload PING: watching the editor requires BUILD.
                    if (SccSecurity.may(player, calculator.network(), SccSecurity.Right.BUILD)) {
                        calculator.watch(player);
                    }
                } else if (payload.mode() == SAVE) {
                    String text = payload.text();
                    if (text.length() <= LogicPlan.MAX_TEXT) {
                        if (!SccSecurity.check(player, calculator.network(), SccSecurity.Right.BUILD)) {
                            SccBig.toPlayer(player, new LogicPayload(pos, LogicPayload.SAVED, "rights", ""));
                        } else {
                            String error = calculator.applyFromEditor(player, text);
                            SccBig.toPlayer(player,
                                    new LogicPayload(pos, LogicPayload.SAVED, error == null ? "" : error, ""));
                        }
                    }
                }
            }
        }
    }

    /** Reach and loaded-chunk check; the original used {@code SccSecurity.inReach}. */
    private static boolean withinTerminalRange(ServerPlayer player, BlockPos pos) {
        return pos != null && player.level().isLoaded(pos) && SccSecurity.inReach(player, pos);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
