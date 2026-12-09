package de.scc.calculator.client.screen;

import de.scc.calculator.network.ConstructorFilter;
import de.scc.calculator.network.DestructorBlockEntity;
import de.scc.calculator.network.DestructorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/** Fabric Destructor screen: tool slot, filter ghost slots, interval and status. */
public final class DestructorScreen extends AbstractContainerScreen<DestructorMenu> {
    private static final int SLOT_X = 8;
    private static final int SLOTS_Y = 84;
    private static final int STATUS_Y = 107;
    private static final int EVERY_Y = 66;
    private static final int BUTTON_W = 14;
    private static final int BUTTON_H = 14;

    private int everyMinusX;
    private int everyPlusX;
    private int turnX;

    public DestructorScreen(DestructorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 204;
        titleLabelX = 8;
        titleLabelY = 4;
        inventoryLabelX = -10_000;
        inventoryLabelY = -10_000;
    }

    @Nullable
    private DestructorBlockEntity destructor() {
        return menu.destructor();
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
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + DestructorMenu.INV_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 180, 9, 1);
        drawSlot(graphics, leftPos + DestructorMenu.TOOL_X, topPos + DestructorMenu.TOOL_Y);

        int everyY = topPos + EVERY_Y;
        everyMinusX = leftPos + imageWidth - 8 - 30;
        everyPlusX = everyMinusX + 16;
        turnX = everyMinusX - 18;
        SccUiTheme.button(graphics, everyMinusX, everyY, BUTTON_W, BUTTON_H, hover(mouseX, mouseY, everyMinusX, everyY, BUTTON_W, BUTTON_H));
        SccUiTheme.button(graphics, everyPlusX, everyY, BUTTON_W, BUTTON_H, hover(mouseX, mouseY, everyPlusX, everyY, BUTTON_W, BUTTON_H));
        SccUiTheme.button(graphics, turnX, everyY, BUTTON_W, BUTTON_H, hover(mouseX, mouseY, turnX, everyY, BUTTON_W, BUTTON_H));
        drawStage(graphics);
    }

    private void drawSlot(GuiGraphics graphics, int x, int y) {
        graphics.fill(x - 1, y - 1, x + 17, y + 17, SccUiTheme.SLOT_FACE);
        graphics.fill(x - 1, y - 1, x + 17, y, SccUiTheme.SLOT_EDGE_LO);
        graphics.fill(x - 1, y - 1, x, y + 17, SccUiTheme.SLOT_EDGE_LO);
        graphics.fill(x + 16, y, x + 17, y + 17, SccUiTheme.SLOT_EDGE_HI);
        graphics.fill(x, y + 16, x + 17, y + 17, SccUiTheme.SLOT_EDGE_HI);
    }

    private void drawStage(GuiGraphics graphics) {
        DestructorBlockEntity destructor = destructor();
        int centerX = leftPos + 60;
        int centerY = topPos + 40;
        int accent = destructor == null ? SccUiTheme.MUTED : SccUiTheme.ACCENT;
        graphics.fill(centerX - 26, centerY - 1, centerX + 26, centerY + 1, SccUiTheme.BORDER);
        graphics.fill(centerX - 22, centerY + 10, centerX + 22, centerY + 11, accent);
        ItemStack preview = new ItemStack(Items.STONE);
        if (destructor != null && !destructor.tool().isEmpty()) preview = destructor.tool();
        graphics.renderItem(preview, centerX - 8, centerY - 14);
        String broken = Component.translatable("scc.gui.destructor.broken").getString()
                + " " + (destructor == null ? 0L : destructor.broken());
        SccUiTheme.clipped(graphics, font, broken, leftPos + imageWidth - 64, topPos + 24, 60, SccUiTheme.MUTED);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        DestructorBlockEntity destructor = destructor();
        graphics.drawString(font, title, 8, 5, SccUiTheme.TEXT, false);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.constructor.every", destructor == null ? 10 : destructor.every()).getString(),
                8, EVERY_Y + 3, imageWidth - 16 - 52, SccUiTheme.TEXT);
        graphics.drawString(font, "-", everyMinusX - leftPos + 5, EVERY_Y + 4, SccUiTheme.TEXT, false);
        graphics.drawString(font, "+", everyPlusX - leftPos + 5, EVERY_Y + 4, SccUiTheme.TEXT, false);
        graphics.drawString(font, ">", turnX - leftPos + 5, EVERY_Y + 4, SccUiTheme.TEXT, false);
        String status = destructor == null || destructor.status().isEmpty()
                ? "" : Component.translatable("scc.gui.destructor.status." + destructor.status()).getString();
        int color = "working".equals(destructor == null ? "" : destructor.status()) ? SccUiTheme.GOOD : SccUiTheme.MUTED;
        SccUiTheme.clipped(graphics, font, status, 8, STATUS_Y + 2, imageWidth - 16, color);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        drawFilterIcons(graphics);
        renderTooltip(graphics, mouseX, mouseY);
        drawTooltips(graphics, mouseX, mouseY);
    }

    private void drawFilterIcons(GuiGraphics graphics) {
        DestructorBlockEntity destructor = destructor();
        for (int i = 0; i < ConstructorFilter.SLOTS; i++) {
            String entry = destructor == null ? null : destructor.filter().entry(i);
            Item icon = ConstructorFilter.iconOf(entry);
            if (icon == null) continue;
            graphics.renderItem(new ItemStack(icon), leftPos + SLOT_X + i * 18 + 1, topPos + SLOTS_Y + 1);
        }
    }

    private void drawTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (hover(mouseX, mouseY, everyMinusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H)) {
            tooltip(graphics, "scc.gui.constructor.every.less", mouseX, mouseY);
        } else if (hover(mouseX, mouseY, everyPlusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H)) {
            tooltip(graphics, "scc.gui.constructor.every.more", mouseX, mouseY);
        } else if (hover(mouseX, mouseY, turnX, topPos + EVERY_Y, BUTTON_W, BUTTON_H)) {
            tooltip(graphics, "scc.gui.turn.tip.constructor", mouseX, mouseY);
        } else if (hover(mouseX, mouseY, leftPos + DestructorMenu.TOOL_X - 1, topPos + DestructorMenu.TOOL_Y - 1, 18, 18)) {
            tooltip(graphics, "scc.gui.destructor.tool.tip", mouseX, mouseY);
        } else if (slotAt(mouseX, mouseY) >= 0) {
            tooltip(graphics, "scc.gui.destructor.slot.tip", mouseX, mouseY);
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
            if (hover((int) mouseX, (int) mouseY, everyMinusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H)) {
                DestructorBlockEntity value = destructor();
                if (value != null) send(DestructorMenu.everyButton(Math.max(1, value.every() - 1)));
                return true;
            }
            if (hover((int) mouseX, (int) mouseY, everyPlusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H)) {
                DestructorBlockEntity value = destructor();
                if (value != null) send(DestructorMenu.everyButton(Math.min(100, value.every() + 1)));
                return true;
            }
            if (hover((int) mouseX, (int) mouseY, turnX, topPos + EVERY_Y, BUTTON_W, BUTTON_H)) {
                send(DestructorMenu.ACTION_TURN);
                return true;
            }
        }
        int slot = slotAt(mouseX, mouseY);
        if (slot >= 0) {
            send(button == 1 ? DestructorMenu.ACTION_FILTER_CLEAR + slot : DestructorMenu.ACTION_FILTER_SET + slot);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
