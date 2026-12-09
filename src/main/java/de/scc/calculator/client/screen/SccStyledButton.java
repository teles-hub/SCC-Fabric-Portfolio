package de.scc.calculator.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Button widget painted with the original SCC chassis palette. */
public final class SccStyledButton extends Button {
    public SccStyledButton(int x, int y, int width, int height, Component message, OnPress onPress) {
        super(x, y, width, height, message, onPress, Button.DEFAULT_NARRATION);
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        SccUiTheme.button(graphics, getX(), getY(), getWidth(), getHeight(), isHovered() || isFocused());
        Font font = Minecraft.getInstance().font;
        int color = !active ? SccUiTheme.MUTED : SccUiTheme.TEXT;
        SccUiTheme.clipped(graphics, font, getMessage().getString(),
                getX() + 3, getY() + (getHeight() - 8) / 2, getWidth() - 6, color);
    }
}
