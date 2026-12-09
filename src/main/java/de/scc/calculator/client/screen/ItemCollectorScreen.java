package de.scc.calculator.client.screen;

import de.scc.calculator.network.ConstructorFilter;
import de.scc.calculator.network.ItemCollectorBlockEntity;
import de.scc.calculator.network.ItemCollectorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Fabric Item Collector screen: sweep preview, range/interval controls and ghost filter slots. */
public final class ItemCollectorScreen extends AbstractContainerScreen<ItemCollectorMenu> {
    private static final int SLOT_X = 8;
    private static final int SLOTS_Y = 114;
    private static final int RANGE_Y = 64;
    private static final int EVERY_Y = 80;
    private static final int FILTER_Y = 96;
    private static final int BUTTON_W = 14;
    private static final int BUTTON_H = 14;

    private int rangeMinusX;
    private int rangePlusX;
    private int everyMinusX;
    private int everyPlusX;
    private int listX;

    public ItemCollectorScreen(ItemCollectorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 220;
        titleLabelX = 8;
        titleLabelY = 4;
        inventoryLabelX = -10_000;
        inventoryLabelY = -10_000;
    }

    @Nullable
    private ItemCollectorBlockEntity collector() {
        return menu.collector();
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
        SccUiTheme.panel(graphics, leftPos + 4, topPos + 18, imageWidth - 8, 42);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + SLOTS_Y, 9, 1);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + ItemCollectorMenu.INV_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 196, 9, 1);

        rangeMinusX = leftPos + imageWidth - 8 - 30;
        rangePlusX = rangeMinusX + 16;
        everyMinusX = rangeMinusX;
        everyPlusX = rangeMinusX + 16;
        listX = leftPos + imageWidth - 62;
        SccUiTheme.button(graphics, rangeMinusX, topPos + RANGE_Y, BUTTON_W, BUTTON_H, hover(mouseX, mouseY, rangeMinusX, topPos + RANGE_Y, BUTTON_W, BUTTON_H));
        SccUiTheme.button(graphics, rangePlusX, topPos + RANGE_Y, BUTTON_W, BUTTON_H, hover(mouseX, mouseY, rangePlusX, topPos + RANGE_Y, BUTTON_W, BUTTON_H));
        SccUiTheme.button(graphics, everyMinusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H, hover(mouseX, mouseY, everyMinusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H));
        SccUiTheme.button(graphics, everyPlusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H, hover(mouseX, mouseY, everyPlusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H));
        SccUiTheme.button(graphics, listX, topPos + 2, 56, 12, hover(mouseX, mouseY, listX, topPos + 2, 56, 12));
        drawStage(graphics);
    }

    private void drawStage(GuiGraphics graphics) {
        ItemCollectorBlockEntity collector = collector();
        int centerX = leftPos + 44;
        int centerY = topPos + 40;
        int range = collector == null ? 3 : collector.range();
        int span = 6 + Math.min(8, range) * 2;
        int color = collector == null ? SccUiTheme.MUTED : SccUiTheme.ACCENT;
        graphics.fill(centerX - span, centerY - span, centerX + span, centerY + span, 0x222F4A66);
        graphics.fill(centerX - span, centerY - span, centerX + span, centerY - span + 1, color);
        graphics.fill(centerX - span, centerY + span - 1, centerX + span, centerY + span, color);
        graphics.fill(centerX - span, centerY - span, centerX - span + 1, centerY + span, color);
        graphics.fill(centerX + span - 1, centerY - span, centerX + span, centerY + span, color);
        graphics.fill(centerX - 2, centerY - 2, centerX + 3, centerY + 3, SccUiTheme.GOOD);
        int diameter = range * 2 + 1;
        SccUiTheme.clipped(graphics, font, diameter + "x" + diameter + "x" + diameter,
                leftPos + 82, topPos + 24, 60, color);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.collector.collected", collector == null ? 0L : collector.collected()).getString(),
                leftPos + 82, topPos + 36, 88, SccUiTheme.MUTED);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        ItemCollectorBlockEntity collector = collector();
        graphics.drawString(font, title, 8, 5, SccUiTheme.TEXT, false);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.collector.range", collector == null ? 3 : collector.range()).getString(),
                8, RANGE_Y + 3, imageWidth - 16 - 34, SccUiTheme.TEXT);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.collector.every", collector == null ? 10 : collector.every()).getString(),
                8, EVERY_Y + 3, imageWidth - 16 - 34, SccUiTheme.TEXT);
        graphics.drawString(font, "-", rangeMinusX - leftPos + 5, RANGE_Y + 4, SccUiTheme.TEXT, false);
        graphics.drawString(font, "+", rangePlusX - leftPos + 5, RANGE_Y + 4, SccUiTheme.TEXT, false);
        graphics.drawString(font, "-", everyMinusX - leftPos + 5, EVERY_Y + 4, SccUiTheme.TEXT, false);
        graphics.drawString(font, "+", everyPlusX - leftPos + 5, EVERY_Y + 4, SccUiTheme.TEXT, false);
        boolean blacklist = collector != null && collector.filter().blacklist();
        graphics.drawString(font, Component.translatable(blacklist
                        ? "scc.gui.transfer.blacklist" : "scc.gui.transfer.whitelist").getString(),
                listX - leftPos + 4, 5, blacklist ? SccUiTheme.WARN : SccUiTheme.MUTED, false);
        graphics.drawString(font, Component.translatable("scc.gui.collector.filter").getString(),
                8, FILTER_Y + 4, SccUiTheme.TEXT, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        drawFilterIcons(graphics);
        renderTooltip(graphics, mouseX, mouseY);
        drawTooltips(graphics, mouseX, mouseY);
    }

    private void drawFilterIcons(GuiGraphics graphics) {
        ItemCollectorBlockEntity collector = collector();
        for (int i = 0; i < ConstructorFilter.SLOTS; i++) {
            String entry = collector == null ? null : collector.filter().entry(i);
            Item icon = ConstructorFilter.iconOf(entry);
            if (icon == null) continue;
            graphics.renderItem(new ItemStack(icon), leftPos + SLOT_X + i * 18 + 1, topPos + SLOTS_Y + 1);
        }
    }

    private void drawTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (hover(mouseX, mouseY, rangeMinusX, topPos + RANGE_Y, BUTTON_W, BUTTON_H)
                || hover(mouseX, mouseY, rangePlusX, topPos + RANGE_Y, BUTTON_W, BUTTON_H)) {
            tooltip(graphics, "scc.gui.collector.range.tip", mouseX, mouseY);
        } else if (hover(mouseX, mouseY, everyMinusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H)
                || hover(mouseX, mouseY, everyPlusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H)) {
            tooltip(graphics, "scc.gui.collector.every.tip", mouseX, mouseY);
        } else if (hover(mouseX, mouseY, listX, topPos + 2, 56, 12)) {
            tooltip(graphics, "scc.gui.collector.filter.tip", mouseX, mouseY);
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
            ItemCollectorBlockEntity collector = collector();
            if (collector == null) return super.mouseClicked(mouseX, mouseY, button);
            if (hover((int) mouseX, (int) mouseY, rangeMinusX, topPos + RANGE_Y, BUTTON_W, BUTTON_H)) {
                send(ItemCollectorMenu.rangeButton(Math.max(1, collector.range() - 1)));
                return true;
            }
            if (hover((int) mouseX, (int) mouseY, rangePlusX, topPos + RANGE_Y, BUTTON_W, BUTTON_H)) {
                send(ItemCollectorMenu.rangeButton(Math.min(8, collector.range() + 1)));
                return true;
            }
            if (hover((int) mouseX, (int) mouseY, everyMinusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H)) {
                send(ItemCollectorMenu.everyButton(Math.max(1, collector.every() - 1)));
                return true;
            }
            if (hover((int) mouseX, (int) mouseY, everyPlusX, topPos + EVERY_Y, BUTTON_W, BUTTON_H)) {
                send(ItemCollectorMenu.everyButton(Math.min(100, collector.every() + 1)));
                return true;
            }
            if (hover((int) mouseX, (int) mouseY, listX, topPos + 2, 56, 12)) {
                send(ItemCollectorMenu.ACTION_BLACKLIST);
                return true;
            }
        }
        int slot = slotAt(mouseX, mouseY);
        if (slot >= 0) {
            send(button == 1 ? ItemCollectorMenu.ACTION_FILTER_CLEAR + slot : ItemCollectorMenu.ACTION_FILTER_SET + slot);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
