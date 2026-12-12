package de.scc.calculator.client.rei;

import de.scc.calculator.client.screen.SccContainerScreen;
import de.scc.calculator.client.screen.ViewerRects;
import java.util.ArrayList;
import java.util.List;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.registry.screen.ExclusionZonesProvider;
import net.minecraft.client.renderer.Rect2i;

/**
 * REI equivalent of the original JEI {@code SccGuiAreas.getGuiExtraAreas}:
 * reports the extra SCC panel areas as REI exclusion zones so the recipe
 * overlay does not cover them.
 */
public final class SccReiGuiAreas implements ExclusionZonesProvider<SccContainerScreen<?>> {
    @Override
    public List<Rectangle> provide(SccContainerScreen<?> screen) {
        List<Rect2i> areas;
        try {
            areas = ViewerRects.toScreen(screen, screen.sccExtraAreas());
        } catch (Throwable error) {
            return List.of();
        }

        if (areas.isEmpty()) {
            return List.of();
        }

        ArrayList<Rectangle> rects = new ArrayList<>(areas.size());
        for (Rect2i area : areas) {
            rects.add(new Rectangle(area.getX(), area.getY(), area.getWidth(), area.getHeight()));
        }
        return rects;
    }
}
