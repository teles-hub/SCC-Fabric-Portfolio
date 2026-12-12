package de.scc.calculator.client.screen;

import de.scc.calculator.client.SccFonts;
import de.scc.calculator.client.UiHooks;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * Base SCC panel screen, ported from the original {@code SccPanelScreen}.
 *
 * <p>It keeps the panel fields, the resize grip (drag to change the GUI scale)
 * and the window fade/sweep animation. The original persisted the per-window
 * scale through {@code SccWindows}/{@code SccGuiScale} and used
 * {@code SccFonts}/{@code UiHooks}; those classes are not part of the port yet,
 * so the grip applies the vanilla GUI scale directly (not persisted per
 * window), the font is the vanilla font and the hover override is omitted.</p>
 */
public abstract class SccPanelScreen extends Screen {

    protected int left;
    protected int top;
    protected int panelW;
    protected int panelH;
    private static final int GRIP = 6;
    private boolean sizing;
    private double sizeFromX;
    private double sizeFromY;
    private int sizeFrom;
    private int sizeWant;
    private long openedAt;
    private boolean dragging;
    private double grabX;
    private double grabY;
    private static final int SNAP = 7;
    private static final int PIN = 13;
    protected static final int GRAB_H = 15;

    protected SccPanelScreen(Component title) {
        super(title);
    }

    protected String windowKey() {
        return this.getClass().getSimpleName();
    }

    public float sccScale() {
        return 1.0F;
    }

    protected double vx(double value) {
        return value;
    }

    protected double vy(double value) {
        return value;
    }

    protected int designW() {
        return 0;
    }

    protected int designH() {
        return 0;
    }

    /**
     * Preferred GUI scale for this panel. Port note: without
     * {@code SccWindows}/{@code SccGuiScale} there is no per-window setting or
     * large-text option, so this only reports a smaller fitting scale.
     */
    public int wantedGuiScale() {
        return SccGuiScale.wanted(SccWindows.guiScale(windowKey()), this.designW(), this.designH());
    }

    protected int gripX() {
        return this.left + this.panelW - GRIP;
    }

    protected int gripY() {
        return this.top + this.panelH - GRIP;
    }

    protected boolean overGrip(double mouseX, double mouseY) {
        return mouseX >= this.gripX() && mouseX < this.gripX() + GRIP
                && mouseY >= this.gripY() && mouseY < this.gripY() + GRIP;
    }

    private void preview(GuiGraphics graphics, int width, int height, String label) {
        int accent = SccGui.ACCENT;
        graphics.fill(this.left, this.top, this.left + width, this.top + 1, accent);
        graphics.fill(this.left, this.top + height - 1, this.left + width, this.top + height, accent);
        graphics.fill(this.left, this.top, this.left + 1, this.top + height, accent);
        graphics.fill(this.left + width - 1, this.top, this.left + width, this.top + height, accent);
        int textWidth = this.font.width(label);
        graphics.fill(this.left + width - textWidth - 7, this.top + height - 13,
                this.left + width - 2, this.top + height - 2, SccGui.PLATE_BG);
        graphics.drawString(this.font, label, this.left + width - textWidth - 4,
                this.top + height - 11, accent, false);
    }

    protected void renderSizeGrip(GuiGraphics graphics, int mouseX, int mouseY) {
        boolean active = this.sizing || this.overGrip(mouseX, mouseY);
        int color = active ? SccGui.ACCENT : SccGui.BORDER;
        for (int row = 0; row < 2; row++) {
            for (int column = 0; column <= row; column++) {
                int x = this.gripX() + GRIP - 2 - column * 3;
                int y = this.gripY() + GRIP - 2 - (row - column) * 3;
                graphics.fill(x, y, x + 2, y + 2, color);
            }
        }
        if (!active) return;
        if (this.sizing) {
            float scale = (float) this.sizeWant / Math.max(1, SccGuiScale.current());
            this.preview(graphics, Math.round(this.panelW * scale), Math.round(this.panelH * scale),
                    "x" + this.sizeWant);
        } else {
            SccGui.tooltip(graphics, this.font,
                    Component.translatable("scc.gui.window.size", SccGuiScale.current(), SccGuiScale.max()),
                    mouseX, mouseY);
        }
    }

    @Override
    protected final void init() {
        this.font = SccFonts.font();
        super.init();
        this.openedAt = Util.getMillis();
        this.left = this.clampX(this.left);
        this.top = this.clampY(this.top);
        if (SccWindows.pinned(this.windowKey())) {
            int[] offset = SccWindows.offset(this.windowKey());
            if (offset[0] != 0 || offset[1] != 0) {
                this.left = this.clampX(this.left + offset[0]);
                this.top = this.clampY(this.top + offset[1]);
            }
        }
        this.sccInit();
    }

    protected void sccInit() {
    }

    @Override
    public final void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        SccGui.resetBatch();
        if (UiHooks.hoverX >= 0) {
            mouseX = UiHooks.hoverX;
            mouseY = UiHooks.hoverY;
        }
        this.sccRender(graphics, mouseX, mouseY, partialTick);
        boolean modal = this.modalOpen();
        if (this.panelW > 0 && this.panelH > 0) {
            this.renderPin(graphics, modal ? -10000 : mouseX, modal ? -10000 : mouseY);
            this.renderSizeGrip(graphics, modal ? -10000 : mouseX, modal ? -10000 : mouseY);
            WindowFade.render(graphics, this.openedAt, this.left, this.top, this.panelW, this.panelH);
        }
    }

    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    protected boolean modalOpen() {
        return false;
    }

    @Override
    public final boolean mouseClicked(double mouseX, double mouseY, int button) {
        return this.sccMouseClicked(mouseX, mouseY, button);
    }

    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && this.overPin(mouseX, mouseY)) {
            this.togglePin();
            return true;
        }
        if (button == 0 && this.panelW > 0 && this.overGrip(mouseX, mouseY)) {
            this.sizing = true;
            this.sizeFromX = mouseX;
            this.sizeFromY = mouseY;
            this.sizeFrom = SccGuiScale.current();
            this.sizeWant = this.sizeFrom;
            return true;
        }
        if (this.overHeader(mouseX, mouseY)) {
            if (button == 1) {
                SccButton.clickSound();
                SccWindows.reset(this.windowKey());
                SccWindows.commit();
                this.rebuildWidgets();
                return true;
            }
            if (button == 0) {
                this.dragging = true;
                this.grabX = mouseX - this.left;
                this.grabY = mouseY - this.top;
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public final boolean mouseDragged(double mouseX, double mouseY, int button,
                                     double dragX, double dragY) {
        return this.sccMouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    protected boolean sccMouseDragged(double mouseX, double mouseY, int button,
                                      double dragX, double dragY) {
        if (this.sizing && button == 0) {
            double delta = (mouseX - this.sizeFromX + (mouseY - this.sizeFromY)) / 2.0;
            this.sizeWant = SccGuiScale.clamp(this.sizeFrom + (int) Math.round(delta / 50.0));
            return true;
        }
        if (this.dragging && button == 0) {
            this.moveTo(mouseX - this.grabX, mouseY - this.grabY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public final boolean mouseReleased(double mouseX, double mouseY, int button) {
        return this.sccMouseReleased(mouseX, mouseY, button);
    }

    protected boolean sccMouseReleased(double mouseX, double mouseY, int button) {
        if (this.sizing && button == 0) {
            this.sizing = false;
            if (this.sizeWant != SccGuiScale.current()) {
                SccButton.clickSound();
                SccWindows.guiScale(windowKey(), this.sizeWant);
                SccGuiScale.apply(this.sizeWant);
                SccWindows.commit();
            }
            return true;
        }
        if (this.dragging && button == 0) {
            this.dragging = false;
            SccWindows.commit();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public final boolean mouseScrolled(double mouseX, double mouseY,
                                       double scrollX, double scrollY) {
        return this.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    protected boolean sccMouseScrolled(double mouseX, double mouseY,
                                       double scrollX, double scrollY) {
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void removed() {
        SccGuiScale.restore();
        super.removed();
    }

    /** True over the draggable title/header strip. */
    protected boolean overHeader(double mouseX, double mouseY) {
        return mouseX >= this.left && mouseX < this.left + this.panelW
                && mouseY >= this.top && mouseY < this.top + GRAB_H;
    }

    protected int pinX() {
        return this.left + this.panelW - PIN - 2;
    }

    protected int pinY() {
        return this.top + 1;
    }

    private boolean overPin(double mouseX, double mouseY) {
        return mouseX >= this.pinX() && mouseX < this.pinX() + PIN
                && mouseY >= this.pinY() && mouseY < this.pinY() + PIN;
    }

    private void togglePin() {
        SccButton.clickSound();
        String key = this.windowKey();
        SccWindows.pin(key, !SccWindows.pinned(key));
        SccWindows.commit();
        this.rebuildWidgets();
    }

    protected void renderPin(GuiGraphics graphics, int mouseX, int mouseY) {
        boolean pinned = SccWindows.pinned(this.windowKey());
        boolean over = this.overPin(mouseX, mouseY);
        if (!pinned && !this.dragging && !this.overHeader(mouseX, mouseY)) return;
        if (over) {
            graphics.fill(this.pinX() - 1, this.pinY() - 1,
                    this.pinX() + PIN + 1, this.pinY() + PIN + 1, SccGui.ROW_HOVER);
        }
        int color = pinned ? SccGui.ACCENT : (over ? SccGui.TEXT : SccGui.MUTED);
        SccGui.glyph(graphics, "pin_big", this.pinX(), this.pinY(), PIN, PIN, color);
        if (over) {
            SccGui.tooltip(graphics, this.font,
                    Component.translatable(pinned ? "scc.gui.window.unpin" : "scc.gui.window.pin"),
                    mouseX, mouseY);
        }
    }

    private int clampX(int x) {
        return Math.max(0, Math.min(Math.max(0, this.width - this.panelW), x));
    }

    private int clampY(int y) {
        return Math.max(0, Math.min(Math.max(0, this.height - this.panelH), y));
    }

    private static int snap(int value, int middle, int max) {
        if (Math.abs(value - middle) <= SNAP) return middle;
        if (value <= SNAP) return 0;
        return value >= max - SNAP ? max : value;
    }

    private void moveTo(double x, double y) {
        int middleX = (this.width - this.panelW) / 2;
        int middleY = (this.height - this.panelH) / 2;
        int nextX = this.clampX(snap((int) Math.round(x), middleX, Math.max(0, this.width - this.panelW)));
        int nextY = this.clampY(snap((int) Math.round(y), middleY, Math.max(0, this.height - this.panelH)));
        int[] offset = SccWindows.offset(this.windowKey());
        if (offset[0] != nextX - middleX || offset[1] != nextY - middleY
                || !SccWindows.pinned(this.windowKey())) {
            SccWindows.set(this.windowKey(), nextX - middleX, nextY - middleY);
            SccWindows.pin(this.windowKey(), true);
            this.rebuildWidgets();
        }
    }

}
