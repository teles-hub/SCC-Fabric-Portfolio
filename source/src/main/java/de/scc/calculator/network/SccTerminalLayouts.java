package de.scc.calculator.network;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player terminal geometry, mirroring the original {@code TerminalMenu}
 * rows/cols player data.
 *
 * <p>SCC 1.7.1 stored {@code scc_terminal_rows} and {@code scc_terminal_cols}
 * in the player's persistent NBT. The port stores the same values in a
 * persistent Fabric data attachment on the player (so they follow the player
 * between worlds); the old world-scoped {@link SavedData} is read once for
 * migration. Defaults and clamps are identical to the original menu.</p>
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

    /** Fabric replacement for the original's player persistent data. */
    private static final AttachmentType<CompoundTag> PLAYER_LAYOUT = AttachmentRegistry.createPersistent(
            ResourceLocation.fromNamespaceAndPath("scc", "terminal_layout"), CompoundTag.CODEC);

    private final Map<UUID, Layout> layouts = new HashMap<>();
    private final Map<UUID, Layout> craftingLayouts = new HashMap<>();

    private SccTerminalLayouts() { }

    /** Forces the player attachment type to register during common init. */
    public static void init() { }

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
            Layout layout = playerLayout(serverPlayer, false);
            return layout == null ? DEFAULT_ROWS : layout.rows();
        }
        return DEFAULT_ROWS;
    }

    public static int colsOf(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            Layout layout = playerLayout(serverPlayer, false);
            return layout == null ? DEFAULT_COLS : layout.cols();
        }
        return DEFAULT_COLS;
    }

    public static int craftingRowsOf(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            Layout layout = playerLayout(serverPlayer, true);
            return layout == null ? CRAFTING_DEFAULT_ROWS : layout.rows();
        }
        return CRAFTING_DEFAULT_ROWS;
    }

    public static int craftingColsOf(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            Layout layout = playerLayout(serverPlayer, true);
            return layout == null ? DEFAULT_COLS : layout.cols();
        }
        return DEFAULT_COLS;
    }

    /** Player-scoped write, replacing the original's persistent player tag. */
    public static void set(ServerPlayer player, int rows, int cols) {
        if (player != null) setPlayerLayout(player, false, new Layout(clampRows(rows), clampCols(cols)));
    }

    public static void setCrafting(ServerPlayer player, int rows, int cols) {
        if (player != null) setPlayerLayout(player, true,
                new Layout(clampCraftingRows(rows), clampCols(cols)));
    }

    @Nullable
    private static Layout playerLayout(ServerPlayer player, boolean crafting) {
        CompoundTag tag = player.getAttached(PLAYER_LAYOUT);
        String rowKey = crafting ? "craftingRows" : "rows";
        String colKey = crafting ? "craftingCols" : "cols";
        if (tag != null && tag.contains(rowKey) && tag.contains(colKey)) {
            return crafting
                    ? new Layout(clampCraftingRows(tag.getInt(rowKey)), clampCols(tag.getInt(colKey)))
                    : new Layout(clampRows(tag.getInt(rowKey)), clampCols(tag.getInt(colKey)));
        }
        // One-time migration from the old world-scoped SavedData.
        SccTerminalLayouts data = get(player.server);
        Layout legacy = crafting
                ? new Layout(data.craftingRowsOf(player.getUUID()), data.craftingColsOf(player.getUUID()))
                : new Layout(data.rowsOf(player.getUUID()), data.colsOf(player.getUUID()));
        setPlayerLayout(player, crafting, legacy);
        return legacy;
    }

    private static void setPlayerLayout(ServerPlayer player, boolean crafting, Layout layout) {
        CompoundTag current = player.getAttached(PLAYER_LAYOUT);
        CompoundTag tag = current == null ? new CompoundTag() : current.copy();
        if (crafting) {
            tag.putInt("craftingRows", clampCraftingRows(layout.rows()));
            tag.putInt("craftingCols", clampCols(layout.cols()));
        } else {
            tag.putInt("rows", clampRows(layout.rows()));
            tag.putInt("cols", clampCols(layout.cols()));
        }
        player.setAttached(PLAYER_LAYOUT, tag);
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
