package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.client.RecipeViewers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Search field with the original SCC inline rendering, history and caret behaviour. */
public class SearchBox extends EditBox {
    public static final int HISTORY_MAX = 20;
    private static final long SETTLE_MS = 1500L;

    private int mark;
    private boolean history;
    private int historyAt = -1;
    private String typed = "";
    private long changedAt;
    private boolean settled = true;
    private boolean recalling;

    public SearchBox(Font font, int x, int y, int width, int height, Component message) {
        super(font, x, y, width, height, message);
        setBordered(false);
    }

    public SearchBox history() {
        history = true;
        return this;
    }

    @Override
    public void setValue(String value) {
        super.setValue(value);
        if (!recalling) noteTyping();
    }

    @Override
    public void insertText(String text) {
        super.insertText(text);
        noteTyping();
    }

    @Override
    public void deleteChars(int count) {
        super.deleteChars(count);
        noteTyping();
    }

    @Override
    public void deleteWords(int count) {
        super.deleteWords(count);
        noteTyping();
    }

    private void noteTyping() {
        if (!history) return;
        historyAt = -1;
        changedAt = System.currentTimeMillis();
        settled = false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (history && isFocused()) {
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_UP
                    || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN) {
                recall(keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_UP ? 1 : -1);
                return true;
            }
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
                    || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
                remember();
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void recall(int direction) {
        List<String> values = searchHistory();
        if (values.isEmpty()) return;
        if (historyAt == -1) {
            remember();
            typed = getValue();
        }
        int next = historyAt + direction;
        if (historyAt == -1 && direction > 0 && next < values.size()
                && values.get(next).equals(getValue())) {
            next++;
        }
        if (next < values.size() && next >= -1) {
            historyAt = next;
            recalling = true;
            try {
                super.setValue(next == -1 ? typed : values.get(next));
                moveCursorToEnd(false);
            } finally {
                recalling = false;
            }
            settled = true;
        }
    }

    public void remember() {
        if (!history) return;
        settled = true;
        String value = getValue().trim();
        if (value.isEmpty()) return;
        List<String> values = searchHistory();
        if (values.isEmpty() || !values.get(0).equals(value)) {
            values.remove(value);
            values.add(0, value);
            while (values.size() > HISTORY_MAX) {
                values.remove(values.size() - 1);
            }
            SccConfig.save();
        }
    }

    private static List<String> searchHistory() {
        SccConfig config = SccConfig.get();
        List<String> values = config.searchHistory;
        if (values == null) {
            values = new ArrayList<>();
            config.searchHistory = values;
        }
        return values;
    }

    private void settle() {
        if (history && !settled && System.currentTimeMillis() - changedAt >= SETTLE_MS) {
            remember();
        }
    }

    @Override
    public void setFocused(boolean focused) {
        if (!focused && isFocused() && !settled) {
            remember();
        }
        super.setFocused(focused);
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The terminal renders this field inline at the exact original coordinates.
    }

    @Override
    public void setHighlightPos(int position) {
        super.setHighlightPos(position);
        mark = Math.max(0, Math.min(position, getValue().length()));
    }

    public int selectionStart() {
        return Math.min(getCursorPosition(), mark);
    }

    public int selectionEnd() {
        return Math.max(getCursorPosition(), mark);
    }

    /**
     * Mirrors the focused recipe-viewer search into this box, respecting the
     * terminal's sync toggle. Returns true when a focused viewer was found.
     */
    public boolean syncViewer() {
        if (!SccConfig.get().jeiSearchSync) {
            return false;
        }
        return RecipeViewers.pullFilterText(value -> {
            if (value.equals(getValue())) {
                return;
            }
            // A viewer-driven change is not SCC typing: keep it out of the history.
            recalling = true;
            try {
                setValue(value);
            } finally {
                recalling = false;
            }
        });
    }

    public void renderInto(GuiGraphics graphics, Font font, int x, int y, int width, int height,
                           String hint) {
        if (Minecraft.getInstance().screen instanceof SccNetworkTerminalScreen<?>) {
            // The terminal search field is the only box that mirrors a viewer; the
            // screen owner does not need to call syncViewer() per frame.
            syncViewer();
        }
        settle();
        SccGui.lightInset(graphics, x, y, width, height);
        if (isFocused()) {
            SccGui.outline(graphics, x, y, width, height, SccGui.ACCENT);
        }
        int lineY = y + (height - 8) / 2;
        int textX = x + 4;
        int textWidth = width - 8;
        String value = getValue();
        if (value.isEmpty() && !isFocused()) {
            if (hint != null && !hint.isEmpty()) {
                graphics.drawString(font, font.plainSubstrByWidth(hint, textWidth), textX, lineY,
                        SccGui.HINT_TEXT, false);
            }
            return;
        }
        int cursor = Math.max(0, Math.min(getCursorPosition(), value.length()));
        int windowStart = windowStart(font, value, cursor, textWidth);
        String visible = font.plainSubstrByWidth(value.substring(windowStart), textWidth);
        int windowEnd = windowStart + visible.length();
        int selectionStart = Math.max(windowStart, selectionStart());
        int selectionEnd = Math.min(windowEnd, selectionEnd());
        if (selectionEnd > selectionStart) {
            int startX = textX + font.width(value.substring(windowStart, selectionStart));
            int endX = textX + font.width(value.substring(windowStart, selectionEnd));
            graphics.fill(startX, lineY - 1, endX, lineY + 9, SccGui.SEARCH_SEL);
            graphics.drawString(font, visible, textX, lineY, SccGui.LIGHT_TEXT, false);
            graphics.drawString(font, value.substring(selectionStart, selectionEnd), startX, lineY,
                    SccGui.SEARCH_SEL_TEXT, false);
        } else {
            graphics.drawString(font, visible, textX, lineY, SccGui.LIGHT_TEXT, false);
        }
        if (isFocused() && System.currentTimeMillis() / 500L % 2L == 0L
                && cursor >= windowStart && cursor <= windowEnd) {
            int caretX = textX + font.width(value.substring(windowStart, cursor));
            graphics.fill(caretX, lineY - 1, caretX + 1, lineY + 9, SccGui.LIGHT_TEXT);
        }
    }

    public void clickAt(Font font, double mouseX, int x, int width, boolean shift) {
        String value = getValue();
        if (value.isEmpty()) return;
        int cursor = Math.max(0, Math.min(getCursorPosition(), value.length()));
        int textWidth = width - 8;
        int windowStart = windowStart(font, value, cursor, textWidth);
        String visible = font.plainSubstrByWidth(value.substring(windowStart), textWidth);
        int relative = (int) Math.round(mouseX - (x + 4));
        if (relative <= 0) {
            moveCursorTo(windowStart, shift);
            return;
        }
        int target = visible.length();
        for (int index = 0; index < visible.length(); index++) {
            int left = font.width(visible.substring(0, index));
            int right = font.width(visible.substring(0, index + 1));
            if (relative < (left + right) / 2) {
                target = index;
                break;
            }
        }
        moveCursorTo(windowStart + target, shift);
    }

    private static int windowStart(Font font, String value, int cursor, int width) {
        if (font.width(value) <= width) return 0;
        int start = 0;
        while (start < cursor && font.width(value.substring(start, cursor)) > width) {
            start++;
        }
        return start;
    }
}
