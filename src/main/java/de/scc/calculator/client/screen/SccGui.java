package de.scc.calculator.client.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Drawing primitives reconstructed from the original SCC 1.6.5 {@code SccGui}.
 *
 * <p>The original renders every window procedurally. This port keeps the same
 * palette, bevels, glyph atlas and grid metrics, but writes directly through
 * {@link GuiGraphics#fill} instead of batching custom vertex consumers.</p>
 */
public final class SccGui {
    public static int BG = -15855079;
    public static int PANEL = -15328217;
    public static int HEADER = -14801356;
    public static int BORDER = -13418406;
    public static int ROW_ALT = 352321535;
    public static int ROW_HOVER = 822083583;
    public static int TEXT = -1511947;
    public static int MUTED = -7497813;
    public static int ACCENT = -10499592;
    public static int GOOD = -8660849;
    public static int WARN = -868018;
    public static int BAD = -1019528;
    public static int BASE_COLOR = -11143;
    public static int MODAL_VEIL = -436207616;
    public static int CHASSIS_TOP = -13880255;
    public static int CHASSIS_BOT = -14933461;
    public static int CHASSIS_HI = -12695205;
    public static int CHASSIS_LO = -15525857;
    public static int CHASSIS_EDGE = -15920873;
    public static int CHASSIS_PANEL = -15789029;
    public static int CHASSIS_PANEL_SHADE = -16250096;
    public static int GLYPH = -10237712;
    public static int GLYPH_ON = -5642241;
    public static int GLYPH_OFF = -11906204;
    public static int PANEL_SHADOW = -16184303;
    public static int PANEL_INNER_HI = -14472389;
    public static int PANEL_INNER_LO = -15986923;
    public static int WELL_LO = -15986665;
    public static int WELL_HI = -14011578;
    public static int TAB_SEL_FLAT = -14331800;
    public static int TAB_SEL_EDGE = -13730141;
    public static int TAB_SEL_HI = -11622706;
    public static int TAB_SEL_WASH = 644073712;
    public static int RAISED_SHADOW = -15723492;
    public static int INSET_BG = -15920616;
    public static int HEADER_TOP = -14406082;
    public static int HEADER_BOT = -15064528;
    public static int HEADER_EDGE = -14142906;
    public static int HEADER_LINE = -14011578;
    public static int GRID_HOVER = 872415231;
    public static int FLUID_FALLBACK = -12882016;
    public static int SCROLL_TRACK = -15262426;
    public static int SCROLL_THUMB = -11905688;
    public static int COUNT_BG = -1072819687;
    public static int COUNT_TEXT = -854273;
    public static int RESERVED = -19641;
    public static int RESERVED_DIM = -5735867;
    public static int BADGE_BG = -804384231;
    public static int BADGE_FLUID = -9448193;
    public static int BADGE_CHEM = -8592501;
    public static int BADGE_CHEM_HI = -1638422;
    public static int BADGE_SOURCE = -2732545;
    public static int BADGE_EXACT = -15798;
    public static int BTN_TOP = -14011579;
    public static int BTN_BOT = -14999248;
    public static int BTN_HOVER_TOP = -13287334;
    public static int BTN_HOVER_BOT = -14472646;
    public static int BTN_SEL_TOP = -12944219;
    public static int BTN_SEL_BOT = -14462613;
    public static int BTN_SEL_HOVER_TOP = -12086850;
    public static int BTN_SEL_HOVER_BOT = -13868665;
    public static int BTN_OFF_TOP = -14801870;
    public static int BTN_OFF_BOT = -15262681;
    public static int BTN_SEL_TEXT = -1;
    public static int BTN_SHADOW = Integer.MIN_VALUE;
    public static int BTN_ALERT_BASE = 1448999;
    public static int SEARCH_SEL = -12817456;
    public static int SEARCH_SEL_TEXT = -1;
    public static int ROW_SELECTED = 710920696;
    public static int ROW_BTN = -14472389;
    public static int ROW_BTN_HOVER = -13748151;
    public static int BAD_HOVER = -25950;
    public static int TREE_LINE = -14011579;
    public static int TREE_CRAFT = -11894859;
    public static int BAR_BG = -15657441;
    public static int BAR_FILL = -11887420;
    public static int BAR_IDLE = -7710150;
    public static int BAR_TIGHT = -2594214;
    public static int INFINITE = -2065424;
    public static int SCREEN_BG = -267908336;
    public static int PLATE_BG = -871360992;
    public static int PLATE_GOOD = -870430166;
    public static int ITEM_VEIL = 1358954495;
    public static int ITEM_SHADE = -671088640;
    public static int CHECK_ON = -15453889;
    public static int CHECK_OFF = -15065047;
    public static int SLOT_BG = -15328219;
    public static int SLOT_HI = -13616567;
    public static int SLOT_LO = -15986665;
    public static int LIGHT_BG = -16118252;
    public static int LIGHT_HI = -13418406;
    public static int LIGHT_LO = -16447733;
    public static int LIGHT_TEXT = -1511947;
    public static int HINT_TEXT = -8550502;
    public static int SLOT_FACE = -13024946;
    public static int SLOT_EDGE_HI = -11642777;
    public static int SLOT_EDGE_LO = -14670290;
    public static int BADGE_SOUL = -13770512;
    public static final int TOOLTIP_WIDTH = 200;

    private static final Map<String, String[]> GLYPHS = new HashMap<>();

    private SccGui() { }

    public static void begin() { }

    public static void end(GuiGraphics graphics) {
        // Direct fills need no batch flush; retain the call sites for parity.
    }

    public static void resetBatch() { }

    public static void rect(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
        int left = Math.min(x1, x2);
        int top = Math.min(y1, y2);
        int right = Math.max(x1, x2);
        int bottom = Math.max(y1, y2);
        if (left != right && top != bottom) {
            graphics.fill(left, top, right, bottom, color);
        }
    }

    public static void panel(GuiGraphics graphics, int x, int y, int width, int height, int fill) {
        rect(graphics, x, y, x + width, y + height, fill);
        rect(graphics, x, y, x + width, y + 1, BORDER);
        rect(graphics, x, y + height - 1, x + width, y + height, PANEL_SHADOW);
        rect(graphics, x, y, x + 1, y + height, BORDER);
        rect(graphics, x + width - 1, y, x + width, y + height, PANEL_SHADOW);
        if (width > 4 && height > 4) {
            rect(graphics, x + 1, y + 1, x + width - 1, y + 2, PANEL_INNER_HI);
            rect(graphics, x + 1, y + 1, x + 2, y + height - 1, PANEL_INNER_HI);
            rect(graphics, x + 1, y + height - 2, x + width - 1, y + height - 1, PANEL_INNER_LO);
            rect(graphics, x + width - 2, y + 1, x + width - 1, y + height - 1, PANEL_INNER_LO);
        }
    }

    public static void rail(GuiGraphics graphics, int x, int y, int width, int height) {
        panel(graphics, x, y, width, height, BG);
    }

    public static int wrapped(GuiGraphics graphics, Font font, Component text, int x, int y,
                              int width, int maxLines, int color) {
        List<FormattedCharSequence> lines = font.split(text, width);
        boolean clipped = maxLines > 0 && lines.size() > maxLines;
        if (clipped) {
            lines = font.split(text, Math.max(10, width - font.width("...")));
        }
        int shown = Math.min(maxLines, lines.size());
        for (int line = 0; line < shown; line++) {
            graphics.drawString(font, lines.get(line), x, y + line * 10, color, false);
        }
        if (clipped && shown > 0) {
            graphics.drawString(font, "...", x + font.width(lines.get(shown - 1)),
                    y + (shown - 1) * 10, color, false);
        }
        return Math.max(1, shown) * 10;
    }

    public static boolean clipped(GuiGraphics graphics, Font font, String text, int x, int y,
                                  int width, int color) {
        if (font.width(text) <= width) {
            graphics.drawString(font, text, x, y, color, false);
            return false;
        }
        String cut = font.plainSubstrByWidth(text, Math.max(0, width - font.width(".")));
        graphics.drawString(font, cut + ".", x, y, color, false);
        return true;
    }

    public static boolean fitted(GuiGraphics graphics, Font font, String text, int x, int y,
                                 int width, int color) {
        int textWidth = font.width(text);
        if (textWidth <= width) {
            graphics.drawString(font, text, x, y, color, false);
            return false;
        }
        float scale = Math.max(0.75F, (float) width / textWidth);
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y + (1.0F - scale) * 4.0F, 0.0F);
        pose.scale(scale, scale, 1.0F);
        boolean result = clipped(graphics, font, text, 0, 0, (int) (width / scale), color);
        pose.popPose();
        return result;
    }

    public static String capacity(long value) {
        return value >= 4611686018427387903L ? "\u221e" : num(value);
    }

    public static void rightAligned(GuiGraphics graphics, Font font, String text, int right, int y,
                                    int color) {
        graphics.drawString(font, text, right - font.width(text), y, color, false);
    }

    public static void hLine(GuiGraphics graphics, int x, int y, int width, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
    }

    public static void arrow(GuiGraphics graphics, int x, int y, int width, int color) {
        int body = Math.max(4, width - 4);
        rect(graphics, x, y - 1, x + body, y + 1, color);
        for (int step = 0; step < 4; step++) {
            int span = 4 - step;
            rect(graphics, x + body + step, y - span, x + body + step + 1, y + span, color);
        }
    }

    public static void cross(GuiGraphics graphics, int x, int y, int width, int color) {
        for (int step = 2; step < width - 2; step++) {
            rect(graphics, x + step, y + step, x + step + 1, y + step + 1, color);
            rect(graphics, x + width - 1 - step, y + step, x + width - step, y + step + 1, color);
        }
    }

    public static void slot(GuiGraphics graphics, int x, int y) {
        rect(graphics, x, y, x + 18, y + 18, SLOT_BG);
        rect(graphics, x, y, x + 18, y + 1, SLOT_LO);
        rect(graphics, x, y, x + 1, y + 18, SLOT_LO);
        rect(graphics, x, y + 17, x + 18, y + 18, SLOT_HI);
        rect(graphics, x + 17, y, x + 18, y + 18, SLOT_HI);
    }

    public static void slotLight(GuiGraphics graphics, int x, int y) {
        rect(graphics, x, y, x + 18, y + 18, SLOT_FACE);
        rect(graphics, x, y, x + 18, y + 1, SLOT_EDGE_LO);
        rect(graphics, x, y, x + 1, y + 18, SLOT_EDGE_LO);
        rect(graphics, x, y + 17, x + 18, y + 18, SLOT_EDGE_HI);
        rect(graphics, x + 17, y, x + 18, y + 18, SLOT_EDGE_HI);
    }

    public static void slotGrid(GuiGraphics graphics, int x, int y, int columns, int rows) {
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                slot(graphics, x + column * 18, y + row * 18);
            }
        }
    }

    public static void slotGridLight(GuiGraphics graphics, int x, int y, int columns, int rows) {
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                slotLight(graphics, x + column * 18, y + row * 18);
            }
        }
    }

    public static void well(GuiGraphics graphics, int x, int y, int columns, int rows) {
        int width = columns * 18;
        int height = rows * 18;
        rect(graphics, x - 2, y - 2, x + width + 2, y, WELL_LO);
        rect(graphics, x - 2, y + height, x + width + 2, y + height + 2, WELL_HI);
        rect(graphics, x - 2, y - 2, x, y + height + 2, WELL_LO);
        rect(graphics, x + width, y - 2, x + width + 2, y + height + 2, WELL_HI);
    }

    public static void slotsAround(GuiGraphics graphics, int x, int y, int columns, int rows) {
        slotGridLight(graphics, x - 1, y - 1, columns, rows);
    }

    public static void slotAround(GuiGraphics graphics, int x, int y) {
        slotLight(graphics, x - 1, y - 1);
    }

    public static void tab(GuiGraphics graphics, int x, int y, int width, int height,
                           boolean selected, boolean hovered) {
        if (width < 6 || height < 6) {
            graphics.fill(x, y, x + width, y + height, selected ? TAB_SEL_FLAT : CHASSIS_BOT);
            return;
        }
        int top = hovered ? lighten(CHASSIS_TOP, 0.3F) : CHASSIS_TOP;
        int bottom = hovered ? lighten(CHASSIS_BOT, 0.3F) : CHASSIS_BOT;
        for (int row = 0; row < height; row++) {
            int inset = row != 0 && row != height - 1 ? 0 : 1;
            float blend = height <= 1 ? 0.0F : (float) row / (height - 1);
            rect(graphics, x + inset, y + row, x + width - inset, y + row + 1,
                    blend(top, bottom, blend));
        }
        int edge = selected ? TAB_SEL_EDGE : CHASSIS_EDGE;
        rect(graphics, x + 1, y, x + width - 1, y + 1, edge);
        rect(graphics, x + 1, y + height - 1, x + width - 1, y + height, edge);
        rect(graphics, x, y + 1, x + 1, y + height - 1, edge);
        rect(graphics, x + width - 1, y + 1, x + width, y + height - 1, edge);
        int highlight = selected ? TAB_SEL_HI : CHASSIS_HI;
        rect(graphics, x + 2, y + 1, x + width - 2, y + 2, highlight);
        rect(graphics, x + 1, y + 2, x + 2, y + height - 2, highlight);
        rect(graphics, x + 2, y + height - 2, x + width - 2, y + height - 1, CHASSIS_LO);
        rect(graphics, x + width - 2, y + 2, x + width - 1, y + height - 2, CHASSIS_LO);
        rect(graphics, x + 2, y + 2, x + width - 2, y + height - 2,
                hovered ? lighten(CHASSIS_PANEL, 0.16F) : CHASSIS_PANEL);
        rect(graphics, x + 2, y + 2, x + width - 2, y + 3, CHASSIS_PANEL_SHADE);
        rect(graphics, x + 2, y + 2, x + 3, y + height - 2, CHASSIS_PANEL_SHADE);
        if (selected) {
            rect(graphics, x + 3, y + 3, x + width - 2, y + height - 2, TAB_SEL_WASH);
        }
    }

    public static void raised(GuiGraphics graphics, int x, int y, int width, int height,
                              int top, int bottom, int edge) {
        boolean bordered = width >= 4 && height >= 4;
        for (int row = 0; row < height; row++) {
            int inset = bordered && row != 0 && row != height - 1 ? 0 : 1;
            float blend = height <= 1 ? 0.0F : (float) row / (height - 1);
            rect(graphics, x + inset, y + row, x + width - inset, y + row + 1,
                    blend(top, bottom, blend));
        }
        int inset = bordered ? 1 : 0;
        rect(graphics, x + inset, y, x + width - inset, y + 1, edge);
        rect(graphics, x + inset, y + height - 1, x + width - inset, y + height, RAISED_SHADOW);
        rect(graphics, x, y + inset, x + 1, y + height - inset, edge);
        rect(graphics, x + width - 1, y + inset, x + width, y + height - inset, RAISED_SHADOW);
        if (bordered) {
            rect(graphics, x + 1, y + 1, x + width - 1, y + 2, lighten(top, 0.25F));
        }
    }

    public static void inset(GuiGraphics graphics, int x, int y, int width, int height) {
        rect(graphics, x, y, x + width, y + height, INSET_BG);
        rect(graphics, x, y, x + width, y + 1, SLOT_LO);
        rect(graphics, x, y, x + 1, y + height, SLOT_LO);
        rect(graphics, x, y + height - 1, x + width, y + height, SLOT_HI);
        rect(graphics, x + width - 1, y, x + width, y + height, SLOT_HI);
    }

    public static void lightInset(GuiGraphics graphics, int x, int y, int width, int height) {
        rect(graphics, x, y, x + width, y + height, LIGHT_BG);
        rect(graphics, x, y, x + width, y + 1, LIGHT_LO);
        rect(graphics, x, y, x + 1, y + height, LIGHT_LO);
        rect(graphics, x, y + height - 1, x + width, y + height, LIGHT_HI);
        rect(graphics, x + width - 1, y, x + width, y + height, LIGHT_HI);
    }

    public static void outline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        rect(graphics, x, y, x + width, y + 1, color);
        rect(graphics, x, y + height - 1, x + width, y + height, color);
        rect(graphics, x, y + 1, x + 1, y + height - 1, color);
        rect(graphics, x + width - 1, y + 1, x + width, y + height - 1, color);
    }

    public static void textField(GuiGraphics graphics, Font font, String text, int x, int y,
                                 int width, int height, boolean focused, String hint) {
        lightInset(graphics, x, y, width, height);
        if (focused) {
            outline(graphics, x, y, width, height, ACCENT);
        }
        int lineY = y + (height - 8) / 2;
        int textWidth = width - 8;
        String shown = text;
        while (!shown.isEmpty() && font.width(shown) > textWidth) {
            shown = shown.substring(1);
        }
        if (shown.isEmpty() && !focused && hint != null && !hint.isEmpty()) {
            graphics.drawString(font, font.plainSubstrByWidth(hint, textWidth), x + 4, lineY,
                    HINT_TEXT, false);
            return;
        }
        graphics.drawString(font, shown, x + 4, lineY, LIGHT_TEXT, false);
        if (focused && System.currentTimeMillis() / 500L % 2L == 0L) {
            int cursor = x + 4 + font.width(shown);
            graphics.fill(cursor, lineY - 1, cursor + 1, lineY + 9, LIGHT_TEXT);
        }
    }

    public static void header(GuiGraphics graphics, int x, int y, int width, int height) {
        for (int row = 0; row < height; row++) {
            float blend = height <= 1 ? 0.0F : (float) row / (height - 1);
            rect(graphics, x, y + row, x + width, y + row + 1, blend(HEADER_TOP, HEADER_BOT, blend));
        }
        rect(graphics, x, y, x + width, y + 1, HEADER_EDGE);
        rect(graphics, x, y + height - 1, x + width, y + height, HEADER_LINE);
        rect(graphics, x, y + height - 1, x + 48, y + height, ACCENT);
    }

    public static void tooltip(GuiGraphics graphics, Font font, @Nullable String text, int mouseX,
                               int mouseY) {
        if (text != null && !text.isEmpty()) {
            graphics.renderTooltip(font, Component.literal(text), mouseX, mouseY);
        }
    }

    public static void tooltip(GuiGraphics graphics, Font font, @Nullable Component text,
                               int mouseX, int mouseY) {
        if (text != null) {
            graphics.renderTooltip(font, text, mouseX, mouseY);
        }
    }

    public static void tooltip(GuiGraphics graphics, Font font, @Nullable List<Component> lines,
                               int mouseX, int mouseY) {
        if (lines != null && !lines.isEmpty()) {
            graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    public static boolean hasGlyph(String glyph) {
        return glyph != null && GLYPHS.containsKey(glyph);
    }

    public static int glyphWidth(@Nullable String glyph) {
        String[] art = glyph == null ? null : GLYPHS.get(glyph);
        return art != null && art.length != 0 ? art[0].length() : 0;
    }

    public static void glyph(GuiGraphics graphics, String glyph, int x, int y, int width, int height,
                             int color) {
        String[] art = GLYPHS.get(glyph);
        if (art == null || art.length == 0) return;
        int startX = x + (width - art[0].length()) / 2;
        int startY = y + (height - art.length) / 2;
        for (int row = 0; row < art.length; row++) {
            String line = art[row];
            for (int column = 0; column < line.length(); column++) {
                if (line.charAt(column) == '#') {
                    rect(graphics, startX + column, startY + row,
                            startX + column + 1, startY + row + 1, color);
                }
            }
        }
    }

    public static void craftBadge(GuiGraphics graphics, int x, int y) {
        rect(graphics, x + 9, y + 9, x + 16, y + 16, BADGE_BG);
        rect(graphics, x + 10, y + 12, x + 15, y + 13, ACCENT);
        rect(graphics, x + 12, y + 10, x + 13, y + 15, ACCENT);
    }

    public static void plusBadge(GuiGraphics graphics, int x, int y) {
        craftBadge(graphics, x, y);
    }

    public static void fluidBadge(GuiGraphics graphics, int x, int y) {
        rect(graphics, x, y, x + 7, y + 7, BADGE_BG);
        rect(graphics, x + 3, y + 1, x + 4, y + 2, BADGE_FLUID);
        rect(graphics, x + 2, y + 2, x + 5, y + 4, BADGE_FLUID);
        rect(graphics, x + 1, y + 4, x + 6, y + 6, BADGE_FLUID);
    }

    public static void chemicalBadge(GuiGraphics graphics, int x, int y) {
        rect(graphics, x, y, x + 7, y + 7, BADGE_BG);
        rect(graphics, x + 2, y + 1, x + 5, y + 2, BADGE_CHEM);
        rect(graphics, x + 1, y + 2, x + 6, y + 5, BADGE_CHEM);
        rect(graphics, x + 2, y + 5, x + 5, y + 6, BADGE_CHEM);
        rect(graphics, x + 2, y + 2, x + 3, y + 3, BADGE_CHEM_HI);
    }

    public static void sourceBadge(GuiGraphics graphics, int x, int y) {
        rect(graphics, x, y, x + 7, y + 7, BADGE_BG);
        rect(graphics, x + 3, y + 1, x + 4, y + 6, BADGE_SOURCE);
        rect(graphics, x + 2, y + 2, x + 5, y + 5, BADGE_SOURCE);
        rect(graphics, x + 1, y + 3, x + 6, y + 4, BADGE_SOURCE);
        rect(graphics, x + 3, y + 2, x + 4, y + 3, -603649);
    }

    public static void soulBadge(GuiGraphics graphics, int x, int y) {
        rect(graphics, x, y, x + 7, y + 7, BADGE_BG);
        rect(graphics, x + 3, y + 1, x + 4, y + 2, BADGE_SOUL);
        rect(graphics, x + 2, y + 2, x + 5, y + 4, BADGE_SOUL);
        rect(graphics, x + 1, y + 4, x + 6, y + 6, BADGE_SOUL);
        rect(graphics, x + 3, y + 4, x + 4, y + 5, -3539969);
    }

    public static void lockBadge(GuiGraphics graphics, int x, int y, int color) {
        rect(graphics, x + 1, y + 1, x + 8, y + 9, BADGE_BG);
        rect(graphics, x + 3, y + 2, x + 6, y + 3, color);
        rect(graphics, x + 2, y + 3, x + 3, y + 5, color);
        rect(graphics, x + 6, y + 3, x + 7, y + 5, color);
        rect(graphics, x + 2, y + 5, x + 7, y + 8, color);
    }

    public static boolean onScrollbar(double mouseX, double mouseY, int x, int y, int height) {
        return mouseX >= x - 2 && mouseX <= x + 6 && mouseY >= y && mouseY < y + height;
    }

    public static int scrollFromMouse(double mouseY, int y, int height, int entries, int columns,
                                      int visibleRows) {
        int rows = (entries + columns - 1) / columns;
        if (rows <= visibleRows) return 0;
        int thumb = Math.max(12, height * visibleRows / rows);
        double track = Math.max(1, height - thumb);
        double fraction = (mouseY - y - thumb / 2.0) / track;
        return (int) Math.round(Math.max(0.0, Math.min(1.0, fraction)) * (rows - visibleRows));
    }

    public static void verticalScrollbar(GuiGraphics graphics, int x, int y, int height, int entries,
                                         int columns, int visibleRows, int scroll) {
        int rows = (entries + columns - 1) / columns;
        if (rows <= visibleRows) return;
        int thumb = Math.max(12, height * visibleRows / rows);
        int thumbY = y + (height - thumb) * scroll / Math.max(1, rows - visibleRows);
        rect(graphics, x, y, x + 4, y + height, SCROLL_TRACK);
        rect(graphics, x + 1, thumbY + 1, x + 3, thumbY + thumb - 1, SCROLL_THUMB);
        rect(graphics, x + 1, thumbY + 1, x + 2, thumbY + thumb - 1, ACCENT);
    }

    public static boolean inGrid(double mouseX, double mouseY, int x, int y, int columns, int rows) {
        return mouseX >= x && mouseX < x + columns * 18 && mouseY >= y && mouseY < y + rows * 18;
    }

    public static int gridIndexAt(double mouseX, double mouseY, int x, int y, int columns, int rows,
                                  int scroll) {
        if (!inGrid(mouseX, mouseY, x, y, columns, rows)) return -1;
        int column = (int) ((mouseX - x) / 18.0);
        int row = (int) ((mouseY - y) / 18.0);
        return column >= 0 && column < columns && row >= 0 && row < rows
                ? (scroll + row) * columns + column : -1;
    }

    public static void count(GuiGraphics graphics, Font font, int x, int y, String text) {
        count(graphics, font, x, y, text, true, true, COUNT_TEXT);
    }

    private static void count(GuiGraphics graphics, Font font, int x, int y, String text,
                              boolean background, boolean drawText, int color) {
        if (text == null || text.isEmpty()) return;
        int textWidth = font.width(text);
        float scale = 0.75F;
        if (textWidth * scale > 16.0F) {
            scale = Math.max(0.5F, 16.0F / textWidth);
        }
        int width = (int) Math.ceil(textWidth * scale);
        int height = (int) Math.ceil(7.0F * scale);
        int drawX = x + 16 - width;
        int drawY = y + 17 - height;
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(0.0F, 0.0F, 260.0F);
        if (background) {
            rect(graphics, drawX - 1, drawY - 1, x + 17, y + 17, COUNT_BG);
        }
        pose.translate(drawX, drawY, 0.0F);
        pose.scale(scale, scale, 1.0F);
        if (drawText) {
            graphics.drawString(font, text, 0, 0, color, false);
        }
        pose.popPose();
    }

    public static String shortNumber(long value) {
        if (value >= 0L && value < 1000L) return Long.toString(value);
        boolean negative = value < 0L;
        long magnitude = Math.abs(value);
        String suffix;
        long divisor;
        if (magnitude < 1_000_000L) {
            suffix = "K";
            divisor = 1_000L;
        } else if (magnitude < 1_000_000_000L) {
            suffix = "M";
            divisor = 1_000_000L;
        } else if (magnitude < 1_000_000_000_000L) {
            suffix = "B";
            divisor = 1_000_000_000L;
        } else {
            suffix = "T";
            divisor = 1_000_000_000_000L;
        }
        return (negative ? "-" : "") + (magnitude / divisor) + suffix;
    }

    public static String num(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    public static String stacks(ItemStack stack, long amount) {
        if (stack == null || stack.isEmpty()) return "";
        int max = Math.max(1, stack.getMaxStackSize());
        if (max <= 1 || amount < max) return "";
        long full = amount / max;
        long remainder = amount % max;
        return remainder == 0L ? full + " x " + max : full + " x " + max + " + " + remainder;
    }

    public static Map<String, Long> playerInventory() {
        Map<String, Long> counts = new HashMap<>();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return counts;
        Inventory inventory = minecraft.player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) continue;
            counts.merge(stack.getItem().toString(), (long) stack.getCount(), Long::sum);
        }
        return counts;
    }

    /** Draws the visible slice of a terminal snapshot and returns the hovered stack. */
    public static ItemStack renderItemGrid(GuiGraphics graphics, Font font,
                                           List<TerminalSnapshotPayload.Entry> entries,
                                           int x, int y, int columns, int rows, int scroll,
                                           int mouseX, int mouseY) {
        ItemStack hovered = ItemStack.EMPTY;
        int first = scroll * columns;
        int visible = Math.max(0, Math.min(columns * rows, entries.size() - first));
        for (int index = 0; index < visible; index++) {
            TerminalSnapshotPayload.Entry entry = entries.get(first + index);
            int cellX = x + index % columns * 18;
            int cellY = y + index / columns * 18;
            boolean over = mouseX >= cellX && mouseX < cellX + 18
                    && mouseY >= cellY && mouseY < cellY + 18;
            if (over) {
                graphics.fill(cellX + 1, cellY + 1, cellX + 17, cellY + 17, GRID_HOVER);
            }
            ItemStack display = entry.display();
            if (!display.isEmpty()) {
                graphics.renderItem(display, cellX + 1, cellY + 1);
                if (over) hovered = display;
            } else {
                String label = entry.label();
                if (label.length() > 2) label = label.substring(0, 2);
                graphics.drawString(font, label, cellX + 4, cellY + 5, SccGui.TEXT, false);
            }
            if (entry.kind() == TerminalSnapshotPayload.KIND_FLUID) {
                fluidBadge(graphics, cellX + 1, cellY + 1);
            } else if (entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL) {
                chemicalBadge(graphics, cellX + 1, cellY + 1);
            } else if (entry.kind() == TerminalSnapshotPayload.KIND_SOURCE) {
                sourceBadge(graphics, cellX + 1, cellY + 1);
            } else if (entry.kind() == TerminalSnapshotPayload.KIND_SOUL) {
                soulBadge(graphics, cellX + 1, cellY + 1);
            }
            if (entry.count() > 1L) {
                count(graphics, font, cellX, cellY, shortNumber(entry.count()));
            }
        }
        return hovered;
    }

    private static int lighten(int color, float amount) {
        int result = color & 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            int channel = color >> shift & 0xFF;
            result |= Math.min(255, (int) (channel + (255 - channel) * amount)) << shift;
        }
        return result;
    }

    private static int blend(int from, int to, float amount) {
        int result = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int left = from >> shift & 0xFF;
            int right = to >> shift & 0xFF;
            result |= (int) (left + (right - left) * amount) << shift;
        }
        return result;
    }

    static {
        GLYPHS.put("category", new String[]{"###.###.", "###.###.", "###.###.", "........", "###.###.", "###.###.", "###.###.", "........"});
        GLYPHS.put("hammer", new String[]{"........", ".######.", ".######.", "..####..", "...##...", "...##...", "...##...", "........"});
        GLYPHS.put("anvil", new String[]{"........", "#######.", ".######.", "...##...", "...##...", "..####..", ".######.", "........"});
        GLYPHS.put("search", new String[]{"..###...", ".#...#..", "#.....#.", "#.....#.", ".#...#..", "..###.#.", ".......#", "........"});
        GLYPHS.put("check", new String[]{"........", "......##", ".....##.", "##..##..", ".##.##..", "..###...", "...#....", "........"});
        GLYPHS.put("sort", new String[]{"...#....", "..###...", ".#####..", "........", "........", ".#####..", "..###...", "...#...."});
        GLYPHS.put("pin", new String[]{"..####..", ".##..##.", ".##..##.", "..####..", ".######.", "...##...", "...##...", "....#..."});
        GLYPHS.put("pin_big", new String[]{".......###...", "......#####..", ".....#######.", ".....########", "....#########", "....#########", "....########.", "....#######..", "...######....", "..###........", ".###.........", ".##..........", "............."});
        GLYPHS.put("list", new String[]{"........", "##.#####", "........", "##.#####", "........", "##.#####", "........", "........"});
        GLYPHS.put("mouse", new String[]{"..####..", ".#.##.#.", ".#.##.#.", ".#....#.", ".#....#.", ".#....#.", "..####..", "........"});
        GLYPHS.put("mouse_plus", new String[]{"..###...", ".#.#.#..", ".#.#.#..", ".#...#.#", ".#...###", ".#...#.#", "..###...", "........"});
        GLYPHS.put("refresh", new String[]{"..####..", ".##..##.", ".#....#.", "........", "........", ".#....#.", ".##..##.", "..####.."});
        GLYPHS.put("layout", new String[]{"########", "#......#", "########", "#......#", "########", "#..#...#", "#..#...#", "########"});
        GLYPHS.put("flow_in", new String[]{"........", "...##...", "...##...", ".######.", "..####..", "...##...", "........", "..####.."});
        GLYPHS.put("flow_out", new String[]{"..####..", "........", "...##...", "..####..", ".######.", "...##...", "...##...", "........"});
        GLYPHS.put("flow_both", new String[]{"...##...", "..####..", ".##..##.", "...##...", "...##...", ".##..##.", "..####..", "...##..."});
        GLYPHS.put("void", new String[]{"########", "########", ".######.", "..####..", "...##...", "...##...", "........", "...##..."});
        GLYPHS.put("hole", new String[]{"..####..", ".#....##", "#..##..#", "#.#..#.#", "#.#..#.#", "#..##..#", "##....#.", "..####.."});
        GLYPHS.put("lock", new String[]{"..####..", ".#....#.", ".#....#.", "########", "##....##", "##.##.##", "##....##", "########"});
        GLYPHS.put("battery", new String[]{"...##...", ".######.", ".#....#.", ".#..#.#.", ".#.###.#", ".#..#..#", ".#....#.", ".######."});
        GLYPHS.put("bolt", new String[]{"....###.", "...###..", "..###...", ".######.", "...###..", "..###...", ".###....", "##......"});
        GLYPHS.put("flask", new String[]{"..####..", "...##...", "...##...", "..####..", ".######.", "########", "########", ".######."});
        GLYPHS.put("clock", new String[]{"..####..", ".#....#.", "#..#...#", "#..#...#", "#..###.#", "#......#", ".#....#.", "..####.."});
        GLYPHS.put("gear", new String[]{"..#..#..", ".######.", ".##..##.", "##....##", "##....##", ".##..##.", ".######.", "..#..#.."});
        GLYPHS.put("netcheck", new String[]{"...##...", "..####..", "..#..#..", ".##..##.", ".######.", "###..###", "########", "........"});
        GLYPHS.put("bell", new String[]{"...##...", "..####..", ".######.", ".######.", ".######.", "########", "........", "...##..."});
        GLYPHS.put("bell_errors", new String[]{"...##...", "..#..#..", ".#.##.#.", ".#.##.#.", ".#....#.", "#..##..#", "########", "...##..."});
        GLYPHS.put("bell_off", new String[]{"#..##...", ".#.###..", ".##.###.", ".###.##.", ".####.#.", "######.#", "........", "...##..#"});
        GLYPHS.put("question", new String[]{"..####..", ".##..##.", ".....##.", "....##..", "...##...", "...##...", "........", "...##..."});
        GLYPHS.put("flame", new String[]{"...#....", "...##...", "..###...", "..####..", ".##.###.", ".#...##.", ".##.##..", "..###..."});
        GLYPHS.put("orders", new String[]{"..####..", "##.##.##", "#......#", "#.####.#", "#......#", "#.###..#", "#......#", "########"});
        GLYPHS.put("history", new String[]{"........", "......#.", ".....##.", ".#..###.", ".##.###.", ".######.", ".######.", "########"});
        GLYPHS.put("cross", new String[]{"........", ".#....#.", "..#..#..", "...##...", "...##...", "..#..#..", ".#....#.", "........"});
        GLYPHS.put("back", new String[]{"........", "...##...", "..##....", ".##.....", "##......", ".##.....", "..##....", "...##..."});
        GLYPHS.put("magnet", new String[]{".######.", "##....##", "##....##", "##....##", "##....##", "........", "##....##", "##....##"});
        GLYPHS.put("food", new String[]{"...###..", "..#####.", "..#####.", "..####..", "..###...", ".#......", "#.#.....", "##......"});
        GLYPHS.put("bag", new String[]{"..####..", "..#..#..", ".######.", "#......#", "#.####.#", "#......#", "#......#", ".######."});
        GLYPHS.put("controller", new String[]{"########", "#......#", "#....#.#", "#.#..#.#", "#.#.##.#", "########", "...##...", ".######."});
        GLYPHS.put("more", new String[]{"........", "........", "........", "##.##.##", "##.##.##", "........", "........", "........"});
        GLYPHS.put("radio", new String[]{"#......#", "#.#..#.#", "#.#..#.#", "#.#..#.#", "#..##..#", "...##...", "...##...", "..####.."});
        GLYPHS.put("hidden", new String[]{".......#", "..#####.", ".#...##.", "#..##..#", "#..##..#", ".##...#.", ".#####..", "#......."});
        GLYPHS.put("scale", new String[]{"####....", "##......", "#.#.....", "#..#....", "....#..#", ".....#.#", "......##", "....####"});
        GLYPHS.put("swap", new String[]{".....#..", "#######.", ".....#..", "........", "..#.....", ".#######", "..#.....", "........"});
        GLYPHS.put("funnel", new String[]{"########", ".######.", "..####..", "...##...", "...##...", "...##...", "...#....", "........"});
        GLYPHS.put("drop", new String[]{"...#....", "...#....", "..###...", ".#####..", ".#####..", ".#####..", "..###...", "........"});
    }
}
