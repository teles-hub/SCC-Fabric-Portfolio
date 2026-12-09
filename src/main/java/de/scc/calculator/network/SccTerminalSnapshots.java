package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Builds the bounded server-side terminal snapshot.
 *
 * <p>The original terminal synchronised every {@code StackKey} variant and then
 * streamed deltas. The Fabric port sends one explicitly capped snapshot that is
 * small enough for a single packet and still large enough for client-side search
 * and sorting over ordinary networks. Every entry is sorted deterministically so
 * two equal networks produce the same payload.</p>
 */
public final class SccTerminalSnapshots {
    public static final int MAX_ITEMS = 2048;
    public static final int MAX_FLUIDS = 512;
    public static final int MAX_CHEMICALS = 512;

    private SccTerminalSnapshots() { }

    public static TerminalSnapshotPayload build(SccNetworkView network, BlockPos pos, long gameTime) {
        List<TerminalSnapshotPayload.Entry> entries = new ArrayList<>();
        long totalEntries = 0L;
        boolean truncated = network.truncated();

        List<Map.Entry<StackKey, Long>> items = new ArrayList<>(network.itemContents().entrySet());
        items.sort(Comparator.<Map.Entry<StackKey, Long>>comparingLong(Map.Entry::getValue).reversed()
                .thenComparing(entry -> itemLabel(entry.getKey()), String.CASE_INSENSITIVE_ORDER));
        totalEntries += items.size();
        for (int index = 0; index < items.size() && index < MAX_ITEMS; index++) {
            Map.Entry<StackKey, Long> entry = items.get(index);
            StackKey key = entry.getKey();
            ItemStack display = key == null ? ItemStack.EMPTY : key.display();
            if (display == null || display.isEmpty()) continue;
            entries.add(new TerminalSnapshotPayload.Entry(
                    key.encode(), display.getHoverName().getString(), entry.getValue(),
                    TerminalSnapshotPayload.KIND_ITEM, display.copyWithCount(1)));
        }
        if (items.size() > MAX_ITEMS) truncated = true;

        List<Map.Entry<Fluid, Long>> fluids = new ArrayList<>(network.fluidContents().entrySet());
        fluids.sort(Comparator.<Map.Entry<Fluid, Long>>comparingLong(Map.Entry::getValue).reversed()
                .thenComparing(entry -> BuiltInRegistries.FLUID.getKey(entry.getKey()).toString()));
        totalEntries += fluids.size();
        for (int index = 0; index < fluids.size() && index < MAX_FLUIDS; index++) {
            Map.Entry<Fluid, Long> entry = fluids.get(index);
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

        int revision = (int) (gameTime & 0x7FFFFFFFL);
        return new TerminalSnapshotPayload(pos, true, revision,
                (int) Math.min(1_000_000L, totalEntries),
                network.energyStored(), truncated, entries);
    }

    private static String itemLabel(StackKey key) {
        if (key == null) return "";
        ItemStack display = key.display();
        return display == null || display.isEmpty() ? "" : display.getHoverName().getString();
    }
}
