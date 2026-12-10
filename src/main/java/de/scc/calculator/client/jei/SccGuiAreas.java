package de.scc.calculator.client.jei;

import de.scc.calculator.client.screen.SccContainerScreen;
import de.scc.calculator.client.screen.SccNetworkTerminalScreen;
import de.scc.calculator.client.screen.TerminalIngredients;
import de.scc.calculator.client.screen.ViewerAreas;
import de.scc.calculator.client.screen.ViewerRects;
import java.util.List;
import java.util.Optional;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.runtime.IClickableIngredient;
import mezz.jei.api.runtime.IIngredientManager;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.inventory.Slot;
import org.jetbrains.annotations.Nullable;

/**
 * Extra GUI areas and clickable terminal ingredients for JEI, ported from SCC
 * 1.6.5 {@code compat/jei/SccGuiAreas}.
 *
 * <p>Fabric/JEI 19.21 adaptation: the original received an
 * {@code IClickableIngredientFactory} in {@code getClickableIngredientUnderMouse}
 * and built the result with {@code createBuilder(stack).buildWithArea(area)}.
 * That factory does not exist in this JEI version; the ingredient manager is
 * injected at registration time and {@code createClickableIngredient} replaces
 * the builder, keeping the same stack and area.</p>
 */
public class SccGuiAreas implements IGuiContainerHandler<AbstractContainerScreen<?>> {
    private final IIngredientManager ingredientManager;

    public SccGuiAreas(IIngredientManager ingredientManager) {
        this.ingredientManager = ingredientManager;
    }

    @Override
    public List<Rect2i> getGuiExtraAreas(AbstractContainerScreen<?> screen) {
        if (screen instanceof ViewerAreas.Extra extra) {
            try {
                return toScreen(screen, extra.sccExtraAreas());
            } catch (Throwable ignored) {
            }
        }

        return List.of();
    }

    public static List<Rect2i> toScreen(AbstractContainerScreen<?> screen, List<Rect2i> rects) {
        return ViewerRects.toScreen(screen, rects);
    }

    public static Rect2i toScreen(SccContainerScreen<?> screen, Rect2i rect) {
        return ViewerRects.toScreen(screen, rect);
    }

    @Override
    public Optional<IClickableIngredient<?>> getClickableIngredientUnderMouse(
            AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        ViewerAreas.Spot spot;
        try {
            spot = TerminalIngredients.at(screen, mouseX, mouseY);
        } catch (Throwable error) {
            return Optional.empty();
        }

        if (spot == null || spot.stack().isEmpty()) {
            spot = inventorySpot(screen);
        }

        if (spot != null && !spot.stack().isEmpty()) {
            Rect2i area = screen instanceof SccContainerScreen<?> scc && scc.sccScale() != 1.0F
                    ? toScreen(scc, spot.area())
                    : spot.area();
            return ingredientManager.createClickableIngredient(spot.stack(), area, true)
                    .map(ingredient -> (IClickableIngredient<?>) ingredient);
        }

        return Optional.empty();
    }

    @Nullable
    private static ViewerAreas.Spot inventorySpot(AbstractContainerScreen<?> screen) {
        if (!(screen instanceof SccNetworkTerminalScreen<?> terminal)) {
            return null;
        }

        Slot slot = terminal.hoveredSlot();
        return slot != null && slot.hasItem()
                ? new ViewerAreas.Spot(slot.getItem(),
                        new Rect2i(terminal.panelLeft() + slot.x, terminal.panelTop() + slot.y, 16, 16))
                : null;
    }
}
