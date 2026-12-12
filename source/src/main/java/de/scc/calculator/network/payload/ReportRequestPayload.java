package de.scc.calculator.network.payload;

import de.scc.calculator.SccLog;
import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.CalculatorMonitorBlockEntity;
import de.scc.calculator.network.MonitorBlocks;
import de.scc.calculator.network.SccNetworkBlockEntity;
import de.scc.calculator.network.SccNetworkView;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * Client request for the full network report behind the Calculator Monitor.
 *
 * <p>The monitor menu already streams the compact per-calculator report through
 * vanilla data slots; this payload asks the server for the wider network
 * summary (the original opened {@code NetworkReportScreen} from it).</p>
 */
public record ReportRequestPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<ReportRequestPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("report_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ReportRequestPayload> STREAM_CODEC =
            StreamCodec.of(ReportRequestPayload::encode, ReportRequestPayload::decode);

    public ReportRequestPayload {
        if (pos == null) throw new IllegalArgumentException("Report request needs a position");
        pos = pos.immutable();
    }

    private static void encode(RegistryFriendlyByteBuf buffer, ReportRequestPayload payload) {
        buffer.writeBlockPos(payload.pos());
    }

    private static ReportRequestPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        if (Math.abs((long) pos.getX()) > 30_000_000L || Math.abs((long) pos.getZ()) > 30_000_000L
                || pos.getY() < -64 || pos.getY() > 320) {
            throw new IllegalArgumentException("Report request position out of range");
        }
        return new ReportRequestPayload(pos);
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    /**
     * Server-side handler. Wire it with
     * {@code handleC2S(ReportRequestPayload.TYPE, ReportRequestPayload::handle)}
     * after registering the C2S codec in {@code PlatformNetwork}.
     */
    public static void handle(ReportRequestPayload payload, ServerPlayer player) {
        if (payload == null || player == null) return;
        BlockPos pos = payload.pos();
        if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 64.0) return;
        SccNetworkBlockEntity part = MonitorBlocks.partAt(player.serverLevel(), pos, null);
        if (!(part instanceof CalculatorMonitorBlockEntity)) return;

        SccNetworkView view = MonitorBlocks.network(part);
        List<String> lines = new ArrayList<>();
        lines.add(Component.translatable("scc.gui.report.network.title").getString());
        lines.add(Component.translatable("scc.report.head.network").getString());
        lines.add(Component.translatable("scc.report.at",
                pos.getX(), pos.getY(), pos.getZ(), view.nodeCount()).getString());
        lines.add(view.online()
                ? Component.translatable("scc.report.online").getString()
                : Component.translatable("scc.report.offline", "-").getString());
        lines.add(Component.translatable("scc.report.counts",
                0, 0, view.storageCount(), view.terminalCount()).getString());
        lines.add(Component.translatable("scc.report.machines", view.machineCount()).getString());
        if (view.truncated()) lines.add(Component.translatable("scc.report.truncated").getString());

        for (String line : lines) SccLog.info("doctor", line.replace('\t', ' '));
        player.displayClientMessage(Component.literal(String.join("\n", lines)), false);
    }
}
