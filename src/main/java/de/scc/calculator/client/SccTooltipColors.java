package de.scc.calculator.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

/**
 * Port of the original client {@code SccTooltipColors}.
 *
 * <p>The NeoForge original subscribed to {@code RenderTooltipEvent.Color} and
 * replaced the tooltip colors while an SCC screen was open. Fabric has no
 * equivalent event, and 1.21.1 {@code TooltipRenderUtil} keeps its colors in
 * private inlined constants with no color parameters. The colors are therefore
 * applied by {@code SccTooltipColorsMixin}, which intercepts
 * {@code TooltipRenderUtil.renderTooltipBackground} and delegates here.</p>
 *
 * <p>{@link #renderBackground} reproduces NeoForge's patched
 * {@code TooltipRenderUtil} geometry: a vertical gradient for the background
 * and a gradient frame for the border, using the exact colors of the original
 * event handler.</p>
 */
@Environment(EnvType.CLIENT)
public final class SccTooltipColors {
    private static final int BG_TOP = -200009180;
    private static final int BG_BOTTOM = -200601834;
    private static final int BORDER_TOP = -1067464200;
    private static final int BORDER_BOTTOM = -2144124838;

    private SccTooltipColors() {
    }

    /** Original guard: only tooltips drawn over an SCC screen are recolored. */
    public static boolean isActive() {
        Screen screen = Minecraft.getInstance().screen;
        return screen != null && screen.getClass().getName().startsWith("de.scc.calculator.");
    }

    /** NeoForge {@code TooltipRenderUtil.renderTooltipBackground} with SCC colors. */
    public static void renderBackground(GuiGraphics graphics, int x, int y, int width, int height, int z) {
        int left = x - 3;
        int top = y - 3;
        int w = width + 3 + 3;
        int h = height + 3 + 3;
        horizontalLine(graphics, left, top - 1, w, z, BG_TOP);
        horizontalLine(graphics, left, top + h, w, z, BG_BOTTOM);
        graphics.fillGradient(left, top, left + w, top + h, z, BG_TOP, BG_BOTTOM);
        verticalLineGradient(graphics, left - 1, top, h, z, BG_TOP, BG_BOTTOM);
        verticalLineGradient(graphics, left + w, top, h, z, BG_TOP, BG_BOTTOM);
        frameGradient(graphics, left, top + 1, w, h, z, BORDER_TOP, BORDER_BOTTOM);
    }

    private static void frameGradient(GuiGraphics graphics, int x, int y, int width, int height, int z,
                                      int colorTop, int colorBottom) {
        verticalLineGradient(graphics, x, y, height - 2, z, colorTop, colorBottom);
        verticalLineGradient(graphics, x + width - 1, y, height - 2, z, colorTop, colorBottom);
        horizontalLine(graphics, x, y - 1, width, z, colorTop);
        horizontalLine(graphics, x, y + height - 2 - 1, width, z, colorBottom);
    }

    private static void horizontalLine(GuiGraphics graphics, int x, int y, int width, int z, int color) {
        graphics.fill(x, y, x + width, y + 1, z, color);
    }

    private static void verticalLineGradient(GuiGraphics graphics, int x, int y, int height, int z,
                                             int colorFrom, int colorTo) {
        graphics.fillGradient(x, y, x + 1, y + height, z, colorFrom, colorTo);
    }
}
