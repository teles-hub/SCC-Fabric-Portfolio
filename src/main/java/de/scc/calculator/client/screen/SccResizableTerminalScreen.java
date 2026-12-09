package de.scc.calculator.client.screen;

import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.SccTerminalView;
import de.scc.calculator.network.payload.TerminalLayoutPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

/**
 * Shared resizable shell for the storage and crafting terminals.
 *
 * <p>The original 1.6.5 screens both derived from {@code NetworkTerminalScreen}
 * and shared the bottom-right grip, the row/column preview and the
 * {@code TerminalLayoutPayload} round-trip. This base keeps that behavior for
 * the Fabric port while each screen supplies its own grid geometry and
 * rendering.</p>
 */
public abstract class SccResizableTerminalScreen<T extends AbstractContainerMenu & SccTerminalView>
        extends AbstractContainerScreen<T> {
    protected static final int GRIP = 9;

    protected boolean resizing;
    protected int resizeWantCols;
    protected int resizeWantRows;
    protected int layoutCols;
    protected int layoutRows;

    private double resizeMouseX;
    private double resizeMouseY;
    private int resizeStartCols;
    private int resizeStartRows;

    protected SccResizableTerminalScreen(T menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.layoutCols = menu.cols();
        this.layoutRows = menu.rows();
    }

    /** {@link TerminalLayoutPayload#PLAIN} or {@link TerminalLayoutPayload#CRAFTING}. */
    protected abstract int layoutKind();

    protected abstract int minRows();

    protected abstract int maxRows();

    protected abstract int minCols();

    protected abstract int maxCols();

    /** Applies image size, label positions and any screen-specific geometry. */
    protected abstract void applyLayoutGeometry();

    /** Re-reads the menu geometry after the server reopens the menu. */
    protected final void syncLayoutGeometry() {
        if (menu.cols() != layoutCols || menu.rows() != layoutRows) {
            layoutCols = menu.cols();
            layoutRows = menu.rows();
            applyLayoutGeometry();
        }
    }

    protected int fitRows() {
        int room = Math.max(0, height - imageHeight - 20);
        return Math.max(minRows(), Math.min(maxRows(), menu.rows() + room / 18));
    }

    protected int fitCols() {
        int room = Math.max(0, width - imageWidth - 32);
        return Math.max(minCols(), Math.min(maxCols(), menu.cols() + room / 18));
    }

    protected boolean beginResize(double mouseX, double mouseY, int button) {
        if (button != 0 || !overGrip(mouseX, mouseY)) return false;
        resizing = true;
        resizeMouseX = mouseX;
        resizeMouseY = mouseY;
        resizeStartCols = menu.cols();
        resizeStartRows = menu.rows();
        resizeWantCols = resizeStartCols;
        resizeWantRows = resizeStartRows;
        return true;
    }

    protected boolean dragResize(double mouseX, double mouseY, int button) {
        if (!resizing || button != 0) return false;
        resizeWantCols = Math.max(minCols(), Math.min(fitCols(),
                resizeStartCols + (int) Math.round((mouseX - resizeMouseX) / 18.0D)));
        resizeWantRows = Math.max(minRows(), Math.min(fitRows(),
                resizeStartRows + (int) Math.round((mouseY - resizeMouseY) / 18.0D)));
        return true;
    }

    protected boolean endResize(double mouseX, double mouseY, int button) {
        if (!resizing || button != 0) return false;
        resizing = false;
        if (resizeWantCols != menu.cols() || resizeWantRows != menu.rows()) {
            SccButton.clickSound();
            PlatformNetworkClient.sendTerminalLayout(menu.pos(), layoutKind(),
                    resizeWantRows, resizeWantCols);
        }
        return true;
    }

    protected boolean overGrip(double mouseX, double mouseY) {
        int x = leftPos + imageWidth - GRIP - 2;
        int y = topPos + imageHeight - GRIP - 2;
        return mouseX >= x && mouseX < x + GRIP + 2 && mouseY >= y && mouseY < y + GRIP + 2;
    }

    protected void renderResizeGrip(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = leftPos + imageWidth - GRIP - 2;
        int y = topPos + imageHeight - GRIP - 2;
        boolean over = overGrip(mouseX, mouseY);
        int color = resizing || over ? SccGui.ACCENT : SccGui.MUTED;
        for (int step = 1; step <= 3; step++) {
            int offset = step * 2;
            graphics.fill(x + offset, y, x + GRIP, y + 1, color);
            graphics.fill(x, y + offset, x + 1, y + GRIP, color);
        }
    }

    protected void renderResizePreview(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!resizing) return;
        int previewWidth = imageWidth + (resizeWantCols - menu.cols()) * 18;
        int previewHeight = imageHeight + (resizeWantRows - menu.rows()) * 18;
        SccGui.outline(graphics, leftPos, topPos, previewWidth, previewHeight, SccGui.ACCENT);
        String label = resizeWantCols + " x " + resizeWantRows;
        graphics.drawString(font, label, mouseX + 8, mouseY - 10, SccGui.ACCENT, false);
    }
}
