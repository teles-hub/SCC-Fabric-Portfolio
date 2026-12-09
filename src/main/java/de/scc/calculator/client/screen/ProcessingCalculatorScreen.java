package de.scc.calculator.client.screen;

import de.scc.calculator.network.ProcessingCalculatorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * Configuration screen for the Processing Calculator family.
 *
 * <p>The original screen was a large per-machine panel. This version keeps the
 * same controls on a compact chassis: machine status, tier energy, progress,
 * lock mode, auto pull/drain, priority, batch, modules and - for advanced
 * calculators - the six side modes and routing resources.</p>
 */
public final class ProcessingCalculatorScreen extends AbstractContainerScreen<ProcessingCalculatorMenu> {
    private static final int ROW = 18;
    private static final int SMALL_W = 12;
    private static final int SMALL_H = 12;
    private static final int BUTTON_W = 34;
    private static final int BUTTON_H = 14;

    private static final int Y_STATUS = 20;
    private static final int Y_CONTROLS = 34;
    private static final int Y_MODULES = 50;
    private static final int Y_PROGRESS = 66;
    private static final int Y_SIDES = 84;
    private static final int Y_RESOURCES = 102;

    public ProcessingCalculatorScreen(ProcessingCalculatorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 246;
        imageHeight = 232;
        titleLabelX = 8;
        titleLabelY = 6;
        inventoryLabelX = 8;
        inventoryLabelY = ProcessingCalculatorMenu.INV_Y - 12;
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    @Override protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccUiTheme.panel(graphics, leftPos + 4, topPos + Y_STATUS - 4, imageWidth - 8, 66);
        SccUiTheme.panel(graphics, leftPos + 4, topPos + Y_SIDES - 4, imageWidth - 8, 46);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + ProcessingCalculatorMenu.INV_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + ProcessingCalculatorMenu.INV_Y + 58, 9, 1);

        smallButton(graphics, 8, Y_CONTROLS, 24, mouseX, mouseY);
        smallButton(graphics, 34, Y_CONTROLS, 30, mouseX, mouseY);
        smallButton(graphics, 66, Y_CONTROLS, 30, mouseX, mouseY);
        smallButton(graphics, 98, Y_CONTROLS, 30, mouseX, mouseY);
        smallButton(graphics, 132, Y_CONTROLS, 30, mouseX, mouseY);
        smallButton(graphics, 164, Y_CONTROLS, 38, mouseX, mouseY);
        smallButton(graphics, 206, Y_CONTROLS, 34, mouseX, mouseY);
        for (int module = 0; module < 3; module++) {
            smallButton(graphics, 8 + module * 30, Y_MODULES, 28, mouseX, mouseY);
        }
        // Progress bar.
        int progress = menu.progress();
        int barX = leftPos + 8;
        int barY = topPos + Y_PROGRESS;
        int barW = imageWidth - 16;
        graphics.fill(barX, barY, barX + barW, barY + 6, SccUiTheme.INNER_LO);
        graphics.fill(barX + 1, barY + 1, barX + 1 + (barW - 2) * progress / 100, barY + 5, SccUiTheme.ACCENT);

        if (menu.advanced()) {
            for (int side = 0; side < 6; side++) {
                smallButton(graphics, 8 + side * 18, Y_SIDES, 16, mouseX, mouseY);
            }
            for (int resource = 0; resource < 3; resource++) {
                smallButton(graphics, 8 + resource * 60, Y_RESOURCES, 56, mouseX, mouseY);
            }
        }
    }

    private void smallButton(GuiGraphics graphics, int relX, int relY, int width, int mouseX, int mouseY) {
        SccUiTheme.button(graphics, leftPos + relX, topPos + relY, width, BUTTON_H,
                hover(mouseX, mouseY, relX, relY, width, BUTTON_H));
    }

    private boolean hover(double mouseX, double mouseY, int relX, int relY, int w, int h) {
        return mouseX >= leftPos + relX && mouseX < leftPos + relX + w
                && mouseY >= topPos + relY && mouseY < topPos + relY + h;
    }

    @Override protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, SccUiTheme.TEXT, false);

        String machine = !menu.present() ? "-" : (menu.hasMachine() ? menu.machineId() : "none");
        SccUiTheme.clipped(graphics, font, machine, 8, Y_STATUS, imageWidth - 80, SccUiTheme.ACCENT);
        String inventory = !menu.present() ? "" : (menu.hasInventory() ? "inv" : "no inv");
        SccUiTheme.clipped(graphics, font, inventory, imageWidth - 64, Y_STATUS, 56,
                menu.hasInventory() ? SccUiTheme.GOOD : SccUiTheme.BAD);

        graphics.drawString(font, "E " + menu.energy() + "/" + menu.capacity(), 8, Y_PROGRESS - 10, SccUiTheme.MUTED, false);
        graphics.drawString(font, menu.tier().id() + "  " + menu.progress() + "%", imageWidth - 90, Y_PROGRESS - 10, SccUiTheme.MUTED, false);

        graphics.drawString(font, lockLabel(), 10, Y_CONTROLS + 3, lockColor(), false);
        graphics.drawString(font, "pull", 36, Y_CONTROLS + 3, menu.hasMachine() ? SccUiTheme.TEXT : SccUiTheme.MUTED, false);
        graphics.drawString(font, "drain", 68, Y_CONTROLS + 3, SccUiTheme.TEXT, false);
        graphics.drawString(font, "prio " + menu.priority(), 100, Y_CONTROLS + 3, SccUiTheme.TEXT, false);
        graphics.drawString(font, "x" + menu.batch(), 134, Y_CONTROLS + 3, SccUiTheme.TEXT, false);
        graphics.drawString(font, "detect", 208, Y_CONTROLS + 3, SccUiTheme.TEXT, false);

        String[] moduleNames = {"route", "supply", "pattern"};
        for (int module = 0; module < 3; module++) {
            boolean on = (menu.modules() & (1 << module)) != 0;
            graphics.drawString(font, moduleNames[module], 10 + module * 30, Y_MODULES + 3,
                    on ? SccUiTheme.GOOD : SccUiTheme.MUTED, false);
        }

        if (menu.advanced()) {
            Direction[] sides = Direction.values();
            for (int side = 0; side < sides.length; side++) {
                int mode = menu.sideMode(side);
                graphics.drawString(font, Integer.toString(mode), 11 + side * 18, Y_SIDES + 3,
                        mode == 0 ? SccUiTheme.MUTED : SccUiTheme.TEXT, false);
            }
            String[] resources = {"item", "fluid", "chem"};
            for (int resource = 0; resource < 3; resource++) {
                boolean manual = menu.resourceManual(resource + 1);
                graphics.drawString(font, resources[resource] + (manual ? "*" : ""),
                        10 + resource * 60, Y_RESOURCES + 3,
                        manual ? SccUiTheme.WARN : SccUiTheme.MUTED, false);
            }
        }
        graphics.drawString(font, Component.translatable("container.inventory"), 8, inventoryLabelY, SccUiTheme.MUTED, false);
    }

    private String lockLabel() {
        return switch (menu.lockOrdinal()) {
            case 1 -> "lock";
            case 2 -> "empty";
            case 3 -> "redst";
            default -> "free";
        };
    }

    private int lockColor() {
        return menu.lockOrdinal() == 0 ? SccUiTheme.MUTED : SccUiTheme.WARN;
    }

    /** Virtual module index under the mouse, or -1. */
    private int moduleAt(double mouseX, double mouseY) {
        if (mouseY < topPos + Y_MODULES || mouseY >= topPos + Y_MODULES + BUTTON_H) return -1;
        for (int module = 0; module < 3; module++) {
            int x = leftPos + 8 + module * 30;
            if (mouseX >= x && mouseX < x + 28) return module;
        }
        return -1;
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int module = moduleAt(mouseX, mouseY);
        // Always render: an open picker or order dialog must survive the mouse
        // leaving the module button.
        ModuleSlotClient.render(this, menu, graphics, mouseX, mouseY,
                module < 0 ? ModuleSlotClient.NONE : -1 - module, false);
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ModuleSlotClient.keyPressed(this, keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Routed for both buttons and even outside a module button, so an open
        // picker or order dialog can still be dismissed/confirmed.
        int clickedModule = moduleAt(mouseX, mouseY);
        if (ModuleSlotClient.mouseClicked(this, menu,
                clickedModule < 0 ? ModuleSlotClient.NONE : -1 - clickedModule, mouseX, mouseY, button)) {
            return true;
        }
        if (button == 0) {
            if (hover(mouseX, mouseY, 8, Y_CONTROLS, 24, BUTTON_H)) { send(ProcessingCalculatorMenu.ACTION_LOCK); return true; }
            if (hover(mouseX, mouseY, 34, Y_CONTROLS, 30, BUTTON_H)) { send(ProcessingCalculatorMenu.ACTION_AUTOPULL); return true; }
            if (hover(mouseX, mouseY, 66, Y_CONTROLS, 30, BUTTON_H)) { send(ProcessingCalculatorMenu.ACTION_AUTODRAIN); return true; }
            if (hover(mouseX, mouseY, 98, Y_CONTROLS, 30, BUTTON_H)) { send(ProcessingCalculatorMenu.ACTION_PRIORITY_DOWN); return true; }
            if (hover(mouseX, mouseY, 132, Y_CONTROLS, 30, BUTTON_H)) { send(ProcessingCalculatorMenu.ACTION_PRIORITY_UP); return true; }
            if (hover(mouseX, mouseY, 164, Y_CONTROLS, 40, BUTTON_H)) { send(ProcessingCalculatorMenu.ACTION_BATCH); return true; }
            if (hover(mouseX, mouseY, 206, Y_CONTROLS, 34, BUTTON_H)) { send(ProcessingCalculatorMenu.ACTION_DETECT); return true; }
            if (menu.advanced()) {
                for (int side = 0; side < 6; side++) {
                    if (hover(mouseX, mouseY, 8 + side * 18, Y_SIDES, 16, BUTTON_H)) {
                        send(ProcessingCalculatorMenu.ACTION_SIDE_BASE + side);
                        return true;
                    }
                }
                for (int resource = 0; resource < 3; resource++) {
                    if (hover(mouseX, mouseY, 8 + resource * 60, Y_RESOURCES, 56, BUTTON_H)) {
                        send(ProcessingCalculatorMenu.ACTION_RES_ALL + resource);
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
