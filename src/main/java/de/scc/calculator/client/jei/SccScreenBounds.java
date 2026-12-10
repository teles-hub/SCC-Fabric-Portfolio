package de.scc.calculator.client.jei;

import de.scc.calculator.client.screen.SccNetworkTerminalScreen;
import mezz.jei.api.gui.handlers.IGuiProperties;
import mezz.jei.api.gui.handlers.IScreenHandler;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

/**
 * JEI window bounds for the network terminals, ported from SCC 1.6.5
 * {@code compat/jei/SccScreenBounds}.
 *
 * <p>Fabric adaptation: the original widened the bounds with
 * {@code sccPanelLeft()}/{@code sccPanelRight()} and mapped them through
 * {@code screenX()}/{@code screenY()}
 * ({@code SccScreenBounds.java:13-16}) to cover the 1.6.5 terminal bar and job
 * strip. The Fabric shell has no equivalent panel accessors and draws nothing
 * outside the panel (see {@code ViewerRects}); the terminal screens also have no
 * screen scale, so {@link SccNetworkTerminalScreen#panelLeft()} and the other
 * panel accessors are used directly.</p>
 */
public class SccScreenBounds<T extends SccNetworkTerminalScreen<?>> implements IScreenHandler<T> {
    @Override
    @Nullable
    public IGuiProperties apply(T screen) {
        try {
            int left = screen.panelLeft();
            int right = screen.panelLeft() + screen.panelWidth();
            int top = screen.panelTop();
            int bottom = screen.panelTop() + screen.panelHeight();
            left = Math.max(0, left);
            top = Math.max(0, top);
            right = Math.min(screen.width, right);
            bottom = Math.min(screen.height, bottom);
            return right > left && bottom > top
                    ? new Props((Class<? extends Screen>) screen.getClass(), left, top,
                            Math.max(1, right - left), Math.max(1, bottom - top), screen.width, screen.height)
                    : null;
        } catch (Throwable error) {
            return null;
        }
    }

    private record Props(Class<? extends Screen> screenClass, int guiLeft, int guiTop, int guiXSize, int guiYSize,
                         int screenWidth, int screenHeight) implements IGuiProperties {
    }
}
