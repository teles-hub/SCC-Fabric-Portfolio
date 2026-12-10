package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.LogicCalculatorBlockEntity;
import de.scc.calculator.network.SccBig;
import de.scc.calculator.network.SccWire;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server-to-client logic editor snapshot, matching the SCC 1.6.5
 * {@code LogicPayload} contract.
 *
 * <p>{@link #OPEN} carries the plan and the machine/processor/live texts,
 * {@link #LIVE} the periodic live values and {@link #SAVED} the result of an
 * edit. The original kept this payload in {@code network}; the port's payload
 * audit requires every payload in {@code network.payload}. It is registered by
 * {@code PlatformNetwork} and received on the client by
 * {@code LogicEditorClient}, which forwards to {@code LogicEditorScreen.receive}
 * (the original {@code handle}).</p>
 */
public record LogicPayload(BlockPos pos, int mode, String text, String extra) implements CustomPacketPayload {
    public static final int OPEN = 0;
    public static final int LIVE = 1;
    public static final int SAVED = 2;
    public static final Type<LogicPayload> TYPE = new Type<>(SuperCoolCalculator.id("logic"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LogicPayload> STREAM_CODEC =
            StreamCodec.of(LogicPayload::encode, LogicPayload::decode);

    public LogicPayload {
        if (pos == null) {
            throw new IllegalArgumentException("Logic payload needs a position");
        }
        pos = pos.immutable();
        text = text == null ? "" : text;
        extra = extra == null ? "" : extra;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, LogicPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeVarInt(payload.mode());
        SccWire.write(buffer, payload.text());
        SccWire.write(buffer, payload.extra());
    }

    private static LogicPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        int mode = buffer.readVarInt();
        String text = SccWire.read(buffer);
        String extra = SccWire.read(buffer);
        if (mode < OPEN || mode > SAVED) {
            throw new IllegalArgumentException("Invalid SCC logic payload");
        }
        return new LogicPayload(pos, mode, text, extra);
    }

    public static void open(ServerPlayer player, LogicCalculatorBlockEntity calculator) {
        calculator.watch(player);
        SccBig.toPlayer(player, new LogicPayload(calculator.getBlockPos(), OPEN, calculator.planText(),
                calculator.machinesText() + "\n" + calculator.processorsText() + "\n" + calculator.liveText()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
