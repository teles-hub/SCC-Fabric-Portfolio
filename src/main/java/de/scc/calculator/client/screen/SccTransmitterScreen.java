package de.scc.calculator.client.screen;

import de.scc.calculator.network.SccPower;
import de.scc.calculator.network.SccRangeUpgradeItem;
import de.scc.calculator.network.SccTransmitterMenu;
import de.scc.calculator.network.SccWirelessTransmitterBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact Fabric reconstruction of the original transmitter panel: reach
 * upgrades as virtual slots, live range/power, and the receiver count.
 */
public final class SccTransmitterScreen extends AbstractContainerScreen<SccTransmitterMenu> {
    private static final int UPGRADE_X = 116;
    private static final int UPGRADE_Y = 34;

    public SccTransmitterScreen(SccTransmitterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 188;
        titleLabelX = 8;
        titleLabelY = 4;
        inventoryLabelX = 8;
        inventoryLabelY = 96;
    }

    private SccWirelessTransmitterBlockEntity transmitter() {
        return minecraft != null && minecraft.level != null
                && minecraft.level.getBlockEntity(menu.pos()) instanceof SccWirelessTransmitterBlockEntity value
                ? value : null;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccWirelessTransmitterBlockEntity transmitter = transmitter();
        SccUiTheme.stage(graphics, leftPos + 7, topPos + 18, imageWidth - 14, 40,
                menu.pos().asLong(), transmitter != null && transmitter.receiverCount() > 0);
        SccUiTheme.slotGrid(graphics, leftPos + UPGRADE_X, topPos + UPGRADE_Y, 3, 1);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 106, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 164, 9, 1);
        drawUpgrades(graphics, transmitter, upgradeAt(mouseX, mouseY));
    }

    private int upgradeAt(double mouseX, double mouseY) {
        if (mouseY < topPos + UPGRADE_Y || mouseY >= topPos + UPGRADE_Y + 16) return -1;
        for (int index = 0; index < SccTransmitterMenu.UPGRADE_SLOTS; index++) {
            int x = leftPos + UPGRADE_X + index * 18;
            if (mouseX >= x && mouseX < x + 16) return index;
        }
        return -1;
    }

    private void drawUpgrades(GuiGraphics graphics, SccWirelessTransmitterBlockEntity transmitter, int hovered) {
        for (int index = 0; index < SccTransmitterMenu.UPGRADE_SLOTS; index++) {
            int x = leftPos + UPGRADE_X + index * 18;
            int y = topPos + UPGRADE_Y;
            int count = transmitter == null ? 0 : transmitter.upgradeCount(index);
            ItemStack stack = new ItemStack(SccRangeUpgradeItem.itemFor(index), Math.max(1, count));
            if (count > 0) {
                graphics.renderItem(stack, x, y);
                graphics.renderItemDecorations(font, stack, x, y);
            } else {
                graphics.setColor(0.42F, 0.45F, 0.52F, 0.55F);
                graphics.renderFakeItem(stack, x, y);
                graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            }
            if (index == hovered) {
                graphics.fill(x - 1, y - 1, x + 17, y, SccUiTheme.ACCENT);
                graphics.fill(x - 1, y + 16, x + 17, y + 17, SccUiTheme.ACCENT);
                graphics.fill(x - 1, y, x, y + 16, SccUiTheme.ACCENT);
                graphics.fill(x + 16, y, x + 17, y + 16, SccUiTheme.ACCENT);
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, SccUiTheme.TEXT, false);
        SccWirelessTransmitterBlockEntity transmitter = transmitter();
        String range = transmitter == null
                ? Component.translatable("scc.gui.antenna.range", 0, "").getString()
                : transmitter.dimensional()
                        ? Component.translatable("scc.gui.antenna.range.infinite").getString()
                        : transmitter.infinite()
                                ? Component.translatable("scc.gui.antenna.range.dimension").getString()
                                : Component.translatable("scc.gui.antenna.range", transmitter.range(), "").getString();
        int width = Math.min(font.width(range), imageWidth - 48);
        SccUiTheme.clipped(graphics, font, range, imageWidth - 10 - width, 22, width, SccUiTheme.MUTED);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.tx.count.live", menu.receiverCount()).getString(),
                8, 70, imageWidth - 16, SccUiTheme.GOOD);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.antenna.hint").getString(),
                8, 82, imageWidth - 16, SccUiTheme.MUTED);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.antenna.power",
                        SccPower.format(menu.powerHundredths())).getString(),
                8, 93, imageWidth - 16, SccUiTheme.WARN);
        graphics.drawString(font, Component.translatable("container.inventory"),
                8, inventoryLabelY, SccUiTheme.MUTED, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int index = upgradeAt(mouseX, mouseY);
        // Routed for both buttons and outside the slots too, so open dialogs
        // remain usable while the mouse moves.
        if (ModuleSlotClient.mouseClicked(this, menu,
                index < 0 ? ModuleSlotClient.NONE : -1 - index, mouseX, mouseY, button)) {
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int index = upgradeAt(mouseX, mouseY);
        if (index >= 0 || ModuleSlotClient.busy(this)) {
            ModuleSlotClient.render(this, menu, graphics, mouseX, mouseY,
                    index < 0 ? ModuleSlotClient.NONE : -1 - index, false);
        } else {
            renderTooltip(graphics, mouseX, mouseY);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ModuleSlotClient.keyPressed(this, keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
