package de.scc.calculator.network;

import de.scc.calculator.SccServerConfig;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Builds the bounded server-side terminal snapshot.
 *
 * <p>The original terminal synchronised every {@code StackKey} variant and then
 * streamed deltas. The Fabric port builds one explicitly capped snapshot that is
 * small enough for a single packet and still large enough for client-side search
 * and sorting over ordinary networks, and {@link TerminalSnapshotStreams} turns
 * repeated requests into deltas against it. Every entry is sorted
 * deterministically so two equal networks produce the same payload.</p>
 */
public final class SccTerminalSnapshots {
    public static final int MAX_ITEMS = 2048;
    public static final int MAX_FLUIDS = 512;
    public static final int MAX_CHEMICALS = 512;
    /**
     * Original {@code applyDelta} fast path: when at most 256 entries change,
     * unchanged entries are carried over instead of rebuilt.
     */
    static final int INCREMENTAL_LIMIT = 256;

    /**
     * Last built item entries per cached network view. Deltas are streamed per
     * revision, but this cache still avoids rebuilding display stacks and
     * labels that did not change since the previous build.
     */
    private static final Map<SccNetworkView, Map<String, TerminalSnapshotPayload.Entry>> LAST_ITEMS =
            new WeakHashMap<>();

    private SccTerminalSnapshots() { }

    public static TerminalSnapshotPayload build(SccNetworkView network, BlockPos pos, long gameTime) {
        return build(network, pos, gameTime, (int) (gameTime & 0x7FFFFFFFL));
    }

    /**
     * Builds the complete snapshot with an explicit wire revision. The
     * revision is owned by {@link TerminalSnapshotStreams} when the caller
     * streams deltas; the game-time overload keeps the original port shape for
     * callers that do not.
     */
    public static TerminalSnapshotPayload build(SccNetworkView network, BlockPos pos,
                                                long gameTime, int revision) {
        List<TerminalSnapshotPayload.Entry> entries = new ArrayList<>();
        List<TerminalSnapshotPayload.Reservation> reservations = new ArrayList<>();
        long totalEntries = 0L;
        boolean truncated = network.truncated();

        // Precompute the label once per entry: resolving it inside the
        // comparator ran a display-stack + hover-name lookup per comparison.
        record SortedItem(Map.Entry<StackKey, Long> entry, String label) { }
        List<SortedItem> items = new ArrayList<>();
        for (Map.Entry<StackKey, Long> entry : network.itemContents().entrySet()) {
            items.add(new SortedItem(entry, itemLabel(entry.getKey())));
        }
        items.sort(Comparator.<SortedItem>comparingLong(item -> item.entry().getValue()).reversed()
                .thenComparing(SortedItem::label, String.CASE_INSENSITIVE_ORDER));
        totalEntries += items.size();
        Map<String, TerminalSnapshotPayload.Entry> previous;
        synchronized (LAST_ITEMS) {
            previous = LAST_ITEMS.get(network);
        }
        List<ItemLine> visible = new ArrayList<>();
        int changedEntries = 0;
        for (int index = 0; index < items.size() && index < MAX_ITEMS; index++) {
            Map.Entry<StackKey, Long> entry = items.get(index).entry();
            StackKey key = entry.getKey();
            ItemStack display = key == null ? ItemStack.EMPTY : key.display();
            if (display == null || display.isEmpty()) continue;
            /*
             * The original snapshot counted every stored item and sent reserved
             * amounts beside it. Escrowed items are physically held outside the
             * visible content here, so the stored total is visible + reserved;
             * the client then subtracts the reservation exactly like the original.
             */
            long reserved = network.reserved(key);
            long stored = reserved > 0L ? saturatedAdd(entry.getValue(), reserved) : entry.getValue();
            visible.add(new ItemLine(key, stored, reserved, display));
            TerminalSnapshotPayload.Entry old = previous == null ? null : previous.get(key.encode());
            if (old == null || old.count() != stored || old.kind() != TerminalSnapshotPayload.KIND_ITEM) {
                changedEntries++;
            }
        }
        boolean incremental = previous != null && changedEntries <= INCREMENTAL_LIMIT;
        Map<String, TerminalSnapshotPayload.Entry> nextEntries = new HashMap<>();
        for (ItemLine line : visible) {
            String encoded = line.key().encode();
            TerminalSnapshotPayload.Entry old = incremental ? previous.get(encoded) : null;
            TerminalSnapshotPayload.Entry entry;
            if (old != null && old.count() == line.stored()
                    && old.kind() == TerminalSnapshotPayload.KIND_ITEM) {
                entry = old;
            } else {
                entry = new TerminalSnapshotPayload.Entry(encoded,
                        line.display().getHoverName().getString(), line.stored(),
                        TerminalSnapshotPayload.KIND_ITEM, line.display());
            }
            entries.add(entry);
            nextEntries.put(encoded, entry);
            if (line.reserved() > 0L) {
                reservations.add(new TerminalSnapshotPayload.Reservation(encoded, line.reserved()));
            }
        }
        synchronized (LAST_ITEMS) {
            LAST_ITEMS.put(network, nextEntries);
        }
        if (items.size() > MAX_ITEMS) truncated = true;

        record SortedFluid(Map.Entry<Fluid, Long> entry, String id) { }
        List<SortedFluid> fluids = new ArrayList<>();
        for (Map.Entry<Fluid, Long> entry : network.fluidContents().entrySet()) {
            fluids.add(new SortedFluid(entry, BuiltInRegistries.FLUID.getKey(entry.getKey()).toString()));
        }
        fluids.sort(Comparator.<SortedFluid>comparingLong(fluid -> fluid.entry().getValue()).reversed()
                .thenComparing(SortedFluid::id));
        totalEntries += fluids.size();
        for (int index = 0; index < fluids.size() && index < MAX_FLUIDS; index++) {
            Map.Entry<Fluid, Long> entry = fluids.get(index).entry();
            Fluid fluid = entry.getKey();
            var id = BuiltInRegistries.FLUID.getKey(fluid);
            ItemStack display = ItemStack.EMPTY;
            if (fluid.getBucket() != Items.AIR) {
                display = new ItemStack(fluid.getBucket());
            }
            String label = display.isEmpty() ? id.toString() : display.getHoverName().getString();
            entries.add(new TerminalSnapshotPayload.Entry(
                    "fluid:" + id, label, entry.getValue(),
                    TerminalSnapshotPayload.KIND_FLUID, display));
        }
        if (fluids.size() > MAX_FLUIDS) truncated = true;

        List<Map.Entry<String, Long>> chemicals = new ArrayList<>(network.chemicalContents().entrySet());
        chemicals.sort(Comparator.<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue).reversed()
                .thenComparing(Map.Entry::getKey, String.CASE_INSENSITIVE_ORDER));
        totalEntries += chemicals.size();
        for (int index = 0; index < chemicals.size() && index < MAX_CHEMICALS; index++) {
            Map.Entry<String, Long> entry = chemicals.get(index);
            entries.add(new TerminalSnapshotPayload.Entry(
                    "chem:" + entry.getKey(), entry.getKey(), entry.getValue(),
                    TerminalSnapshotPayload.KIND_CHEMICAL, ItemStack.EMPTY));
        }
        if (chemicals.size() > MAX_CHEMICALS) truncated = true;

        long source = network.sourceStored();
        if (source > 0L) {
            totalEntries++;
            entries.add(new TerminalSnapshotPayload.Entry(
                    "source", "Source", source, TerminalSnapshotPayload.KIND_SOURCE, ItemStack.EMPTY));
        }
        long souls = network.soulStored();
        if (souls > 0L) {
            totalEntries++;
            entries.add(new TerminalSnapshotPayload.Entry(
                    "soul", "Souls", souls, TerminalSnapshotPayload.KIND_SOUL, ItemStack.EMPTY));
        }

        long[] slots = slotUsage(network);
        long[] fill = fillNow(network);
        return new TerminalSnapshotPayload(pos, true, revision,
                (int) Math.min(1_000_000L, totalEntries),
                network.energyStored(), truncated,
                slots[0], slots[1],
                permille(fill[0], fill[1], 10), permille(fill[2], fill[3], 50),
                SccServerConfig.get().storageWarnPercent,
                entries, reservations);
    }

    /**
     * Original {@code NetworkView.slotUsage()}: one unlimited store makes the
     * whole slot count unmeasurable and reports {@code 0/0}.
     */
    private static long[] slotUsage(SccNetworkView network) {
        long used = 0L;
        long total = 0L;
        for (SccStorageBlockEntity storage : network.storages()) {
            if (storage.unlimitedStore()) return new long[]{0L, 0L};
            long[] slots = storage.slotUsage();
            if (slots.length >= 2) {
                used = saturatedAdd(used, slots[0]);
                total = saturatedAdd(total, slots[1]);
            }
        }
        return new long[]{used, total};
    }

    /**
     * Original {@code NetworkView.sccFill()}: fluid and energy usage of the SCC
     * storages. A total of 0 means unmeasurable, exactly like the original
     * {@code -1} fill sentinel.
     */
    private static long[] fillNow(SccNetworkView network) {
        long fluidUsed = 0L;
        long fluidTotal = 0L;
        long energyUsed = 0L;
        long energyTotal = 0L;
        boolean fluidUnknown = false;
        boolean energyUnknown = false;
        for (SccStorageBlockEntity storage : network.storages()) {
            if (storage.kind() == SccStorageBlock.Kind.FLUID) {
                if (storage.fillTotal() <= 0L) fluidUnknown = true;
                fluidUsed = saturatedAdd(fluidUsed, storage.fillUsed());
                fluidTotal = saturatedAdd(fluidTotal, storage.fillTotal());
            } else if (storage.kind() == SccStorageBlock.Kind.ENERGY) {
                if (storage.fillTotal() <= 0L) energyUnknown = true;
                energyUsed = saturatedAdd(energyUsed, storage.fillUsed());
                energyTotal = saturatedAdd(energyTotal, storage.fillTotal());
            }
        }
        return new long[]{fluidUsed, fluidUnknown ? 0L : fluidTotal,
                energyUsed, energyUnknown ? 0L : energyTotal};
    }

    /**
     * Per-mille fill rounded down to the display step, like
     * {@code TerminalBlockEntity.tick}: fluids in 10s, energy in 50s.
     */
    private static int permille(long used, long total, int step) {
        if (total <= 0L) return TerminalSnapshotPayload.FILL_UNKNOWN;
        long scaled = Math.min(TerminalSnapshotPayload.FILL_SCALE, used * 1000L / total);
        return (int) (scaled / step * step);
    }

    private static String itemLabel(StackKey key) {
        if (key == null) return "";
        ItemStack display = key.display();
        return display == null || display.isEmpty() ? "" : display.getHoverName().getString();
    }

    private static long saturatedAdd(long left, long right) {
        long sum = left + right;
        return sum < 0L ? Long.MAX_VALUE : sum;
    }

    private record ItemLine(StackKey key, long stored, long reserved, ItemStack display) { }
}
