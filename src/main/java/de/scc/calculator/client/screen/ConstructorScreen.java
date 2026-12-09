package de.scc.calculator.client.screen;

import de.scc.calculator.network.ConstructorFilter;
import de.scc.calculator.network.ConstructorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Fabric Constructor screen. The nine filter slots are ghost slots backed by
 * menu buttons; the stage previews which entry will be used next.
 */
public final class ConstructorScreen extends AbstractContainerScreen<ConstructorMenu> {
    private static final int SLOT_X = 8;
    private static final int SLOTS_Y = 84;
    private static final int EVERY_Y = 66;
    private static final int SMALL_W = 14;
    private static final int SMALL_H = 14;

    private int modeX;
    private int modeY;
    private int orderX;
    private int turnX;
    private int everyMinusX;
    private int everyPlusX;
    private int everyY;

    public ConstructorScreen(ConstructorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 190;
        titleLabelX = 8;
        titleLabelY = 4;
        inventoryLabelX = -10_000;
        inventoryLabelY = -10_000;
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccUiTheme.panel(graphics, leftPos + 4, topPos + 18, imageWidth - 8, 44);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + SLOTS_Y, 9, 1);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + ConstructorMenu.INV_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 166, 9, 1);

        everyY = topPos + EVERY_Y;
        everyMinusX = leftPos + imageWidth - 8 - 30;
        everyPlusX = everyMinusX + 16;
        turnX = everyMinusX - 18;
        modeX = leftPos + 8;
        modeY = topPos + 46;
        orderX = leftPos + 52;

        button(graphics, everyMinusX, everyY, SMALL_W, SMALL_H, mouseX, mouseY);
        button(graphics, everyPlusX, everyY, SMALL_W, SMALL_H, mouseX, mouseY);
        button(graphics, turnX, everyY, SMALL_W, SMALL_H, mouseX, mouseY);
        button(graphics, modeX, modeY, 40, 12, mouseX, mouseY);
        button(graphics, orderX, modeY, 40, 12, mouseX, mouseY);
        drawStage(graphics);
    }

    private void button(GuiGraphics graphics, int x, int y, int w, int h, int mouseX, int mouseY) {
        SccUiTheme.button(graphics, x, y, w, h, hover(mouseX, mouseY, x, y, w, h));
    }

    private void drawStage(GuiGraphics graphics) {
        int centerX = leftPos + 122;
        int centerY = topPos + 40;
        int accent = menu.hasConstructor() ? SccUiTheme.ACCENT : SccUiTheme.MUTED;
        graphics.fill(centerX - 24, centerY + 9, centerX + 24, centerY + 11, SccUiTheme.BORDER);
        graphics.fill(centerX - 20, centerY - 10, centerX + 20, centerY - 9, accent);
        graphics.renderItem(previewStack(), centerX - 8, centerY - 18);
        String placed = Component.translatable("scc.gui.constructor.placed").getString()
                + " " + (menu.hasConstructor() ? menu.placed() : 0L);
        SccUiTheme.clipped(graphics, font, placed, 8, topPos + 22, 100, SccUiTheme.MUTED);
    }

    private ItemStack previewStack() {
        if (!menu.hasConstructor()) return new ItemStack(Items.STONE);
        for (int i = 0; i < ConstructorFilter.SLOTS; i++) {
            Item icon = menu.filterIcon(i);
            if (icon != null) return new ItemStack(icon);
        }
        return new ItemStack(Items.STONE);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 8, 5, SccUiTheme.TEXT, false);
        boolean present = menu.hasConstructor();
        String mode = Component.translatable("scc.gui.constructor.mode."
                + (present ? menu.mode().id() : "place")).getString();
        String order = Component.translatable("scc.gui.constructor.order."
                + (present ? menu.order().id() : "first")).getString();
        SccUiTheme.clipped(graphics, font, mode, 10, 48, 38, SccUiTheme.TEXT);
        SccUiTheme.clipped(graphics, font, order, 54, 48, 38, SccUiTheme.TEXT);
        graphics.drawString(font, "-", everyMinusX - leftPos + 5, EVERY_Y + 4, SccUiTheme.TEXT, false);
        graphics.drawString(font, "+", everyPlusX - leftPos + 5, EVERY_Y + 4, SccUiTheme.TEXT, false);
        graphics.drawString(font, ">", turnX - leftPos + 5, EVERY_Y + 4, SccUiTheme.TEXT, false);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.constructor.every", present ? menu.every() : 10).getString(),
                8, EVERY_Y + 3, imageWidth - 16 - 52, SccUiTheme.TEXT);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        drawFilterIcons(graphics);
        renderTooltip(graphics, mouseX, mouseY);
        drawButtonTooltip(graphics, mouseX, mouseY);
    }

    private void drawFilterIcons(GuiGraphics graphics) {
        for (int i = 0; i < ConstructorFilter.SLOTS; i++) {
            Item icon = menu.filterIcon(i);
            if (icon == null) continue;
            graphics.renderItem(new ItemStack(icon), leftPos + SLOT_X + i * 18 + 1, topPos + SLOTS_Y + 1);
        }
    }

    private void drawButtonTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (hover(mouseX, mouseY, modeX, modeY, 40, 12)) {
            tooltip(graphics, "scc.gui.constructor.mode.tip", mouseX, mouseY);
        } else if (hover(mouseX, mouseY, orderX, modeY, 40, 12)) {
            tooltip(graphics, "scc.gui.constructor.order.tip", mouseX, mouseY);
        } else if (hover(mouseX, mouseY, everyMinusX, everyY, SMALL_W, SMALL_H)) {
            tooltip(graphics, "scc.gui.constructor.every.less", mouseX, mouseY);
        } else if (hover(mouseX, mouseY, everyPlusX, everyY, SMALL_W, SMALL_H)) {
            tooltip(graphics, "scc.gui.constructor.every.more", mouseX, mouseY);
        } else if (hover(mouseX, mouseY, turnX, everyY, SMALL_W, SMALL_H)) {
            tooltip(graphics, "scc.gui.turn.tip.constructor", mouseX, mouseY);
        } else if (slotAt(mouseX, mouseY) >= 0) {
            tooltip(graphics, "scc.gui.constructor.slot.tip", mouseX, mouseY);
        }
    }

    private void tooltip(GuiGraphics graphics, String key, int mouseX, int mouseY) {
        graphics.renderTooltip(font, Component.translatable(key), mouseX, mouseY);
    }

    private int slotAt(double mouseX, double mouseY) {
        if (mouseY < topPos + SLOTS_Y || mouseY >= topPos + SLOTS_Y + 18) return -1;
        int relative = (int) (mouseX - (leftPos + SLOT_X));
        return relative >= 0 && relative < 162 ? relative / 18 : -1;
    }

    private boolean hover(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (hover((int) mouseX, (int) mouseY, modeX, modeY, 40, 12)) { send(ConstructorMenu.ACTION_MODE); return true; }
            if (hover((int) mouseX, (int) mouseY, orderX, modeY, 40, 12)) { send(ConstructorMenu.ACTION_ORDER); return true; }
            if (hover((int) mouseX, (int) mouseY, everyMinusX, everyY, SMALL_W, SMALL_H)) {
                if (menu.hasConstructor()) send(ConstructorMenu.everyButton(Math.max(1, menu.every() - 1)));
                return true;
            }
            if (hover((int) mouseX, (int) mouseY, everyPlusX, everyY, SMALL_W, SMALL_H)) {
                if (menu.hasConstructor()) send(ConstructorMenu.everyButton(Math.min(100, menu.every() + 1)));
                return true;
            }
            if (hover((int) mouseX, (int) mouseY, turnX, everyY, SMALL_W, SMALL_H)) { send(ConstructorMenu.ACTION_TURN); return true; }
        }
        int slot = slotAt(mouseX, mouseY);
        if (slot >= 0) {
            send(button == 1 ? ConstructorMenu.ACTION_FILTER_CLEAR + slot : ConstructorMenu.ACTION_FILTER_SET + slot);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
