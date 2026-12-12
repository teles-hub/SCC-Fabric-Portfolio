package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Original {@code ScannerRefreshPayload}: asks the server to rescan a block for the scanner. */
public record ScannerRefreshPayload(BlockPos pos, int side, int face) implements CustomPacketPayload {
    public static final Type<ScannerRefreshPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("scanner_refresh"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ScannerRefreshPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, ScannerRefreshPayload::pos,
                    ByteBufCodecs.VAR_INT, ScannerRefreshPayload::side,
                    ByteBufCodecs.VAR_INT, ScannerRefreshPayload::face,
                    ScannerRefreshPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
