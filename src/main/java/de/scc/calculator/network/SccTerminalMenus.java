package de.scc.calculator.network;

import de.scc.calculator.network.payload.TerminalLayoutPayload;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;

/**
 * Persists and applies the per-player terminal grid geometry.
 *
 * <p>1.6.5 stored rows/cols in player NBT and reopened the terminal menu after a
 * resize. Fabric keeps the same values in {@link SccTerminalLayouts} and reopens
 * the matching menu so both sides rebuild identical slot coordinates. The
 * storage and crafting terminals use independent buckets, exactly like the
 * original {@code TerminalLayoutPayload} kind field.</p>
 */
public final class SccTerminalMenus {
    private SccTerminalMenus() { }

    public static void applyLayout(ServerPlayer player, BlockPos pos, int kind,
                                   int rows, int cols) {
        if (kind == TerminalLayoutPayload.CRAFTING) {
            applyCraftingLayout(player, pos, rows, cols);
        } else {
            applyStorageLayout(player, pos, rows, cols);
        }
    }

    private static void applyStorageLayout(ServerPlayer player, BlockPos pos,
                                           int rows, int cols) {
        int safeRows = SccTerminalLayouts.clampRows(rows);
        int safeCols = SccTerminalLayouts.clampCols(cols);
        SccTerminalLayouts.get(player.server).set(player.getUUID(), safeRows, safeCols);

        if (!(player.containerMenu instanceof SccTerminalMenu menu) || !menu.pos().equals(pos)) return;
        if (menu.wireless() && WirelessAccess.findTerminal(player, false).isEmpty()) return;

        var dimension = menu.remoteDimension() == null ? player.level().dimension() : menu.remoteDimension();
        var data = new TerminalMenuOpenData(pos, dimension,
                menu.wireless(), menu.wirelessCrafting(), safeRows, safeCols);
        player.closeContainer();
        PlatformMenuHelper.openExtendedMenu(player,
                new SimpleMenuProvider((id, inventory, user) ->
                        new SccTerminalMenu(id, inventory, data),
                        Component.translatable("scc.gui.terminal.title")), data);
    }

    private static void applyCraftingLayout(ServerPlayer player, BlockPos pos,
                                            int rows, int cols) {
        int safeRows = SccTerminalLayouts.clampCraftingRows(rows);
        int safeCols = SccTerminalLayouts.clampCols(cols);
        SccTerminalLayouts.get(player.server).setCrafting(player.getUUID(), safeRows, safeCols);

        if (!(player.containerMenu instanceof SccCraftingTerminalMenu menu)
                || !menu.pos().equals(pos)) return;
        if (menu.wireless() && WirelessAccess.findTerminal(player, true).isEmpty()) return;

        var dimension = menu.remoteDimension() == null ? player.level().dimension() : menu.remoteDimension();
        var data = new TerminalMenuOpenData(pos, dimension,
                menu.wireless(), true, safeRows, safeCols);
        player.closeContainer();
        PlatformMenuHelper.openExtendedMenu(player,
                new SimpleMenuProvider((id, inventory, user) ->
                        new SccCraftingTerminalMenu(id, inventory, data),
                        Component.translatable("scc.gui.crafting_terminal.title")), data);
    }
}
