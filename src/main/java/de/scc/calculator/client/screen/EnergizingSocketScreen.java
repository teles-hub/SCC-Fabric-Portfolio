package de.scc.calculator.client.screen;

import de.scc.calculator.network.EnergizingSocketBlockEntity;
import de.scc.calculator.network.EnergizingSocketMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/** Fabric Energizing Socket screen: charge stage, rod slots, buffer and state line. */
public final class EnergizingSocketScreen extends AbstractContainerScreen<EnergizingSocketMenu> {
    private static final int STAGE_Y = 18;
    private static final int STAGE_H = 44;

    public EnergizingSocketScreen(EnergizingSocketMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 190;
        titleLabelX = 8;
        titleLabelY = 4;
        inventoryLabelX = -10_000;
        inventoryLabelY = -10_000;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccUiTheme.panel(graphics, leftPos + 4, topPos + STAGE_Y, imageWidth - 8, STAGE_H);
        SccUiTheme.slotGrid(graphics, leftPos + EnergizingSocketMenu.ROD_X, topPos + EnergizingSocketMenu.ROD_Y, 2, 2);
        SccUiTheme.slotGrid(graphics, leftPos + EnergizingSocketMenu.ROD_X_RIGHT, topPos + EnergizingSocketMenu.ROD_Y, 2, 2);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + EnergizingSocketMenu.INV_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 166, 9, 1);
        drawStage(graphics);
    }

    private void drawStage(GuiGraphics graphics) {
        int state = menu.state();
        boolean charging = state == EnergizingSocketBlockEntity.STATE_CHARGING;
        boolean warmup = state == EnergizingSocketBlockEntity.STATE_WARMUP;
        int centerX = leftPos + imageWidth / 2;
        int centerY = topPos + STAGE_Y + STAGE_H / 2;
        int glow = charging ? SccUiTheme.GOOD : warmup ? SccUiTheme.WARN : SccUiTheme.MUTED;
        for (int ring = 5; ring >= 1; ring--) {
            int span = ring * 3 + (charging ? 4 : 1);
            graphics.fill(centerX - span, centerY - 1, centerX + span, centerY + 1, 0x332F4A66);
            graphics.fill(centerX - 1, centerY - span / 2, centerX + 1, centerY + span / 2, 0x332F4A66);
        }
        graphics.fill(centerX - 3, centerY - 3, centerX + 4, centerY + 4, glow);
        long stored = menu.energy();
        long capacity = menu.hasSocket() ? menu.capacity() : EnergizingSocketBlockEntity.CAPACITY;
        int width = imageWidth - 16;
        int filled = capacity <= 0 ? 0 : (int) Math.min(width, stored * width / capacity);
        graphics.fill(leftPos + 8, topPos + STAGE_Y + STAGE_H - 7, leftPos + 8 + width, topPos + STAGE_Y + STAGE_H - 4, SccUiTheme.INNER_LO);
        graphics.fill(leftPos + 8, topPos + STAGE_Y + STAGE_H - 7, leftPos + 8 + filled, topPos + STAGE_Y + STAGE_H - 4, SccUiTheme.ACCENT);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 8, 5, SccUiTheme.TEXT, false);
        int state = menu.state();
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.socket.state." + state).getString(),
                8, STAGE_Y + STAGE_H + 6, imageWidth - 16, SccUiTheme.TEXT);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.socket.rods", menu.rodCount(),
                        EnergizingSocketBlockEntity.SLOTS).getString(),
                8, STAGE_Y + STAGE_H + 18, imageWidth - 16, SccUiTheme.MUTED);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.socket.buffer",
                        menu.energy(),
                        menu.hasSocket() ? menu.capacity() : EnergizingSocketBlockEntity.CAPACITY).getString(),
                8, STAGE_Y + STAGE_H + 30, imageWidth - 16, SccUiTheme.ACCENT);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }
}
