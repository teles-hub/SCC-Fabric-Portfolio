package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Bounded, read-only snapshot that feeds the client-side terminal grid.
 *
 * <p>The original terminal synchronised its whole virtual inventory and then
 * applied deltas. The Fabric port starts with an explicitly bounded full
 * snapshot: enough entries for search/sort over ordinary networks, with a hard
 * ceiling so a malicious or oversized network can never build an unbounded
 * packet.</p>
 */
public record TerminalSnapshotPayload(
        BlockPos pos,
        boolean available,
        int revision,
        int totalEntries,
        long energyStored,
        boolean truncated,
        List<Entry> entries
) implements CustomPacketPayload {
    public static final int MAX_ENTRIES = 4096;
    public static final int KIND_ITEM = 0;
    public static final int KIND_FLUID = 1;
    public static final int KIND_CHEMICAL = 2;
    public static final int KIND_SOURCE = 3;
    public static final int KIND_SOUL = 4;

    public static final Type<TerminalSnapshotPayload> TYPE =
            new Type<>(SuperCoolCalculator.id("terminal_snapshot"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TerminalSnapshotPayload> STREAM_CODEC =
            StreamCodec.of(TerminalSnapshotPayload::encode, TerminalSnapshotPayload::decode);

    public TerminalSnapshotPayload {
        entries = entries == null ? List.of() : entries.stream()
                .filter(java.util.Objects::nonNull)
                .limit(MAX_ENTRIES)
                .toList();
        totalEntries = Math.max(entries.size(), Math.min(1_000_000, totalEntries));
        energyStored = Math.max(0L, energyStored);
        revision = Math.max(0, revision);
    }

    public static TerminalSnapshotPayload unavailable(BlockPos pos) {
        return new TerminalSnapshotPayload(pos, false, 0, 0, 0L, false, List.of());
    }

    private static void encode(RegistryFriendlyByteBuf buffer, TerminalSnapshotPayload payload) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeBoolean(payload.available());
        buffer.writeVarInt(payload.revision());
        buffer.writeVarInt(payload.totalEntries());
        buffer.writeVarLong(payload.energyStored());
        buffer.writeBoolean(payload.truncated());
        buffer.writeVarInt(payload.entries().size());
        for (Entry entry : payload.entries()) {
            buffer.writeUtf(entry.variantKey(), 4096);
            buffer.writeUtf(entry.label(), 128);
            buffer.writeVarLong(entry.count());
            buffer.writeVarInt(entry.kind());
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, entry.display());
        }
    }

    private static TerminalSnapshotPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        boolean available = buffer.readBoolean();
        int revision = buffer.readVarInt();
        int totalEntries = buffer.readVarInt();
        long energyStored = buffer.readVarLong();
        boolean truncated = buffer.readBoolean();
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid SCC terminal snapshot size: " + count);
        }
        List<Entry> entries = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            String variantKey = buffer.readUtf(4096);
            String label = buffer.readUtf(128);
            long amount = buffer.readVarLong();
            int kind = buffer.readVarInt();
            ItemStack display = ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer);
            entries.add(new Entry(variantKey, label, amount, kind, display));
        }
        return new TerminalSnapshotPayload(pos, available, revision, totalEntries, energyStored,
                truncated, entries);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record Entry(String variantKey, String label, long count, int kind,
                        ItemStack display) {
        public Entry {
            variantKey = variantKey == null ? "" : variantKey;
            if (variantKey.length() > 4096) variantKey = "";
            label = label == null ? "" : label;
            if (label.length() > 128) label = label.substring(0, 128);
            count = Math.max(0L, count);
            if (kind < KIND_ITEM || kind > KIND_SOUL) kind = KIND_ITEM;
            display = display == null ? ItemStack.EMPTY : display;
            if (!display.isEmpty()) display = display.copyWithCount(1);
        }

        public boolean isItem() {
            return kind == KIND_ITEM && !variantKey.isBlank();
        }
    }
}
