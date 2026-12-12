package de.scc.calculator.client.screen;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Shared visual language extracted from the original SCC screens.
 *
 * <p>The original mod draws its GUIs procedurally (no texture atlas). These
 * helpers reproduce its palette, bevelled panels, inset slot grids, buttons and
 * the animated star/antenna stage so the Fabric port no longer looks like a
 * placeholder made of flat rectangles.</p>
 */
public final class SccUiTheme {
    // Live aliases of the SccGui palette: SccTheme mutates SccGui when the
    // light/dark design changes, and refresh() copies it back here.
    public static int BG = SccGui.BG;
    public static int PANEL = SccGui.PANEL;
    public static int HEADER_TOP = SccGui.HEADER_TOP;
    public static int HEADER_BOT = SccGui.HEADER_BOT;
    public static int HEADER_EDGE = SccGui.HEADER_EDGE;
    public static int HEADER_LINE = SccGui.HEADER_LINE;
    public static int BORDER = SccGui.BORDER;
    public static int PANEL_SHADOW = SccGui.PANEL_SHADOW;
    public static int INNER_HI = SccGui.PANEL_INNER_HI;
    public static int INNER_LO = SccGui.PANEL_INNER_LO;
    public static int TEXT = SccGui.TEXT;
    public static int MUTED = SccGui.MUTED;
    public static int ACCENT = SccGui.ACCENT;
    public static int GOOD = SccGui.GOOD;
    public static int WARN = SccGui.WARN;
    public static int BAD = SccGui.BAD;
    public static int SLOT_FACE = SccGui.SLOT_FACE;
    public static int SLOT_EDGE_LO = SccGui.SLOT_EDGE_LO;
    public static int SLOT_EDGE_HI = SccGui.SLOT_EDGE_HI;
    public static int BTN_TOP = SccGui.BTN_TOP;
    public static int BTN_BOT = SccGui.BTN_BOT;
    public static int BTN_HOVER_TOP = SccGui.BTN_HOVER_TOP;
    public static int BTN_HOVER_BOT = SccGui.BTN_HOVER_BOT;
    public static int RAISED_SHADOW = SccGui.RAISED_SHADOW;

    private SccUiTheme() { }

    /** Re-reads the palette after {@link SccTheme#apply(boolean)} switched light/dark. */
    static void refresh() {
        BG = SccGui.BG;
        PANEL = SccGui.PANEL;
        HEADER_TOP = SccGui.HEADER_TOP;
        HEADER_BOT = SccGui.HEADER_BOT;
        HEADER_EDGE = SccGui.HEADER_EDGE;
        HEADER_LINE = SccGui.HEADER_LINE;
        BORDER = SccGui.BORDER;
        PANEL_SHADOW = SccGui.PANEL_SHADOW;
        INNER_HI = SccGui.PANEL_INNER_HI;
        INNER_LO = SccGui.PANEL_INNER_LO;
        TEXT = SccGui.TEXT;
        MUTED = SccGui.MUTED;
        ACCENT = SccGui.ACCENT;
        GOOD = SccGui.GOOD;
        WARN = SccGui.WARN;
        BAD = SccGui.BAD;
        SLOT_FACE = SccGui.SLOT_FACE;
        SLOT_EDGE_LO = SccGui.SLOT_EDGE_LO;
        SLOT_EDGE_HI = SccGui.SLOT_EDGE_HI;
        BTN_TOP = SccGui.BTN_TOP;
        BTN_BOT = SccGui.BTN_BOT;
        BTN_HOVER_TOP = SccGui.BTN_HOVER_TOP;
        BTN_HOVER_BOT = SccGui.BTN_HOVER_BOT;
        RAISED_SHADOW = SccGui.RAISED_SHADOW;
    }

    /** Bevelled chassis panel matching SccGui.panel(...). */
    public static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, PANEL);
        g.fill(x, y, x + w, y + 1, BORDER);
        g.fill(x, y + h - 1, x + w, y + h, PANEL_SHADOW);
        g.fill(x, y, x + 1, y + h, BORDER);
        g.fill(x + w - 1, y, x + w, y + h, PANEL_SHADOW);
        if (w > 4 && h > 4) {
            g.fill(x + 1, y + 1, x + w - 1, y + 2, INNER_HI);
            g.fill(x + 1, y + 1, x + 2, y + h - 1, INNER_HI);
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, INNER_LO);
            g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, INNER_LO);
        }
    }

    /** Recessed header strip matching SccGui.header(...). */
    public static void header(GuiGraphics g, int x, int y, int w, int h) {
        for (int row = 0; row < h; row++) {
            float t = h <= 1 ? 0.0F : (float) row / (h - 1);
            g.fill(x, y + row, x + w, y + row + 1, blend(HEADER_TOP, HEADER_BOT, t));
        }
        g.fill(x, y, x + w, y + 1, HEADER_EDGE);
        g.fill(x, y + h - 1, x + w, y + h, HEADER_LINE);
        g.fill(x, y + h - 1, x + Math.min(48, w), y + h, ACCENT);
    }

    /** Inset slot grid matching SccGui.slotsAround(...). */
    public static void slotGrid(GuiGraphics g, int x, int y, int columns, int rows) {
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                int sx = x + column * 18 - 1;
                int sy = y + row * 18 - 1;
                g.fill(sx, sy, sx + 18, sy + 18, SLOT_FACE);
                g.fill(sx, sy, sx + 18, sy + 1, SLOT_EDGE_LO);
                g.fill(sx, sy, sx + 1, sy + 18, SLOT_EDGE_LO);
                g.fill(sx + 17, sy + 1, sx + 18, sy + 18, SLOT_EDGE_HI);
                g.fill(sx + 1, sy + 17, sx + 18, sy + 18, SLOT_EDGE_HI);
            }
        }
    }

    /** Raised two-tone chassis matching SccGui.raised(...). */
    public static void raised(GuiGraphics g, int x, int y, int w, int h,
                              int top, int bottom, int edge) {
        boolean bordered = w >= 4 && h >= 4;
        for (int row = 0; row < h; row++) {
            int inset = bordered && row != 0 && row != h - 1 ? 0 : 1;
            float t = h <= 1 ? 0.0F : (float) row / (h - 1);
            g.fill(x + inset, y + row, x + w - inset, y + row + 1, blend(top, bottom, t));
        }
        int inset = bordered ? 1 : 0;
        g.fill(x + inset, y, x + w - inset, y + 1, edge);
        g.fill(x + inset, y + h - 1, x + w - inset, y + h, RAISED_SHADOW);
        g.fill(x, y + inset, x + 1, y + h - inset, edge);
        g.fill(x + w - 1, y + inset, x + w, y + h - inset, RAISED_SHADOW);
        if (bordered) {
            g.fill(x + 1, y + 1, x + w - 1, y + 2, lighten(top, 0.25F));
        }
    }

    /** Styled action button matching SccButton's two-tone chassis. */
    public static void button(GuiGraphics g, int x, int y, int w, int h, boolean hovered) {
        raised(g, x, y, w, h, hovered ? BTN_HOVER_TOP : BTN_TOP,
                hovered ? BTN_HOVER_BOT : BTN_BOT, hovered ? ACCENT : BORDER);
    }

    /** Ellipsised label with the original text colour. */
    public static void clipped(GuiGraphics g, Font font, String text, int x, int y, int width, int color) {
        if (font.width(text) <= width) {
            g.drawString(font, text, x, y, color, false);
            return;
        }
        String dot = ".";
        String cut = font.plainSubstrByWidth(text, Math.max(0, width - font.width(dot)));
        g.drawString(font, cut + dot, x, y, color, false);
    }

    private static int lighten(int color, float amount) {
        int result = color & 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            int channel = (color >> shift) & 0xFF;
            result |= Math.min(255, Math.round(channel + (255 - channel) * amount)) << shift;
        }
        return result;
    }

    private static int blend(int from, int to, float t) {
        int a = lerp((from >>> 24) & 0xFF, (to >>> 24) & 0xFF, t);
        int r = lerp((from >>> 16) & 0xFF, (to >>> 16) & 0xFF, t);
        int g = lerp((from >>> 8) & 0xFF, (to >>> 8) & 0xFF, t);
        int b = lerp(from & 0xFF, to & 0xFF, t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int lerp(int a, int b, float t) {
        return Math.round(a + (b - a) * t);
    }

    /** Animated star-field stage used by the network antenna screen. */
    public static void stage(GuiGraphics g, int x, int y, int w, int h, long seed, boolean linked) {
        panel(g, x, y, w, h);
        long now = System.nanoTime();
        float time = (now / 50_000_000L) % 10000L / 1000.0F;
        int accent = linked ? GOOD : ACCENT;
        int cx = x + w / 2;
        int cy = y + h - 9;
        int base = (int) Math.min(h - 12, w / 3);
        for (int ring = 0; ring < 3; ring++) {
            int radius = 5 + ring * Math.max(3, base / 3);
            int phase = Math.round((time * 6 + (seed & 7L) + ring * radius / 3) % radius);
            float alpha = 1.0F - phase / (float) Math.max(1, radius);
            int color = withAlpha(accent, Math.max(0.08F, alpha * 0.45F));
            for (int[] point : ringPoints(phase)) {
                int px = cx + point[0];
                int py = cy - radius + point[1];
                if (px >= x + 2 && px < x + w - 2 && py >= y + 2 && py < y + h - 2) {
                    g.fill(px, py, px + 1, py + 1, color);
                }
            }
        }
        // Mast and emitter: the visual anchor players recognise as the antenna.
        g.fill(cx - 5, cy + 1, cx + 6, cy + 3, 0xFF2A303C);
        g.fill(cx - 4, cy + 1, cx + 5, cy + 2, accent);
        g.fill(cx, cy - 14, cx + 2, cy + 1, 0xFF8C939F);
        float pulse = 0.6F + 0.4F * (float) Math.sin(time * 0.7);
        glow(g, cx + 1, cy - 15, 6, withAlpha(accent, pulse));
        g.fill(cx, cy - 15, cx + 2, cy - 13, 0xFFF2F6FF);
        if (linked) {
            // Beam towards the link slot at the centre-left of the panel.
            int tx = x + 72;
            int ty = y + 16;
            int steps = Math.max(Math.abs(tx - cx), Math.abs(ty - (cy - 15))) / 2;
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) Math.max(1, steps);
                int px = Math.round(cx + (tx - cx) * t);
                int py = Math.round((cy - 15) + (ty - (cy - 15)) * t);
                g.fill(px, py, px + 2, py + 2, withAlpha(accent, 0.9F - 0.5F * t));
            }
        }
    }

    private static void glow(GuiGraphics g, int cx, int cy, int radius, int color) {
        for (int dy = -radius; dy <= radius; dy++) {
            int span = radius - Math.abs(dy);
            if (span <= 0) continue;
            g.fill(cx - span, cy + dy, cx + span + 1, cy + dy + 1, withAlpha(color & 0x00FFFFFF | 0x40000000, 0.35F));
        }
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, color);
    }

    private static int withAlpha(int color, float alpha) {
        int a = Math.round(Math.max(0.0F, Math.min(1.0F, alpha)) * 255);
        return (a << 24) | (color & 0x00FFFFFF);
    }

    /** Deterministic rounded ring sampled from the original StarFx helper. */
    private static int[][] ringPoints(int radius) {
        int count = Math.max(8, radius * 4);
        int[][] points = new int[count][];
        for (int i = 0; i < count; i++) {
            double angle = (Math.PI * 2 * i) / count;
            points[i] = new int[]{(int) Math.round(Math.cos(angle) * radius), (int) Math.round(Math.sin(angle) * radius)};
        }
        return points;
    }
}
