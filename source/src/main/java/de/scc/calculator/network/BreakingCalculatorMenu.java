package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccItemStackHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Menu of the Breaking Calculator. The tool slot and the player inventory use
 * the original coordinates; the 27 filter entries are edited by the screen
 * through {@code BreakingFilterPayload}, exactly like the original.
 */
public class BreakingCalculatorMenu extends AbstractContainerMenu {
    public static final int STAGE_Y = 18;
    public static final int STAGE_H = 44;
    public static final int FILTER_X = 8;
    public static final int FILTER_Y = 68;
    public static final int FILTER_COLS = 9;
    public static final int TOOL_X = 14;
    public static final int TOOL_Y = 32;
    public static final int CONTROL_Y = 125;
    public static final int INV_Y = 140;
    public static final int ACTION_REDSTONE = 0;
    public static final int ACTION_KEEP_TOOL = 1;
    public static final int ACTION_OVERDRIVE = 2;

    private final BlockPos pos;

    public BreakingCalculatorMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(BreakingCalculatorRegistry.BREAKING_MENU.get(), containerId);
        this.pos = pos;
        Level level = inventory.player.level();
        BreakingCalculatorBlockEntity calculator = BreakingCalculatorBlockEntity.findAt(level, pos);
        SccItemStackHandler tool = calculator != null ? calculator.toolSlot() : new SccItemStackHandler(1);
        addSlot(new ToolSlot(tool, TOOL_X, TOOL_Y));
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9,
                        8 + column * 18, INV_Y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 8 + column * 18, INV_Y + 58));
        }
    }

    public BlockPos pos() {
        return pos;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        Level level = player.level();
        if (level.isClientSide) return true;
        if (!(BreakingCalculatorBlockEntity.findAt(level, pos) instanceof BreakingCalculatorBlockEntity calculator)) {
            return false;
        }
        if (id == ACTION_REDSTONE) {
            calculator.setRedstone(calculator.redstone() + 1);
            return true;
        }
        if (id == ACTION_KEEP_TOOL) {
            calculator.setKeepTool(!calculator.keepTool());
            return true;
        }
        if (id == ACTION_OVERDRIVE) {
            if (!BreakingOverdrive.available(calculator.grade())) return false;
            calculator.setOverdriveOn(!calculator.overdriveOn());
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        boolean fromTool = index == 0 && slot instanceof ToolSlot;
        if (fromTool) {
            if (!moveItemStackTo(stack, 1, slots.size(), true)) return ItemStack.EMPTY;
            slot.setChanged();
            return ItemStack.EMPTY;
        }
        Level level = player.level();
        if (!level.isClientSide
                && BreakingCalculatorBlockEntity.findAt(level, pos) instanceof BreakingCalculatorBlockEntity calculator
                && Block.byItem(stack.getItem()) != Blocks.AIR) {
            calculator.addFilter(stack);
            return ItemStack.EMPTY;
        }
        if (!moveItemStackTo(stack, 0, 1, false)) return ItemStack.EMPTY;
        slot.setChanged();
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return BreakingCalculatorBlockEntity.findAt(player.level(), pos) != null
                && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }

    /** Slot view over the block entity's single-slot tool handler. */
    private static final class ToolSlot extends Slot {
        private final SccItemStackHandler handler;

        ToolSlot(SccItemStackHandler handler, int x, int y) {
            super(new SimpleContainer(1), 0, x, y);
            this.handler = handler;
        }

        @Override public ItemStack getItem() { return handler.getStackInSlot(0); }
        @Override public boolean hasItem() { return !handler.getStackInSlot(0).isEmpty(); }
        @Override public void set(ItemStack stack) { handler.setStackInSlot(0, stack); }
        @Override public ItemStack remove(int amount) { return handler.extractItem(0, amount, false); }
        @Override public boolean mayPlace(ItemStack stack) { return handler.isItemValid(0, stack); }
        @Override public int getMaxStackSize() { return 1; }
        @Override public void setChanged() { }
    }
}
