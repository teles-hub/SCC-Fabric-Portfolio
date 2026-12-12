package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Security Terminal editor menu. It has no slots: every action is an integer
 * menu button so the server validates it against the terminal's access list.
 * Text typed in the screen is replayed as one button per character because
 * this slice has no registered custom payload.
 */
public final class SecurityTerminalMenu extends AbstractContainerMenu {
    public static final int CLAIM = 1;
    public static final int TOGGLE_ENABLED = 2;
    public static final int ADD_PLAYER = 3;
    public static final int ADD_TEAM = 4;
    public static final int CLEAR_NAME = 5;
    public static final int REFRESH = 6;

    public static final int REMOVE_BASE = 10_000;
    public static final int RIGHTS_BASE = 100_000;
    public static final int CHAR_BASE = 1_000_000;
    public static final int MAX_NAME = 64;

    private final BlockPos pos;
    private final Player player;
    private final StringBuilder pendingName = new StringBuilder();

    public SecurityTerminalMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.SECURITY_TERMINAL.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
    }

    public BlockPos pos() {
        return pos;
    }

    @Nullable
    public SecurityTerminalBlockEntity terminal() {
        return SecurityTerminalBlockEntity.find(player.level(), pos, null);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) return true;
        SecurityTerminalBlockEntity terminal = terminal();
        if (terminal == null || !stillValid(player) || !terminal.mayManage(player)) return false;

        if (id == CLAIM) {
            terminal.claim(player);
            return true;
        }
        if (id == TOGGLE_ENABLED) {
            terminal.toggleEnabled();
            return true;
        }
        if (id == CLEAR_NAME) {
            pendingName.setLength(0);
            return true;
        }
        if (id == ADD_PLAYER) {
            String name = pendingName.toString().trim();
            pendingName.setLength(0);
            return !name.isEmpty() && terminal.addPlayer(name, SecurityTerminalAcl.Right.ALL);
        }
        if (id == ADD_TEAM) {
            String name = pendingName.toString().trim();
            pendingName.setLength(0);
            if (name.isEmpty()) return false;
            terminal.addTeam(name, SecurityTerminalAcl.Right.ALL);
            return true;
        }
        if (id == REFRESH) {
            terminal.setChanged();
            terminal.sync();
            return true;
        }
        if (id >= CHAR_BASE) {
            char typed = (char) (id - CHAR_BASE);
            if (pendingName.length() < MAX_NAME) pendingName.append(typed);
            return true;
        }
        List<SecurityTerminalAcl.Row> rows = terminal.rows();
        if (id >= RIGHTS_BASE) {
            int index = id - RIGHTS_BASE;
            int row = index / 4;
            int right = index % 4;
            if (row < 0 || row >= rows.size()) return false;
            terminal.toggleRowRight(rows.get(row), SecurityTerminalAcl.Right.values()[right]);
            return true;
        }
        if (id >= REMOVE_BASE) {
            int row = id - REMOVE_BASE;
            if (row < 0 || row >= rows.size()) return false;
            terminal.removeRow(rows.get(row));
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.blockPosition().distSqr(pos) <= 64.0D && terminal() != null;
    }
}
