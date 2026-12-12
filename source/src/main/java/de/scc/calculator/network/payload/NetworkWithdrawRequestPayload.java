package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Requests a server-authoritative item extraction using a component-aware
 * StackKey. {@code amount} is bounded and lets the terminal mirror the original
 * click contract: a stack on left click, half a stack on right click and one
 * item on control+right click.
 */
public record NetworkWithdrawRequestPayload(BlockPos pos, String variantKey, int pageIndex, int amount)
        implements CustomPacketPayload {
    private static final int MAX_VARIANT_KEY_LENGTH = 4096;
    public static final int MAX_AMOUNT = 4096;
    public static final Type<NetworkWithdrawRequestPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("network_withdraw_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, NetworkWithdrawRequestPayload> STREAM_CODEC =
            StreamCodec.of(NetworkWithdrawRequestPayload::encode, NetworkWithdrawRequestPayload::decode);

    public NetworkWithdrawRequestPayload(BlockPos pos, String variantKey) {
        this(pos, variantKey, 0, 1);
    }

    public NetworkWithdrawRequestPayload(BlockPos pos, String variantKey, int pageIndex) {
        this(pos, variantKey, pageIndex, 1);
    }

    public NetworkWithdrawRequestPayload {
        variantKey = variantKey == null || variantKey.length() > MAX_VARIANT_KEY_LENGTH ? "" : variantKey;
        pageIndex = Math.max(0, Math.min(255, pageIndex));
        amount = Math.max(1, Math.min(MAX_AMOUNT, amount));
    }

    private static void encode(RegistryFriendlyByteBuf buffer, NetworkWithdrawRequestPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeUtf(payload.variantKey(), MAX_VARIANT_KEY_LENGTH);
        buffer.writeVarInt(payload.pageIndex());
        buffer.writeVarInt(payload.amount());
    }

    private static NetworkWithdrawRequestPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        String variantKey = buffer.readUtf(MAX_VARIANT_KEY_LENGTH);
        int page = buffer.readVarInt();
        int amount = buffer.readVarInt();
        if (page < 0 || page > 255) throw new IllegalArgumentException("Invalid network page index");
        if (amount < 1 || amount > MAX_AMOUNT) throw new IllegalArgumentException("Invalid network withdraw amount");
        return new NetworkWithdrawRequestPayload(pos, variantKey, page, amount);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
