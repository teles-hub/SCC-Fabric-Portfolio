package de.scc.calculator.client.rei;

import de.scc.calculator.client.screen.SccNetworkTerminalScreen;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.registry.screen.DisplayBoundsProvider;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

/**
 * REI equivalent of the original JEI {@code SccScreenBounds}: gives REI the
 * terminal panel bounds so its overlay is positioned next to the window.
 *
 * <p>Fabric adaptation: the original widened the bounds with
 * {@code sccPanelLeft()}/{@code sccPanelRight()} and mapped them through
 * {@code screenX()}/{@code screenY()} ({@code SccScreenBounds.java:13-16});
 * the Fabric shell has no equivalent panel accessors and draws nothing outside
 * the panel (see {@code ViewerRects}), and its terminal screens have no screen
 * scale, so the panel accessors are used directly.</p>
 */
public final class SccReiScreenBounds implements DisplayBoundsProvider<SccNetworkTerminalScreen<?>> {
    @Override
    public <R extends Screen> boolean isHandingScreen(Class<R> screen) {
        return SccNetworkTerminalScreen.class.isAssignableFrom(screen);
    }

    @Override
    public double getPriority() {
        // Higher priority runs first; only terminal screens are handled, so this
        // only makes sure REI's default container bounds do not win for them.
        return 1.0;
    }

    @Override
    @Nullable
    public Rectangle getScreenBounds(SccNetworkTerminalScreen<?> screen) {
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
                    ? new Rectangle(left, top, Math.max(1, right - left), Math.max(1, bottom - top))
                    : null;
        } catch (Throwable error) {
            return null;
        }
    }
}
