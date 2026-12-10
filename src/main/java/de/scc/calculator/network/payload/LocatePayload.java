package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SccItemStore;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SccStorageBlockEntity;
import de.scc.calculator.network.SccStorageConnectorBlockEntity;
import de.scc.calculator.network.SccTerminalBlockEntity;
import de.scc.calculator.network.SccTerminalView;
import de.scc.calculator.network.SccWire;
import de.scc.calculator.network.WirelessAccess;
import de.scc.calculator.platform.PlatformNetwork;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Client-to-server request to locate every place holding a stack key, matching
 * the SCC 1.6.5 {@code LocatePayload} contract.
 *
 * <p>The original accepted the request only while a terminal menu was open on
 * the same position and answered with {@link LocateResultPayload}. The Fabric
 * port keeps that binding through {@link SccTerminalView} and resolves the
 * terminal in the menu's (possibly remote) dimension with
 * {@link WirelessAccess#networkLevel}. There is no rate limit in the original;
 * the answer is read-only and bounded to the open session.</p>
 */
public record LocatePayload(BlockPos pos, String key) implements CustomPacketPayload {
    private static final int MAX_SPOTS = 64;
    public static final int MAX_KEY = 4096;
    public static final Type<LocatePayload> TYPE =
            new Type<>(SuperCoolCalculator.id("locate"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LocatePayload> STREAM_CODEC =
            StreamCodec.composite(BlockPos.STREAM_CODEC, LocatePayload::pos,
                    SccWire.capped(MAX_KEY, "locate key"), LocatePayload::key,
                    LocatePayload::new);

    public LocatePayload {
        if (pos == null) throw new IllegalArgumentException("Locate needs a position");
        pos = pos.immutable();
        key = key == null ? "" : key;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Server receiver; register with {@code PlatformNetwork.handleC2S(TYPE, LocatePayload::handle)}. */
    public static void handle(LocatePayload payload, ServerPlayer player) {
        if (!(player.containerMenu instanceof SccTerminalView menu)
                || !menu.pos().equals(payload.pos())) {
            return;
        }
        ServerLevel level = WirelessAccess.networkLevel(player, payload.pos());
        if (level == null || !level.hasChunkAt(payload.pos())) {
            return;
        }
        SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, payload.pos());
        StackKey wanted = StackKey.decode(payload.key());
        if (terminal == null || wanted == null) {
            return;
        }

        List<Spot> spots = scan(terminal.network(), level, List.of(wanted));
        long total = 0L;
        List<String> dims = new ArrayList<>();
        List<BlockPos> positions = new ArrayList<>();
        List<Long> counts = new ArrayList<>();
        List<String> blocks = new ArrayList<>();
        for (Spot spot : spots) {
            total += spot.count();
            if (positions.size() >= MAX_SPOTS) continue;
            dims.add(spot.dim());
            positions.add(spot.pos());
            counts.add(spot.count());
            blocks.add(spot.block());
        }
        PlatformNetwork.sendToPlayer(player, new LocateResultPayload(payload.key(), total,
                spots.size(), dims, positions, counts, blocks));
    }

    /** One place found by {@link #scan}, sorted by count before it is sent. */
    record Spot(String dim, BlockPos pos, long count, String block) { }

    /**
     * Per-place stock scan shared with {@link LocateSearchPayload}.
     *
     * <p>The original walked {@code NetworkView.storages()} (storage connectors).
     * The Fabric port splits that list into internal {@link SccStorageBlockEntity}
     * stores and external {@link SccStorageConnectorBlockEntity} endpoints, so both
     * are visited. A connector view matches when any requested
     * {@link StackKey#matches} it, the same rule as {@link SccNetworkView#count}.</p>
     */
    static List<Spot> scan(SccNetworkView network, ServerLevel level, Collection<StackKey> keys) {
        List<Spot> spots = new ArrayList<>();
        if (network == null || level == null || keys == null || keys.isEmpty()) return spots;
        String dim = level.dimension().location().toString();
        for (SccStorageBlockEntity storage : network.storages()) {
            SccItemStore items = storage.storage().items();
            if (items == null) continue;
            long count = 0L;
            for (StackKey key : keys) count += Math.max(0L, items.count(key));
            BlockPos pos = storage.getBlockPos();
            if (count > 0L) spots.add(new Spot(dim, pos, count, blockName(level, pos)));
        }
        for (SccStorageConnectorBlockEntity connector : network.connectors()) {
            Storage<ItemVariant> items = connector.itemTransferStorage();
            if (items == null) continue;
            long count = count(items, keys);
            BlockPos pos = connector.storagePos();
            if (count > 0L) spots.add(new Spot(dim, pos, count, blockName(level, pos)));
        }
        spots.sort((left, right) -> Long.compare(right.count(), left.count()));
        return spots;
    }

    private static long count(Storage<ItemVariant> storage, Collection<StackKey> keys) {
        long total = 0L;
        for (StorageView<ItemVariant> view : storage) {
            if (view.isResourceBlank() || view.getAmount() <= 0L) continue;
            ItemStack stack = view.getResource().toStack(1);
            for (StackKey key : keys) {
                if (key.matches(stack)) {
                    total += view.getAmount();
                    break;
                }
            }
        }
        return total;
    }

    private static String blockName(ServerLevel level, BlockPos pos) {
        return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString();
    }
}
