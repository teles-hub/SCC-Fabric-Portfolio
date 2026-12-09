package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SccRedstoneEmitterMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class SccRedstoneEmitterScreen extends AbstractContainerScreen<SccRedstoneEmitterMenu> {
    public SccRedstoneEmitterScreen(SccRedstoneEmitterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 202;
        titleLabelX = 8;
        titleLabelY = 4;
    }

    /** The screen can outlive the connection; buttons must not touch a lost player. */
    private boolean canSend() {
        return minecraft != null && minecraft.player != null && minecraft.gameMode != null;
    }

    @Override protected void init() {
        super.init();
        addRenderableWidget(Button.builder(Component.literal("Use held item"), button -> {
            if (!canSend()) return;
            ItemStack held = minecraft.player.getMainHandItem();
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                    SccRedstoneEmitterMenu.itemButton(held.isEmpty() ? null : held.getItem()));
        }).bounds(leftPos + 8, topPos + 22, 88, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Clear item"), button -> {
            if (!canSend()) return;
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                    SccRedstoneEmitterMenu.itemButton(null));
        }).bounds(leftPos + 100, topPos + 22, 68, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Threshold -"), button -> {
            if (!canSend() || !menu.hasEmitter()) return;
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                    SccRedstoneEmitterMenu.amountButton(Math.max(0L, menu.amount() - 1L)));
        }).bounds(leftPos + 8, topPos + 46, 78, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Threshold +"), button -> {
            if (!canSend() || !menu.hasEmitter()) return;
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                    SccRedstoneEmitterMenu.amountButton(Math.min(999_999L, menu.amount() + 1L)));
        }).bounds(leftPos + 90, topPos + 46, 78, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Mode"), button -> {
            if (!canSend()) return;
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, SccRedstoneEmitterMenu.ACTION_MODE);
        }).bounds(leftPos + 8, topPos + 68, 160, 20).build());
    }

    @Override protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccUiTheme.panel(graphics, leftPos + 4, topPos + 20, imageWidth - 8, 68);
        SccUiTheme.panel(graphics, leftPos + 4, topPos + 92, imageWidth - 8, 18);
    }

    @Override protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, SccUiTheme.TEXT, false);
        if (menu.hasEmitter()) {
            StackKey item = menu.itemKey();
            String itemName = item == null ? "none" : item.toString();
            SccUiTheme.clipped(graphics, font, "Item: " + itemName + "  Threshold: " + menu.amount(),
                    8, 95, imageWidth - 16, SccUiTheme.TEXT);
            SccUiTheme.clipped(graphics, font, "Mode: " + (menu.mode() == 0 ? "at least" : "at most")
                            + " | Stock: " + menu.have() + " | Output: " + (menu.lit() ? "ON" : "OFF"),
                    8, 104, imageWidth - 16, SccUiTheme.MUTED);
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }
}
