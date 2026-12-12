package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.ScannerViewPayload;
import de.scc.calculator.platform.PlatformNetwork;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fabric adaptation of the original {@code ScannerContents}: reads the item and
 * fluid contents a block exposes to the scanner, or the aggregate contents of
 * an SCC storage connector.
 */
public final class ScannerContents {
    public static final int MAX_ENTRIES = 2000;

    private ScannerContents() { }

    public static Result read(ServerLevel level, BlockPos pos, int side, @Nullable Direction face) {
        Map<StackKey, Long> items = new HashMap<>();
        Map<Fluid, Long> fluids = new LinkedHashMap<>();
        BlockEntity entity = SccParts.at(level, pos, side);
        boolean found = false;
        if (entity instanceof SccStorageConnectorBlockEntity connector) {
            collectItems(connector.itemTransferStorage(), items);
            collectFluids(connector.fluidTransferStorage(), fluids);
            found = true;
        } else {
            Storage<ItemVariant> itemStorage = face == null ? null : ItemStorage.SIDED.find(level, pos, face);
            if (itemStorage == null) itemStorage = ItemStorage.SIDED.find(level, pos, null);
            if (itemStorage != null) {
                found = true;
                collectItems(itemStorage, items);
            }
            Storage<FluidVariant> fluidStorage = face == null ? null : FluidStorage.SIDED.find(level, pos, face);
            if (fluidStorage == null) fluidStorage = FluidStorage.SIDED.find(level, pos, null);
            if (fluidStorage != null) {
                found = true;
                collectFluids(fluidStorage, fluids);
            }
        }

        List<Map.Entry<StackKey, Long>> sorted = new ArrayList<>(items.entrySet());
        sorted.sort(Comparator.comparingLong((Map.Entry<StackKey, Long> entry) -> entry.getValue()).reversed());
        List<String> keys = new ArrayList<>();
        List<Long> counts = new ArrayList<>();
        for (Map.Entry<StackKey, Long> entry : sorted) {
            if (keys.size() >= MAX_ENTRIES) break;
            String encoded = entry.getKey().encode();
            if (encoded.length() <= 3900) {
                keys.add(encoded);
                counts.add(entry.getValue());
            }
        }

        List<String> fluidIds = new ArrayList<>();
        List<Long> amounts = new ArrayList<>();
        fluids.forEach((fluid, amount) -> {
            ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid);
            if (id != null && amount > 0L) {
                fluidIds.add(id.toString());
                amounts.add(amount);
            }
        });

        String title = entity != null
                ? entity.getBlockState().getBlock().getName().getString()
                : level.getBlockState(pos).getBlock().getName().getString();
        return new Result(title, keys, counts, fluidIds, amounts, found);
    }

    /** Reads the target and sends the view to the player; false when nothing was found. */
    public static boolean send(ServerPlayer player, ServerLevel level, BlockPos pos, int side, int face, boolean open) {
        Direction direction = face >= 0 && face < 6 ? Direction.from3DDataValue(face) : null;
        Result result = read(level, pos, side, direction);
        if (!result.found()) return false;
        PlatformNetwork.sendToPlayer(player, new ScannerViewPayload(pos, side, face, open, result.title(),
                result.keys(), result.counts(), result.fluids(), result.amounts()));
        return true;
    }

    private static void collectItems(@Nullable Storage<ItemVariant> storage, Map<StackKey, Long> into) {
        if (storage == null) return;
        try {
            for (StorageView<ItemVariant> view : storage) {
                ItemVariant variant = view.getResource();
                long amount = view.getAmount();
                if (variant.isBlank() || amount <= 0L) continue;
                StackKey key = StackKey.of(variant.toStack(1));
                if (key != null) into.merge(key, amount, Long::sum);
            }
        } catch (RuntimeException ignored) {
            // A broken external storage must not abort the scan.
        }
    }

    private static void collectFluids(@Nullable Storage<FluidVariant> storage, Map<Fluid, Long> into) {
        if (storage == null) return;
        try {
            for (StorageView<FluidVariant> view : storage) {
                FluidVariant variant = view.getResource();
                long amount = view.getAmount();
                if (variant.isBlank() || amount <= 0L) continue;
                into.merge(variant.getFluid(), amount, Long::sum);
            }
        } catch (RuntimeException ignored) {
            // A broken external tank must not abort the scan.
        }
    }

    public record Result(String title, List<String> keys, List<Long> counts,
                         List<String> fluids, List<Long> amounts, boolean found) { }
}
