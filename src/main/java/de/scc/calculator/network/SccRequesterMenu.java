package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.registry.SccMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Server-authoritative Requester menu.
 *
 * <p>Rules are edited through integer menu buttons only, so no custom payload
 * is needed and every mutation is validated on the server. The item of a rule
 * is taken from the player's held stack when the pick button is pressed.</p>
 */
public final class SccRequesterMenu extends AbstractContainerMenu {
    public static final int ACTION_PICK_BASE = 100_000;
    public static final int ACTION_AMOUNT_DOWN_BASE = 200_000;
    public static final int ACTION_AMOUNT_UP_BASE = 210_000;
    public static final int ACTION_INTERVAL_PREV_BASE = 300_000;
    public static final int ACTION_INTERVAL_NEXT_BASE = 310_000;
    public static final int ACTION_BATCH_PREV_BASE = 400_000;
    public static final int ACTION_BATCH_NEXT_BASE = 410_000;
    public static final int ACTION_TOGGLE_BASE = 500_000;
    public static final int ACTION_CLEAR_BASE = 600_000;
    public static final int ACTION_QUIET = 700_000;
    public static final int ROW_STRIDE = 100;
    public static final int INV_Y = 137;

    private final BlockPos pos;
    private final Player player;

    public SccRequesterMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(SccMenus.REQUESTER.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        8 + column * 18, INV_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, 195));
        }
    }

    public BlockPos pos() { return pos; }

    public SccRequesterBlockEntity requester() {
        return player.level().getBlockEntity(pos) instanceof SccRequesterBlockEntity requester
                ? requester : null;
    }

    public static int pickButton(int row) { return ACTION_PICK_BASE + row * ROW_STRIDE; }
    public static int amountDownButton(int row) { return ACTION_AMOUNT_DOWN_BASE + row * ROW_STRIDE; }
    public static int amountUpButton(int row) { return ACTION_AMOUNT_UP_BASE + row * ROW_STRIDE; }
    public static int intervalPrevButton(int row) { return ACTION_INTERVAL_PREV_BASE + row * ROW_STRIDE; }
    public static int intervalNextButton(int row) { return ACTION_INTERVAL_NEXT_BASE + row * ROW_STRIDE; }
    public static int batchPrevButton(int row) { return ACTION_BATCH_PREV_BASE + row * ROW_STRIDE; }
    public static int batchNextButton(int row) { return ACTION_BATCH_NEXT_BASE + row * ROW_STRIDE; }
    public static int toggleButton(int row) { return ACTION_TOGGLE_BASE + row * ROW_STRIDE; }
    public static int clearButton(int row) { return ACTION_CLEAR_BASE + row * ROW_STRIDE; }

    /** Amount increment used by both buttons and the mouse wheel. */
    public static long amountStep(long amount) {
        if (amount < 64L) return 1L;
        if (amount < 512L) return 8L;
        if (amount < 8_192L) return 64L;
        if (amount < 65_536L) return 512L;
        return 4_096L;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) return true;
        SccRequesterBlockEntity requester = requester();
        if (requester == null || !stillValid(player)) return false;

        int row = rowOf(id);
        if (id == ACTION_QUIET) {
            requester.toggleQuiet();
            return true;
        }
        if (row < 0) return false;

        if (inRange(id, ACTION_PICK_BASE)) {
            pick(requester, row, player);
            return true;
        }
        if (inRange(id, ACTION_AMOUNT_DOWN_BASE) || inRange(id, ACTION_AMOUNT_UP_BASE)) {
            SccRequesterBlockEntity.Row rule = requester.row(row);
            long step = amountStep(rule.amount);
            long next = inRange(id, ACTION_AMOUNT_UP_BASE)
                    ? rule.amount + step : rule.amount - step;
            requester.setAmount(row, next);
            return true;
        }
        if (inRange(id, ACTION_INTERVAL_PREV_BASE) || inRange(id, ACTION_INTERVAL_NEXT_BASE)) {
            int direction = inRange(id, ACTION_INTERVAL_NEXT_BASE) ? 1 : -1;
            int next = requester.row(row).interval + direction;
            if (next < 0) next = SccRequesterBlockEntity.INTERVALS.length - 1;
            if (next >= SccRequesterBlockEntity.INTERVALS.length) next = 0;
            requester.setInterval(row, next);
            return true;
        }
        if (inRange(id, ACTION_BATCH_PREV_BASE) || inRange(id, ACTION_BATCH_NEXT_BASE)) {
            int direction = inRange(id, ACTION_BATCH_NEXT_BASE) ? 1 : -1;
            requester.setBatch(row, requester.row(row).nextBatch(direction));
            return true;
        }
        if (inRange(id, ACTION_TOGGLE_BASE)) {
            requester.toggle(row);
            return true;
        }
        if (inRange(id, ACTION_CLEAR_BASE)) {
            requester.clearRow(row);
            return true;
        }
        return false;
    }

    private void pick(SccRequesterBlockEntity requester, int row, Player player) {
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) held = player.getOffhandItem();
        if (held.isEmpty()) return;
        StackKey key;
        try {
            key = StackKey.of(held);
        } catch (RuntimeException ignored) {
            return;
        }
        if (key == null) return;
        SccRequesterBlockEntity.Row rule = requester.row(row);
        boolean same = rule.item != null && rule.item.equals(key);
        requester.setItem(row, key);
        if (!same && requester.row(row).item != null) {
            requester.setAmount(row, Math.min(SccRequesterBlockEntity.MAX_AMOUNT, held.getCount()));
        }
        requester.setEnabled(row, true);
    }

    private static int rowOf(int id) {
        for (int base : new int[]{ACTION_PICK_BASE, ACTION_AMOUNT_DOWN_BASE, ACTION_AMOUNT_UP_BASE,
                ACTION_INTERVAL_PREV_BASE, ACTION_INTERVAL_NEXT_BASE, ACTION_BATCH_PREV_BASE,
                ACTION_BATCH_NEXT_BASE, ACTION_TOGGLE_BASE, ACTION_CLEAR_BASE}) {
            if (id >= base && id < base + SccRequesterBlockEntity.ROWS * ROW_STRIDE) {
                int row = (id - base) / ROW_STRIDE;
                return 0 <= row && row < SccRequesterBlockEntity.ROWS ? row : -1;
            }
        }
        return -1;
    }

    private static boolean inRange(int id, int base) {
        return id >= base && id < base + SccRequesterBlockEntity.ROWS * ROW_STRIDE;
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        if (!source.hasItem()) return ItemStack.EMPTY;
        ItemStack original = source.getItem().copy();
        ItemStack moving = source.getItem();
        // This menu only holds the player inventory: 0-26 main, 27-35 hotbar.
        if (index < 27) {
            if (!moveItemStackTo(moving, 27, 36, false)) return ItemStack.EMPTY;
        } else if (index < 36) {
            if (!moveItemStackTo(moving, 0, 27, false)) return ItemStack.EMPTY;
        } else {
            return ItemStack.EMPTY;
        }
        if (moving.isEmpty()) source.set(ItemStack.EMPTY); else source.setChanged();
        return original;
    }

    @Override public boolean stillValid(Player player) {
        return requester() != null && player.blockPosition().distSqr(pos) <= 64.0D;
    }
}
