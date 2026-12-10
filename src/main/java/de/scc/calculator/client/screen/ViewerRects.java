package de.scc.calculator.client.screen;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import org.jetbrains.annotations.Nullable;

/**
 * Conversão de áreas de widgets para o espaço de tela dos visualizadores de
 * receita (JEI/EMI).
 *
 * <p>As telas SCC podem ser desenhadas com escala própria
 * ({@link SccContainerScreen#sccScale()}), então as áreas que elas relatam
 * precisam passar por {@link SccContainerScreen#screenX(int)} e
 * {@link SccContainerScreen#screenY(int)} antes de chegar ao visualizador.</p>
 *
 * <p>{@link #terminalBounds(SccNetworkTerminalScreen)} expande os limites do
 * terminal com {@link SccNetworkTerminalScreen#sccPanelLeft()}/
 * {@link SccNetworkTerminalScreen#sccPanelRight()}, que reservam a
 * {@code TerminalBar} desenhada à esquerda do GUI e o job strip, como no
 * original ({@code NetworkTerminalScreen.java:1348-1354}). A geometria vem de
 * {@code panelLeft()}/{@code panelTop()}/{@code panelWidth()}/
 * {@code panelHeight()}, equivalentes portados de
 * {@code getGuiLeft()}/{@code getGuiTop()}/{@code getXSize()}/{@code getYSize()}.
 * O topo não passa por {@code screenY}, fiel ao original
 * ({@code ViewerRects.java:38}).</p>
 */
public final class ViewerRects {
    private ViewerRects() {
    }

    public static List<Rect2i> toScreen(AbstractContainerScreen<?> screen, List<Rect2i> rects) {
        if (screen instanceof SccContainerScreen<?> scc && scc.sccScale() != 1.0F && !rects.isEmpty()) {
            List<Rect2i> scaled = new ArrayList<>(rects.size());
            for (Rect2i rect : rects) {
                scaled.add(toScreen(scc, rect));
            }
            return scaled;
        }
        return rects;
    }

    public static Rect2i toScreen(SccContainerScreen<?> screen, Rect2i rect) {
        int x = screen.screenX(rect.getX());
        int y = screen.screenY(rect.getY());
        return new Rect2i(x, y,
                screen.screenX(rect.getX() + rect.getWidth()) - x,
                screen.screenY(rect.getY() + rect.getHeight()) - y);
    }

    @Nullable
    public static Rect2i terminalBounds(SccNetworkTerminalScreen<?> screen) {
        try {
            int left = screen.screenX(screen.panelLeft() - screen.sccPanelLeft());
            int right = screen.screenX(screen.panelLeft() + screen.panelWidth() + screen.sccPanelRight());
            int top = screen.panelTop();
            int bottom = screen.screenY(screen.panelTop() + screen.panelHeight());
            return new Rect2i(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
        } catch (Throwable error) {
            return null;
        }
    }
}
