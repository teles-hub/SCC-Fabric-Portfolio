package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Bounded, read-only snapshot that feeds the client-side terminal grid.
 *
 * <p>The original terminal synchronised its whole virtual inventory and then
 * applied deltas. The Fabric port starts with an explicitly bounded full
 * snapshot: enough entries for search/sort over ordinary networks, with a hard
 * ceiling so a malicious or oversized network can never build an unbounded
 * packet.</p>
 *
 * <p>{@code reservations} is the original terminal's {@code allReservedMap()}:
 * encoded {@code StackKey} to reserved amount. The original sent it as the
 * {@code res}/{@code resn} text fields of the block entity tag and parsed them
 * on the client; the bounded snapshot carries the same map as explicit pairs.</p>
 *
 * <p>{@code slotsUsed}/{@code slotsTotal} and the per-mille {@code fluidPermille}/
 * {@code energyPermille} plus {@code warnPercent} are the occupancy values the
 * original terminal block entity synced for its header warning
 * ({@code TerminalBlockEntity.slotsUsed/slotsTotal/fluidFill/energyFill/warnPercent}).
 * The same accessors ({@link #storageFill()}, {@link #fluidFill()},
 * {@link #energyFill()}, {@link #warnThreshold()}) reproduce the original
 * getters for {@code StorageWarnings}.</p>
 *
 * <p>{@code baseRevision} and {@code removedKeys} restore the original delta
 * stream: {@code baseRevision == 0} means the payload is complete, otherwise
 * {@code entries} only carries changed/added rows against that revision and
 * {@code removedKeys} lists the rows that vanished. A delta is only ever
 * applied on top of the matching base; the merged payload is what the client
 * caches and renders.</p>
 */
public record TerminalSnapshotPayload(
        BlockPos pos,
        boolean available,
        int revision,
        int totalEntries,
        long energyStored,
        boolean truncated,
        long slotsUsed,
        long slotsTotal,
        int fluidPermille,
        int energyPermille,
        int warnPercent,
        List<Entry> entries,
        List<Reservation> reservations,
        int baseRevision,
        List<String> removedKeys
) implements CustomPacketPayload {
    public static final int MAX_ENTRIES = 4096;
    /** Same bound the entry variant keys already use. */
    public static final int MAX_KEY_CHARS = 4096;
    /**
     * One clientbound custom payload is capped at 1 MiB. Every snapshot is
     * measured and truncated below this budget before it is sent.
     */
    public static final int MAX_ENCODED_BYTES = 1_000_000;
    /**
     * Original {@code TerminalBlockEntity.SHOWN_FULL_BUDGET}: component-heavy
     * display stacks are dropped once the full snapshot would exceed this.
     * Half of the encoded budget leaves room for entries and delta fields.
     */
    public static final long MAX_SHOWN_BYTES = MAX_ENCODED_BYTES / 2L;
    /** Original {@code shownFor}: one display stack may carry at most this much NBT. */
    public static final int MAX_SHOWN_BYTES_PER_ITEM = 49_152;
    /** Sentinel for a fill level the server could not measure; the original block entity used -1. */
    public static final int FILL_UNKNOWN = -1;
    /** Fill levels travel in per-mille, exactly like the original synced {@code fluidFill}/{@code energyFill}. */
    public static final int FILL_SCALE = 1000;
    public static final int DEFAULT_WARN_PERCENT = 90;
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
                .filter(Objects::nonNull)
                .limit(MAX_ENTRIES)
                .toList();
        reservations = mergeReservations(reservations);
        removedKeys = normalizeRemovedKeys(removedKeys);
        baseRevision = Math.max(0, baseRevision);
        totalEntries = Math.max(entries.size(), Math.min(1_000_000, totalEntries));
        energyStored = Math.max(0L, energyStored);
        revision = Math.max(0, revision);
        slotsUsed = Math.max(0L, slotsUsed);
        slotsTotal = Math.max(0L, slotsTotal);
        fluidPermille = fluidPermille < 0 ? FILL_UNKNOWN : Math.min(FILL_SCALE, fluidPermille);
        energyPermille = energyPermille < 0 ? FILL_UNKNOWN : Math.min(FILL_SCALE, energyPermille);
        warnPercent = Math.max(0, Math.min(100, warnPercent));
    }

    /** Complete snapshot: no delta base and no removals. */
    public TerminalSnapshotPayload(BlockPos pos, boolean available, int revision, int totalEntries,
            long energyStored, boolean truncated, long slotsUsed, long slotsTotal,
            int fluidPermille, int energyPermille, int warnPercent,
            List<Entry> entries, List<Reservation> reservations) {
        this(pos, available, revision, totalEntries, energyStored, truncated, slotsUsed, slotsTotal,
                fluidPermille, energyPermille, warnPercent, entries, reservations, 0, List.of());
    }

    public static TerminalSnapshotPayload unavailable(BlockPos pos) {
        return new TerminalSnapshotPayload(pos, false, 0, 0, 0L, false,
                0L, 0L, FILL_UNKNOWN, FILL_UNKNOWN, DEFAULT_WARN_PERCENT, List.of(), List.of());
    }

    /** Original {@code TerminalBlockEntity.storageFill()}. */
    public float storageFill() {
        return slotsTotal <= 0L ? -1.0F : Math.min(1.0F, (float) slotsUsed / (float) slotsTotal);
    }

    /** Original {@code TerminalBlockEntity.fluidFill()}. */
    public float fluidFill() {
        return fluidPermille < 0 ? -1.0F : Math.min(1.0F, fluidPermille / (float) FILL_SCALE);
    }

    /** Original {@code TerminalBlockEntity.energyFill()}. */
    public float energyFill() {
        return energyPermille < 0 ? -1.0F : Math.min(1.0F, energyPermille / (float) FILL_SCALE);
    }

    /** Original {@code TerminalBlockEntity.warnThreshold()}. */
    public float warnThreshold() {
        return Math.max(0.5F, Math.min(1.0F, warnPercent / 100.0F));
    }

    /**
     * Keeps the reservation map bounded and merges duplicate keys, exactly like
     * the original {@code parseReserved} merged repeated lines.
     */
    private static List<Reservation> mergeReservations(List<Reservation> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        Map<String, Long> merged = new LinkedHashMap<>();
        for (Reservation reservation : source) {
            if (reservation == null || reservation.variantKey().isEmpty() || reservation.amount() <= 0L) {
                continue;
            }
            merged.merge(reservation.variantKey(), reservation.amount(), TerminalSnapshotPayload::saturatedAdd);
        }
        List<Reservation> result = new ArrayList<>(Math.min(merged.size(), MAX_ENTRIES));
        for (Map.Entry<String, Long> entry : merged.entrySet()) {
            if (result.size() >= MAX_ENTRIES) {
                break;
            }
            result.add(new Reservation(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(result);
    }

    /**
     * Keeps the removal list bounded and clean: no null/blank keys, at most
     * {@link #MAX_ENTRIES} keys and at most {@link #MAX_KEY_CHARS} characters
     * each, exactly like the entry and reservation codecs.
     */
    private static List<String> normalizeRemovedKeys(List<String> source) {
        if (source == null || source.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String key : source) {
            if (key == null || key.isBlank()) {
                continue;
            }
            if (result.size() >= MAX_ENTRIES) {
                break;
            }
            result.add(key.length() > MAX_KEY_CHARS ? key.substring(0, MAX_KEY_CHARS) : key);
        }
        return List.copyOf(result);
    }

    private static long saturatedAdd(long left, long right) {
        long sum = left + right;
        return sum < 0L ? Long.MAX_VALUE : sum;
    }

    /** Byte offsets recorded while encoding, consumed by {@link #fit}. */
    private static final class Offsets {
        private final List<Integer> entries = new ArrayList<>();
        private final List<Integer> reservations = new ArrayList<>();
        private final List<Integer> removals = new ArrayList<>();
        private int entriesEnd;
    }

    private static void encode(RegistryFriendlyByteBuf buffer, TerminalSnapshotPayload payload) {
        encode(buffer, payload, null);
    }

    private static void encode(RegistryFriendlyByteBuf buffer, TerminalSnapshotPayload payload,
                               @Nullable Offsets offsets) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeBoolean(payload.available());
        buffer.writeVarInt(payload.revision());
        buffer.writeVarInt(payload.baseRevision());
        buffer.writeVarInt(payload.totalEntries());
        buffer.writeVarLong(payload.energyStored());
        buffer.writeBoolean(payload.truncated());
        buffer.writeVarLong(payload.slotsUsed());
        buffer.writeVarLong(payload.slotsTotal());
        buffer.writeVarInt(payload.fluidPermille());
        buffer.writeVarInt(payload.energyPermille());
        buffer.writeVarInt(payload.warnPercent());
        buffer.writeVarInt(payload.entries().size());
        // 1.7.1 showed-data budget: keep the packet bounded even when stored
        // item stacks carry large component payloads. Counts always stay.
        long shownBytes = 0L;
        for (Entry entry : payload.entries()) {
            buffer.writeUtf(entry.variantKey(), MAX_KEY_CHARS);
            buffer.writeUtf(entry.label(), 128);
            buffer.writeVarLong(entry.count());
            buffer.writeVarInt(entry.kind());
            ItemStack display = entry.display();
            if (!display.isEmpty() && !display.getComponentsPatch().isEmpty()) {
                net.minecraft.nbt.CompoundTag shown = null;
                try {
                    if (display.save(buffer.registryAccess()) instanceof net.minecraft.nbt.CompoundTag saved) {
                        shown = saved;
                    }
                } catch (Throwable ignored) {
                    // An unserialisable display must not break the snapshot.
                }
                if (shown == null || shown.sizeInBytes() > MAX_SHOWN_BYTES_PER_ITEM
                        || shownBytes + shown.sizeInBytes() > MAX_SHOWN_BYTES) {
                    display = ItemStack.EMPTY;
                } else {
                    shownBytes += shown.sizeInBytes();
                }
            }
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, display);
            if (offsets != null) offsets.entries.add(buffer.writerIndex());
        }
        if (offsets != null) offsets.entriesEnd = buffer.writerIndex();
        buffer.writeVarInt(payload.reservations().size());
        for (Reservation reservation : payload.reservations()) {
            buffer.writeUtf(reservation.variantKey(), MAX_KEY_CHARS);
            buffer.writeVarLong(reservation.amount());
            if (offsets != null) offsets.reservations.add(buffer.writerIndex());
        }
        buffer.writeVarInt(payload.removedKeys().size());
        for (String removed : payload.removedKeys()) {
            buffer.writeUtf(removed, MAX_KEY_CHARS);
            if (offsets != null) offsets.removals.add(buffer.writerIndex());
        }
    }

    /**
     * Returns {@code payload} when its encoding fits {@link #MAX_ENCODED_BYTES},
     * otherwise the longest fitting prefix of entries (then reservations, then
     * removals), marked {@link #truncated()}. The wire format is unchanged.
     */
    public static TerminalSnapshotPayload fit(TerminalSnapshotPayload payload, RegistryAccess registryAccess) {
        if (payload == null) return null;
        Offsets offsets = new Offsets();
        int total = measure(payload, registryAccess, offsets);
        if (total <= MAX_ENCODED_BYTES) return payload;

        TerminalSnapshotPayload candidate = payload.withEntries(
                fitting(offsets.entries, total - offsets.entriesEnd));
        offsets = new Offsets();
        total = measure(candidate, registryAccess, offsets);
        if (total <= MAX_ENCODED_BYTES) return candidate;

        int reservationsEnd = offsets.reservations.isEmpty()
                ? offsets.entriesEnd : offsets.reservations.get(offsets.reservations.size() - 1);
        candidate = candidate.withReservations(
                fitting(offsets.reservations, total - reservationsEnd));
        offsets = new Offsets();
        total = measure(candidate, registryAccess, offsets);
        if (total <= MAX_ENCODED_BYTES) return candidate;

        return candidate.withRemovals(fitting(offsets.removals, 0));
    }

    /** Encodes once into a scratch buffer and returns the encoded size. */
    private static int measure(TerminalSnapshotPayload payload, RegistryAccess registryAccess,
                               Offsets offsets) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registryAccess);
        try {
            encode(buffer, payload, offsets);
            return buffer.writerIndex();
        } finally {
            buffer.release();
        }
    }

    /** Number of leading elements whose end offset plus {@code tail} fits the budget. */
    private static int fitting(List<Integer> ends, int tail) {
        int keep = 0;
        while (keep < ends.size() && ends.get(keep) + tail <= MAX_ENCODED_BYTES) {
            keep++;
        }
        return keep;
    }

    private TerminalSnapshotPayload withEntries(int keep) {
        if (keep >= entries().size()) return this;
        return new TerminalSnapshotPayload(pos(), available(), revision(), totalEntries(), energyStored(),
                true, slotsUsed(), slotsTotal(), fluidPermille(), energyPermille(), warnPercent(),
                entries().subList(0, keep), reservations(), baseRevision(), removedKeys());
    }

    private TerminalSnapshotPayload withReservations(int keep) {
        if (keep >= reservations().size()) return this;
        return new TerminalSnapshotPayload(pos(), available(), revision(), totalEntries(), energyStored(),
                true, slotsUsed(), slotsTotal(), fluidPermille(), energyPermille(), warnPercent(),
                entries(), reservations().subList(0, keep), baseRevision(), removedKeys());
    }

    private TerminalSnapshotPayload withRemovals(int keep) {
        if (keep >= removedKeys().size()) return this;
        return new TerminalSnapshotPayload(pos(), available(), revision(), totalEntries(), energyStored(),
                true, slotsUsed(), slotsTotal(), fluidPermille(), energyPermille(), warnPercent(),
                entries(), reservations(), baseRevision(), removedKeys().subList(0, keep));
    }

    private static TerminalSnapshotPayload decode(RegistryFriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos();
        boolean available = buffer.readBoolean();
        int revision = buffer.readVarInt();
        int baseRevision = Math.max(0, buffer.readVarInt());
        int totalEntries = buffer.readVarInt();
        long energyStored = buffer.readVarLong();
        boolean truncated = buffer.readBoolean();
        long slotsUsed = buffer.readVarLong();
        long slotsTotal = buffer.readVarLong();
        int fluidPermille = buffer.readVarInt();
        int energyPermille = buffer.readVarInt();
        int warnPercent = buffer.readVarInt();
        int count = buffer.readVarInt();
        if (count < 0 || count > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid SCC terminal snapshot size: " + count);
        }
        List<Entry> entries = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            String variantKey = buffer.readUtf(MAX_KEY_CHARS);
            String label = buffer.readUtf(128);
            long amount = buffer.readVarLong();
            int kind = buffer.readVarInt();
            ItemStack display = ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer);
            entries.add(new Entry(variantKey, label, amount, kind, display));
        }
        int reservedCount = buffer.readVarInt();
        if (reservedCount < 0 || reservedCount > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid SCC terminal reservation size: " + reservedCount);
        }
        List<Reservation> reservations = new ArrayList<>(reservedCount);
        for (int index = 0; index < reservedCount; index++) {
            reservations.add(new Reservation(buffer.readUtf(MAX_KEY_CHARS), buffer.readVarLong()));
        }
        int removedCount = buffer.readVarInt();
        if (removedCount < 0 || removedCount > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid SCC terminal removal size: " + removedCount);
        }
        List<String> removedKeys = new ArrayList<>(removedCount);
        for (int index = 0; index < removedCount; index++) {
            removedKeys.add(buffer.readUtf(MAX_KEY_CHARS));
        }
        return new TerminalSnapshotPayload(pos, available, revision, totalEntries, energyStored,
                truncated, slotsUsed, slotsTotal, fluidPermille, energyPermille, warnPercent,
                entries, reservations, baseRevision, removedKeys);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record Entry(String variantKey, String label, long count, int kind,
                        ItemStack display) {
        public Entry {
            variantKey = variantKey == null ? "" : variantKey;
            if (variantKey.length() > MAX_KEY_CHARS) variantKey = "";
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

    /** One reserved amount, keyed by the same encoded variant key as {@link Entry#variantKey()}. */
    public record Reservation(String variantKey, long amount) {
        public Reservation {
            variantKey = variantKey == null ? "" : variantKey;
            if (variantKey.length() > MAX_KEY_CHARS) variantKey = "";
            amount = Math.max(0L, amount);
        }
    }
}
