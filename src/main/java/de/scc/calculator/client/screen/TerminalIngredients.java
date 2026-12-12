package de.scc.calculator.client.screen;

import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves the terminal storage cell under the cursor for recipe viewers,
 * ported 1:1 from SCC 1.7.1 {@code TerminalIngredients}.
 *
 * <p>Name mapping: {@code NetworkTerminalScreen} &rarr;
 * {@link SccNetworkTerminalScreen}, and its {@code TerminalBlockEntity.Entry}
 * rows &rarr; {@link TerminalSnapshotPayload.Entry}.</p>
 *
 * <p>Platform differences: the original checked {@code Entry.isChemical()};
 * the bounded snapshot marks non-source chemicals with
 * {@link TerminalSnapshotPayload#KIND_CHEMICAL} (source chemicals are
 * {@code KIND_SOURCE}), so the same rows are skipped. Source and soul rows
 * carry no display stack in the snapshot, unlike the original's
 * {@code item().display()}, so they yield no ingredient spot.</p>
 */
public final class TerminalIngredients {
    private TerminalIngredients() {
    }

    @Nullable
    public static ViewerAreas.Spot at(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        if (!(screen instanceof SccNetworkTerminalScreen<?> terminal)) {
            return null;
        }

        double x = mouseX;
        double y = mouseY;
        if (terminal.sccScale() != 1.0F) {
            x = terminal.vx(x);
            y = terminal.vy(y);
        }

        if (terminal.orderDialog.isOpen()) {
            return terminal.orderDialog.spotAt(x, y);
        }

        if (terminal.jobsPanel.isOpen()) {
            return null;
        }

        int gridX = terminal.gridLeft();
        int gridY = terminal.listY();
        int rows = terminal.listRows();
        int columns = terminal.cols();
        int index = SccGui.gridIndexAt(x, y, gridX, gridY, columns, rows, terminal.scroll);
        if (index < 0 || index >= terminal.visible.size()) {
            return null;
        }

        TerminalSnapshotPayload.Entry entry = terminal.visible.get(index);
        if (entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL) {
            return null;
        }

        ItemStack stack = entry.display();
        if (stack.isEmpty()) {
            return null;
        }

        int local = index - terminal.scroll * columns;
        int spotX = gridX + local % columns * 18;
        int spotY = gridY + local / columns * 18;
        return new ViewerAreas.Spot(stack, new Rect2i(spotX, spotY, 18, 18));
    }
}
