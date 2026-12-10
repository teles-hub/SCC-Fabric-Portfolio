package de.scc.calculator.client.screen;

import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves the terminal storage cell under the cursor for recipe viewers,
 * ported from SCC 1.6.5 {@code TerminalIngredients}.
 *
 * <p>Fabric adaptation: the original reached into {@code NetworkTerminalScreen}
 * for its order dialog, jobs panel and GUI scale, none of which exist in the
 * Fabric shell; the port therefore maps straight through
 * {@link SccNetworkTerminalScreen#storageEntryAt(double, double)} and the shared
 * grid geometry. Chemical rows keep the original "no ingredient" answer.</p>
 */
public final class TerminalIngredients {
    private TerminalIngredients() {
    }

    @Nullable
    public static ViewerAreas.Spot at(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        if (!(screen instanceof SccNetworkTerminalScreen<?> terminal)) {
            return null;
        }

        TerminalSnapshotPayload.Entry entry = terminal.storageEntryAt(mouseX, mouseY);
        if (entry == null || entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL) {
            return null;
        }

        ItemStack stack = entry.display();
        if (stack.isEmpty()) {
            return null;
        }

        int gridX = terminal.gridLeft();
        int gridY = terminal.gridTop();
        int columns = terminal.getMenu().cols();
        int index = SccGui.gridIndexAt(mouseX, mouseY, gridX, gridY, columns,
                terminal.getMenu().rows(), terminal.scroll);
        if (index < 0) {
            return null;
        }

        int local = index - terminal.scroll * columns;
        int x = gridX + local % columns * 18;
        int y = gridY + local / columns * 18;
        return new ViewerAreas.Spot(stack, new Rect2i(x, y, 18, 18));
    }
}
