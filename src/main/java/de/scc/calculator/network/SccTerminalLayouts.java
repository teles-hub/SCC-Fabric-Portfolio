package de.scc.calculator.network;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player terminal geometry, mirroring the original {@code TerminalMenu}
 * rows/cols player data.
 *
 * <p>SCC 1.6.5 stored {@code scc_terminal_rows} and {@code scc_terminal_cols}
 * in the player's persistent NBT. Fabric has no portable persistent player tag,
 * so the same values live in a global {@link SavedData} index keyed by UUID.
 * Defaults and clamps are identical to the original menu.</p>
 */
public final class SccTerminalLayouts extends SavedData {
    public static final String DATA_ID = "scc_terminal_layouts";
    public static final int DEFAULT_ROWS = 6;
    public static final int MIN_ROWS = 3;
    public static final int MAX_ROWS = 18;
    public static final int DEFAULT_COLS = 9;
    public static final int MIN_COLS = 9;
    public static final int MAX_COLS = 18;

    /** The crafting terminal stores its own rows/cols, exactly like the original menu. */
    public static final int CRAFTING_DEFAULT_ROWS = 3;
    public static final int CRAFTING_MIN_ROWS = 2;
    public static final int CRAFTING_MAX_ROWS = 16;

    private static final Factory<SccTerminalLayouts> FACTORY = new Factory<>(
            SccTerminalLayouts::new, SccTerminalLayouts::load, DataFixTypes.LEVEL);

    private final Map<UUID, Layout> layouts = new HashMap<>();
    private final Map<UUID, Layout> craftingLayouts = new HashMap<>();

    private SccTerminalLayouts() { }

    public static SccTerminalLayouts get(MinecraftServer server) {
        if (server == null) throw new IllegalArgumentException("server cannot be null");
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    public static int clampRows(int value) {
        return Math.max(MIN_ROWS, Math.min(MAX_ROWS, value));
    }

    public static int clampCols(int value) {
        return Math.max(MIN_COLS, Math.min(MAX_COLS, value));
    }

    public static int clampCraftingRows(int value) {
        return Math.max(CRAFTING_MIN_ROWS, Math.min(CRAFTING_MAX_ROWS, value));
    }

    /** Client-safe lookup: clients keep their own defaults until the menu data slot syncs. */
    public static int rowsOf(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            return get(serverPlayer.server).rowsOf(serverPlayer.getUUID());
        }
        return DEFAULT_ROWS;
    }

    public static int colsOf(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            return get(serverPlayer.server).colsOf(serverPlayer.getUUID());
        }
        return DEFAULT_COLS;
    }

    public static int craftingRowsOf(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            return get(serverPlayer.server).craftingRowsOf(serverPlayer.getUUID());
        }
        return CRAFTING_DEFAULT_ROWS;
    }

    public static int craftingColsOf(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            return get(serverPlayer.server).craftingColsOf(serverPlayer.getUUID());
        }
        return DEFAULT_COLS;
    }

    public synchronized int rowsOf(UUID player) {
        Layout layout = player == null ? null : layouts.get(player);
        return layout == null ? DEFAULT_ROWS : layout.rows();
    }

    public synchronized int colsOf(UUID player) {
        Layout layout = player == null ? null : layouts.get(player);
        return layout == null ? DEFAULT_COLS : layout.cols();
    }

    public synchronized void set(UUID player, int rows, int cols) {
        if (player == null) return;
        Layout next = new Layout(clampRows(rows), clampCols(cols));
        if (!next.equals(layouts.put(player, next))) setDirty();
    }

    public synchronized int craftingRowsOf(UUID player) {
        Layout layout = player == null ? null : craftingLayouts.get(player);
        return layout == null ? CRAFTING_DEFAULT_ROWS : layout.rows();
    }

    public synchronized int craftingColsOf(UUID player) {
        Layout layout = player == null ? null : craftingLayouts.get(player);
        return layout == null ? DEFAULT_COLS : layout.cols();
    }

    public synchronized void setCrafting(UUID player, int rows, int cols) {
        if (player == null) return;
        Layout next = new Layout(clampCraftingRows(rows), clampCols(cols));
        if (!next.equals(craftingLayouts.put(player, next))) setDirty();
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("layouts", saveLayouts(layouts));
        tag.put("crafting", saveLayouts(craftingLayouts));
        return tag;
    }

    private static ListTag saveLayouts(Map<UUID, Layout> source) {
        ListTag list = new ListTag();
        source.forEach((player, layout) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("player", player);
            entry.putInt("rows", layout.rows());
            entry.putInt("cols", layout.cols());
            list.add(entry);
        });
        return list;
    }

    private static SccTerminalLayouts load(CompoundTag tag, HolderLookup.Provider registries) {
        SccTerminalLayouts result = new SccTerminalLayouts();
        loadLayouts(tag.getList("layouts", 10), result.layouts, true);
        loadLayouts(tag.getList("crafting", 10), result.craftingLayouts, false);
        return result;
    }

    private static void loadLayouts(ListTag list, Map<UUID, Layout> target, boolean storage) {
        for (int index = 0; index < list.size(); index++) {
            CompoundTag entry = list.getCompound(index);
            if (!entry.hasUUID("player")) continue;
            int rows = storage ? clampRows(entry.getInt("rows"))
                    : clampCraftingRows(entry.getInt("rows"));
            target.put(entry.getUUID("player"), new Layout(rows, clampCols(entry.getInt("cols"))));
        }
    }

    private record Layout(int rows, int cols) { }
}
