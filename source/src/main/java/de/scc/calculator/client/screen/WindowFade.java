package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/**
 * Faithful port of the original {@code WindowFade}: the SCC window opening
 * animation (banded fade plus an accent sweep), honouring the config toggle.
 */
public final class WindowFade {
    private static final long TIME = 160L;
    private static final int BANDS = 8;
    private static final long SWEEP = 420L;

    private WindowFade() {
    }

    public static void render(GuiGraphics graphics, long openedAt, int left, int top, int width, int height) {
        if (openedAt <= 0L || width <= 0 || height <= 0) return;
        if (!SccConfig.get().windowFade) return;
        long elapsed = Util.getMillis() - openedAt;
        if (elapsed < 0L) return;
        sweep(graphics, elapsed, left, top, width);
        if (elapsed >= TIME) return;
        float remaining = 1.0F - (float) elapsed / (float) TIME;
        float squared = remaining * remaining;
        int rgb = SccGui.BG & 0xFFFFFF;
        int band = Math.max(1, height / BANDS);
        for (int index = 0; index < BANDS; index++) {
            int y0 = top + index * band;
            int y1 = index == BANDS - 1 ? top + height : y0 + band;
            if (y1 <= y0) continue;
            float threshold = index / 16.0F;
            float alpha = Mth.clamp((squared - threshold) / (1.0F - threshold), 0.0F, 1.0F);
            int color = Math.round(alpha * 235.0F);
            if (color > 2) graphics.fill(left, y0, left + width, y1, color << 24 | rgb);
        }
    }

    private static void sweep(GuiGraphics graphics, long elapsed, int left, int top, int width) {
        long start = 80L;
        if (elapsed < start || elapsed >= start + SWEEP) return;
        float progress = (float) (elapsed - start) / (float) SWEEP;
        int sweepWidth = Math.max(12, width / 4);
        int x0 = left + Math.round((width + sweepWidth) * progress) - sweepWidth;
        int rgb = SccGui.ACCENT & 0xFFFFFF;
        float fade = 1.0F - progress;
        for (int index = 0; index < sweepWidth; index++) {
            int x = x0 + index;
            if (x < left || x >= left + width) continue;
            float local = (float) index / sweepWidth * fade;
            int alpha = Math.round(local * 230.0F);
            if (alpha > 4) {
                graphics.fill(x, top, x + 1, top + 1, alpha << 24 | rgb);
                graphics.fill(x, top + 1, x + 1, top + 2, alpha / 3 << 24 | rgb);
            }
        }
    }
}
