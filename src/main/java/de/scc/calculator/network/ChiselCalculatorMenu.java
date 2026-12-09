package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Chisel Calculator menu.
 *
 * <p>The original screen has no item slots: items enter and leave through the
 * station's item capability. The menu only carries the nine display values
 * (state, input, output, made, waiting, priority) and the two priority buttons.
 * Values are published from the server block entity on every broadcast, the
 * same contract as the port's Processing Calculator menu.</p>
 */
public final class ChiselCalculatorMenu extends AbstractContainerMenu {
    public static final int D_STATE = 0;
    public static final int D_IN_LO = 1;
    public static final int D_IN_HI = 2;
    public static final int D_OUT_LO = 3;
    public static final int D_OUT_HI = 4;
    public static final int D_MADE_LO = 5;
    public static final int D_MADE_HI = 6;
    public static final int D_WAITING = 7;
    public static final int D_PRIORITY = 8;
    public static final int DATA = 9;
    public static final int ACTION_PRIO_MINUS = 0;
    public static final int ACTION_PRIO_PLUS = 100;

    private final BlockPos pos;
    private final Player player;
    private final DataSlot[] data = new DataSlot[DATA];

    public ChiselCalculatorMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(ChiselCalculatorRegistry.CHISEL_CALCULATOR_MENU.get(), containerId);
        this.pos = pos.immutable();
        this.player = inventory.player;
        for (int index = 0; index < DATA; index++) {
            data[index] = DataSlot.standalone();
            addDataSlot(data[index]);
        }
    }

    public BlockPos pos() {
        return pos;
    }

    @Nullable
    public ChiselCalculatorBlockEntity calculator() {
        if (player == null || player.level() == null) return null;
        return ProcessingCalculatorBlockEntity.findAt(player.level(), pos)
                instanceof ChiselCalculatorBlockEntity chisel ? chisel : null;
    }

    private static int idOf(ItemStack stack) {
        return stack.isEmpty() ? 0 : BuiltInRegistries.ITEM.getId(stack.getItem()) + 1;
    }

    @Override
    public void broadcastChanges() {
        if (player != null && player.level() != null && !player.level().isClientSide) {
            ChiselCalculatorBlockEntity calculator = calculator();
            if (calculator != null) publish(calculator);
        }
        super.broadcastChanges();
    }

    private void publish(ChiselCalculatorBlockEntity calculator) {
        long made = Math.min(Integer.MAX_VALUE, calculator.made());
        ItemStack input = calculator.working();
        ItemStack shown = calculator.target();
        if (shown.isEmpty()) shown = calculator.lastMade();
        data[D_STATE].set(calculator.chiselState());
        data[D_IN_LO].set(idOf(input) & 0xFFFF);
        data[D_IN_HI].set(idOf(input) >>> 16 & 0xFFFF);
        data[D_OUT_LO].set(idOf(shown) & 0xFFFF);
        data[D_OUT_HI].set(idOf(shown) >>> 16 & 0xFFFF);
        data[D_MADE_LO].set((int) (made & 0xFFFFL));
        data[D_MADE_HI].set((int) (made >>> 16 & 0xFFFFL));
        data[D_WAITING].set(Math.min(32767, calculator.waiting()));
        data[D_PRIORITY].set(calculator.priority());
    }

    public int state() {
        return data[D_STATE].get();
    }

    private ItemStack item(int low, int high) {
        int id = data[low].get() & 0xFFFF | (data[high].get() & 0xFFFF) << 16;
        return id <= 0 ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.byId(id - 1));
    }

    public ItemStack input() {
        return item(D_IN_LO, D_IN_HI);
    }

    public ItemStack output() {
        return item(D_OUT_LO, D_OUT_HI);
    }

    public long made() {
        return data[D_MADE_LO].get() & 0xFFFFL | (data[D_MADE_HI].get() & 0xFFFFL) << 16;
    }

    public int waiting() {
        return data[D_WAITING].get();
    }

    public int priority() {
        return (short) data[D_PRIORITY].get();
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) return true;
        ChiselCalculatorBlockEntity calculator = calculator();
        if (calculator == null || !stillValid(player)) return false;
        if (id >= ACTION_PRIO_PLUS && id < ACTION_PRIO_PLUS + 100) {
            calculator.setPriority(calculator.priority() + Math.max(1, id - ACTION_PRIO_PLUS));
            return true;
        }
        if (id >= ACTION_PRIO_MINUS && id < ACTION_PRIO_MINUS + 100) {
            calculator.setPriority(calculator.priority() - Math.max(1, id - ACTION_PRIO_MINUS));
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
        return calculator() != null
                && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }
}
