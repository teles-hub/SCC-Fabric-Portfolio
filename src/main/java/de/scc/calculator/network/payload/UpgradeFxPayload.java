package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.SccTier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Tells nearby clients to play the tier-upgrade particle shot. */
public record UpgradeFxPayload(BlockPos pos, int from, int to) implements CustomPacketPayload {
    public static final Type<UpgradeFxPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("upgrade_fx"));
    public static final StreamCodec<RegistryFriendlyByteBuf, UpgradeFxPayload> STREAM_CODEC =
            StreamCodec.of(UpgradeFxPayload::encode, UpgradeFxPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buffer, UpgradeFxPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeVarInt(payload.from());
        buffer.writeVarInt(payload.to());
    }

    private static UpgradeFxPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        int from = buffer.readVarInt();
        int to = buffer.readVarInt();
        int tiers = SccTier.values().length;
        if (from < 0 || from >= tiers || to < 0 || to >= tiers) {
            throw new IllegalArgumentException("Invalid SCC upgrade effect tier");
        }
        return new UpgradeFxPayload(pos, from, to);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
