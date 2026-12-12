package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.function.Consumer;

/**
 * Server-to-client controller snapshot for a remote terminal.
 *
 * <p>Ported from the original {@code ControllerRemotePayload}: the tag is the
 * controller's block update tag. The client screen installs a consumer in
 * {@link #clientHandler}; registration belongs to the integration layer.</p>
 */
public record ControllerRemotePayload(BlockPos pos, CompoundTag tag) implements CustomPacketPayload {
    public static final Type<ControllerRemotePayload> TYPE =
            new Type<>(SuperCoolCalculator.id("controller_remote"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ControllerRemotePayload> STREAM_CODEC =
            StreamCodec.of(ControllerRemotePayload::encode, ControllerRemotePayload::decode);

    /** Set by the controller screen on the client. */
    public static Consumer<ControllerRemotePayload> clientHandler;

    public ControllerRemotePayload {
        if (pos == null) throw new IllegalArgumentException("Missing controller position");
        tag = tag == null ? new CompoundTag() : tag;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, ControllerRemotePayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeNbt(payload.tag());
    }

    private static final int MAX_TAG_BYTES = 1_048_576;

    private static ControllerRemotePayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        CompoundTag tag = buffer.readNbt();
        if (tag != null && tag.sizeInBytes() > MAX_TAG_BYTES) {
            throw new IllegalArgumentException("Controller snapshot too large");
        }
        return new ControllerRemotePayload(pos, tag);
    }

    /** Client-side handler; the server thread dispatch is done by the receiver. */
    public static void handle(ControllerRemotePayload payload) {
        Consumer<ControllerRemotePayload> handler = clientHandler;
        if (handler != null) handler.accept(payload);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
