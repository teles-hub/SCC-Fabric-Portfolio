package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/** Original {@code ScannerViewPayload}: the scanner contents of one block. */
public record ScannerViewPayload(
        BlockPos pos, int side, int face, boolean open, String title,
        List<String> keys, List<Long> counts, List<String> fluids, List<Long> amounts
) implements CustomPacketPayload {
    public static final int MAX_KEYS = 2000;
    public static final int MAX_FLUIDS = 256;
    public static final int MAX_KEY_CHARS = 4096;
    public static final int MAX_FLUID_CHARS = 256;

    public static final Type<ScannerViewPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("scanner_view"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ScannerViewPayload> STREAM_CODEC =
            StreamCodec.of(ScannerViewPayload::encode, ScannerViewPayload::decode);

    public ScannerViewPayload {
        title = title == null ? "" : title;
        if (title.length() > 256) title = title.substring(0, 256);
        keys = keys == null ? List.of() : List.copyOf(keys);
        counts = counts == null ? List.of() : List.copyOf(counts);
        fluids = fluids == null ? List.of() : List.copyOf(fluids);
        amounts = amounts == null ? List.of() : List.copyOf(amounts);
    }

    private static void encode(RegistryFriendlyByteBuf buffer, ScannerViewPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeVarInt(payload.side() + 1);
        buffer.writeVarInt(payload.face() + 1);
        buffer.writeBoolean(payload.open());
        buffer.writeUtf(payload.title(), 256);
        int keyCount = Math.min(payload.keys().size(), MAX_KEYS);
        buffer.writeVarInt(keyCount);
        for (int index = 0; index < keyCount; index++) {
            buffer.writeUtf(payload.keys().get(index), MAX_KEY_CHARS);
            buffer.writeVarLong(index < payload.counts().size() ? payload.counts().get(index) : 0L);
        }
        int fluidCount = Math.min(payload.fluids().size(), MAX_FLUIDS);
        buffer.writeVarInt(fluidCount);
        for (int index = 0; index < fluidCount; index++) {
            buffer.writeUtf(payload.fluids().get(index), MAX_FLUID_CHARS);
            buffer.writeVarLong(index < payload.amounts().size() ? payload.amounts().get(index) : 0L);
        }
    }

    private static ScannerViewPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        int side = buffer.readVarInt() - 1;
        int face = buffer.readVarInt() - 1;
        boolean open = buffer.readBoolean();
        String title = buffer.readUtf(256);
        int keyCount = buffer.readVarInt();
        if (keyCount < 0 || keyCount > MAX_KEYS) {
            throw new IllegalArgumentException("scanner view: " + keyCount + " keys");
        }
        List<String> keys = new ArrayList<>(keyCount);
        List<Long> counts = new ArrayList<>(keyCount);
        for (int index = 0; index < keyCount; index++) {
            keys.add(buffer.readUtf(MAX_KEY_CHARS));
            counts.add(buffer.readVarLong());
        }
        int fluidCount = buffer.readVarInt();
        if (fluidCount < 0 || fluidCount > MAX_FLUIDS) {
            throw new IllegalArgumentException("scanner view: " + fluidCount + " fluids");
        }
        List<String> fluids = new ArrayList<>(fluidCount);
        List<Long> amounts = new ArrayList<>(fluidCount);
        for (int index = 0; index < fluidCount; index++) {
            fluids.add(buffer.readUtf(MAX_FLUID_CHARS));
            amounts.add(buffer.readVarLong());
        }
        return new ScannerViewPayload(pos, side, face, open, title, keys, counts, fluids, amounts);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
