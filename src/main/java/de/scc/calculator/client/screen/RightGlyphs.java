package de.scc.calculator.client.screen;

import de.scc.calculator.network.SccSecurity;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * Pixel-art glyphs for the four security rights shown in the terminal.
 * All geometry and constants are preserved from the original SCC 1.6.5;
 * nothing here was NeoForge-specific.
 */
public final class RightGlyphs {
    public static final int BOX = 12;
    public static final int GAP = 3;
    public static final int WIDTH = 57;

    private static final String[] TAKE = {
            "...##...", "..####..", ".######.", "...##...", "...##...", "........", "########", "########"
    };
    private static final String[] PUT = {
            "...##...", "...##...", "...##...", ".######.", "..####..", "...##...", "########", "########"
    };
    private static final String[] ORDER = {
            "##......", "####....", "######..", "########", "########", "######..", "####....", "##......"
    };
    private static final String[] BUILD = {
            "..#####.", ".######.", "..#####.", "....#...", "....#...", "...#....", "...#....", "..#....."
    };

    private RightGlyphs() {
    }

    private static String[] artOf(SccSecurity.Right right) {
        return switch (right) {
            case TAKE -> TAKE;
            case PUT -> PUT;
            case ORDER -> ORDER;
            case BUILD -> BUILD;
        };
    }

    public static void draw(GuiGraphics graphics, SccSecurity.Right right, int x, int y, int color) {
        String[] art = artOf(right);

        for (int row = 0; row < art.length; row++) {
            String line = art[row];

            for (int column = 0; column < line.length(); column++) {
                if (line.charAt(column) == '#') {
                    graphics.fill(x + column, y + row, x + column + 1, y + row + 1, color);
                }
            }
        }
    }

    public static void box(GuiGraphics graphics, SccSecurity.Right right, int x, int y,
            boolean checked, boolean on, boolean hovered) {
        SccGui.inset(graphics, x, y, 12, 12);
        if (checked) {
            graphics.fill(x + 1, y + 1, x + 12 - 1, y + 12 - 1, on ? SccGui.CHECK_ON : SccGui.CHECK_OFF);
        }

        if (hovered) {
            graphics.fill(x + 1, y + 1, x + 12 - 1, y + 12 - 1, SccGui.ROW_HOVER);
        }

        int color = !on ? SccGui.GLYPH_OFF : (checked ? SccGui.GLYPH_ON : SccGui.GLYPH_OFF);
        draw(graphics, right, x + 2, y + 2, color);
        if (checked && on) {
            graphics.fill(x, y, x + 12, y + 1, SccGui.ACCENT);
            graphics.fill(x, y + 12 - 1, x + 12, y + 12, SccGui.ACCENT);
            graphics.fill(x, y, x + 1, y + 12, SccGui.ACCENT);
            graphics.fill(x + 12 - 1, y, x + 12, y + 12, SccGui.ACCENT);
        }
    }

    public static int columnX(int x, SccSecurity.Right right) {
        return x + right.ordinal() * 15;
    }

    public static Component tip(SccSecurity.Right right) {
        return Component.translatable("scc.gui.security.right." + right.id());
    }
}
