package de.scc.calculator.client.screen;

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
        int fitting = fittingGuiScale(this.designW(), this.designH());
        return fitting < currentGuiScale() ? fitting : 0;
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
            float scale = (float) this.sizeWant / Math.max(1, currentGuiScale());
            this.preview(graphics, Math.round(this.panelW * scale), Math.round(this.panelH * scale),
                    "x" + this.sizeWant);
        } else {
            SccGui.tooltip(graphics, this.font,
                    Component.translatable("scc.gui.window.size", currentGuiScale(), maxGuiScale()),
                    mouseX, mouseY);
        }
    }

    @Override
    protected final void init() {
        // SccFonts is not ported yet; keep the vanilla font.
        this.font = Minecraft.getInstance().font;
        super.init();
        this.openedAt = Util.getMillis();
        this.sccInit();
    }

    protected void sccInit() {
    }

    @Override
    public final void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        SccGui.resetBatch();
        // UiHooks.hoverX/hoverY override is not ported yet.
        this.sccRender(graphics, mouseX, mouseY, partialTick);
        boolean modal = this.modalOpen();
        if (this.panelW > 0 && this.panelH > 0) {
            this.renderSizeGrip(graphics, modal ? -10000 : mouseX, modal ? -10000 : mouseY);
            this.renderFade(graphics);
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
        if (button == 0 && this.panelW > 0 && this.overGrip(mouseX, mouseY)) {
            this.sizing = true;
            this.sizeFromX = mouseX;
            this.sizeFromY = mouseY;
            this.sizeFrom = currentGuiScale();
            this.sizeWant = this.sizeFrom;
            return true;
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
            this.sizeWant = clampGuiScale(this.sizeFrom + (int) Math.round(delta / 50.0));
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
            if (this.sizeWant != currentGuiScale()) {
                SccButton.clickSound();
                // SccWindows/SccGuiScale persistence is pending: apply the
                // vanilla option for this session only.
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft.options != null) {
                    minecraft.options.guiScale().set(this.sizeWant);
                    minecraft.resizeDisplay();
                }
            }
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

    // --- Local replacements for the missing SccGuiScale/SccWindows helpers ---

    private static int maxGuiScale() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.getWindow() == null ? 4
                : Math.max(1, minecraft.getWindow().calculateScale(0, minecraft.isEnforceUnicode()));
    }

    private static int currentGuiScale() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.getWindow() == null ? 1
                : Math.max(1, (int) Math.round(minecraft.getWindow().getGuiScale()));
    }

    private static int clampGuiScale(int scale) {
        return Math.max(1, Math.min(maxGuiScale(), scale));
    }

    private static int fittingGuiScale(int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getWindow() != null && width > 0 && height > 0) {
            int screenWidth = minecraft.getWindow().getWidth();
            int screenHeight = minecraft.getWindow().getHeight();
            if (screenWidth > 0 && screenHeight > 0) {
                for (int scale = maxGuiScale(); scale > 1; scale--) {
                    if (screenWidth / scale >= width && screenHeight / scale >= height) {
                        return scale;
                    }
                }
                return 1;
            }
            return maxGuiScale();
        }
        return maxGuiScale();
    }

    // --- Window fade/sweep, inline port of WindowFade (windowFade defaults to true) ---

    private void renderFade(GuiGraphics graphics) {
        if (this.openedAt <= 0L) return;
        long elapsed = Util.getMillis() - this.openedAt;
        if (elapsed < 0L) return;
        this.fadeSweep(graphics, elapsed);
        if (elapsed >= 160L) return;
        float remaining = 1.0F - (float) elapsed / 160.0F;
        float squared = remaining * remaining;
        int rgb = SccGui.BG & 0xFFFFFF;
        int band = Math.max(1, this.panelH / 8);
        for (int index = 0; index < 8; index++) {
            int y0 = this.top + index * band;
            int y1 = index == 7 ? this.top + this.panelH : y0 + band;
            if (y1 <= y0) continue;
            float threshold = index / 16.0F;
            float alpha = Mth.clamp((squared - threshold) / (1.0F - threshold), 0.0F, 1.0F);
            int color = Math.round(alpha * 235.0F);
            if (color > 2) {
                graphics.fill(this.left, y0, this.left + this.panelW, y1, color << 24 | rgb);
            }
        }
    }

    private void fadeSweep(GuiGraphics graphics, long elapsed) {
        long start = 80L;
        if (elapsed < start || elapsed >= start + 420L) return;
        float progress = (float) (elapsed - start) / 420.0F;
        int width = Math.max(12, this.panelW / 4);
        int x0 = this.left + Math.round((this.panelW + width) * progress) - width;
        int rgb = SccGui.ACCENT & 0xFFFFFF;
        float fade = 1.0F - progress;
        for (int index = 0; index < width; index++) {
            int x = x0 + index;
            if (x < this.left || x >= this.left + this.panelW) continue;
            float local = (float) index / width * fade;
            int alpha = Math.round(local * 230.0F);
            if (alpha > 4) {
                graphics.fill(x, this.top, x + 1, this.top + 1, alpha << 24 | rgb);
                graphics.fill(x, this.top + 1, x + 1, this.top + 2, alpha / 3 << 24 | rgb);
            }
        }
    }
}
