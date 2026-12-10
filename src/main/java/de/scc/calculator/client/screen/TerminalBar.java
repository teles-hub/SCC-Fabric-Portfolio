package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Pinnable/overflowing terminal button bar, ported from SCC 1.6.5.
 *
 * <p>No platform-specific code was involved; the only dependency is the
 * {@code terminalBar} pin list in {@link SccConfig}, which the Fabric config
 * now carries (null means "use {@link #DEFAULT}").</p>
 */
public final class TerminalBar {
    public static final String MORE = "more";
    public static final String RADIO = "radio";
    public static final List<String> DEFAULT = List.of("sort", "category", "craftable", "available", "jeisync", "jobs");
    private static final int TAB_W = 14;
    private static final int TAB_H = 14;
    private static final int GAP = 1;
    private static final int ROW = 14;
    private static final int FOOT = 12;
    private static final int MIN_W = 120;
    private final List<SccButton> buttons;
    private final Map<SccButton, Entry> entryOf = new IdentityHashMap<>();
    private final Map<SccButton, String> groupOf = new IdentityHashMap<>();
    private final Map<String, SccButton> buttonOf = new HashMap<>();
    private final Set<String> overflow = new HashSet<>();
    private List<Entry> moreMenu = List.of();
    private List<Entry> radioMenu = List.of();
    @Nullable
    private String open;
    private Runnable rebuild = () -> { };
    private Font font;
    private int screenW;
    private int screenH;
    private int menuX;
    private int menuY;
    private int menuW;
    private int menuH;

    public static Entry entry(String id, String glyph, Component title, Runnable action) {
        return new Entry(id, glyph, title, action);
    }

    public static Component onOff(boolean on) {
        return Component.translatable(on ? "scc.settings.on" : "scc.settings.off");
    }

    public TerminalBar(List<SccButton> buttons) {
        this.buttons = buttons;
    }

    private static List<String> pinnedIds() {
        List<String> pinned = SccConfig.get().terminalBar;
        return pinned == null ? DEFAULT : pinned;
    }

    public void layout(List<Entry> entries, Font font, int x, int y, int bottom, int screenWidth,
                       int screenHeight, Runnable rebuild) {
        this.font = font;
        this.screenW = screenWidth;
        this.screenH = screenHeight;
        this.rebuild = rebuild;
        this.buttons.clear();
        this.entryOf.clear();
        this.groupOf.clear();
        this.buttonOf.clear();
        this.overflow.clear();
        LinkedHashMap<String, Entry> byId = new LinkedHashMap<>();

        for (Entry entry : entries) {
            byId.putIfAbsent(entry.id, entry);
        }

        ArrayList<Entry> pinned = new ArrayList<>();

        for (String id : pinnedIds()) {
            Entry entry = byId.get(id);
            if (entry != null && !pinned.contains(entry)) {
                pinned.add(entry);
            }
        }

        ArrayList<Entry> radios = new ArrayList<>();
        ArrayList<Entry> others = new ArrayList<>();

        for (Entry entry : entries) {
            if (!pinned.contains(entry)) {
                (entry.radio ? radios : others).add(entry);
            }
        }

        int step = TAB_H + GAP;
        int groups = 1 + (radios.isEmpty() ? 0 : 1);
        int slots = Math.max(0, (bottom - y + 1) / step);
        if (slots < groups) {
            y = Math.max(2, bottom - groups * step + 1);
            slots = groups;
        }

        int available = slots - groups;
        if (pinned.size() > available) {
            ArrayList<Entry> dropped = new ArrayList<>(pinned.subList(available, pinned.size()));
            pinned = new ArrayList<>(pinned.subList(0, available));

            for (Entry entry : dropped) {
                this.overflow.add(entry.id);
                if (entry.radio && groups == 2) {
                    radios.add(0, entry);
                } else {
                    others.add(0, entry);
                }
            }
        }

        this.moreMenu = others;
        this.radioMenu = radios;
        int cursor = y;

        for (Entry entry : pinned) {
            SccButton button = new SccButton(entry.id, () -> { }).bounds(x, cursor, TAB_W, TAB_H);
            button.tabStyle = true;
            button.glyph(entry.glyph);
            button.selected = entry.selected;
            button.active = entry.active;
            button.alert = entry.alert;
            button.tipLines = this.tip(entry, true);
            this.buttons.add(button);
            this.entryOf.put(button, entry);
            this.buttonOf.put(entry.id, button);
            cursor += step;
        }

        if (!radios.isEmpty()) {
            cursor += this.group(RADIO, RADIO, x, cursor, radios,
                    "scc.gui.terminal.bar.radio", "scc.gui.terminal.bar.radio.tip");
        }

        if (!others.isEmpty()) {
            this.group(MORE, MORE, x, cursor, others,
                    "scc.gui.terminal.bar.more", "scc.gui.terminal.bar.more.tip");
        }

        if (this.open != null && !this.buttonOf.containsKey(this.open)) {
            this.open = null;
        }
    }

    private int group(String id, String glyph, int x, int y, List<Entry> entries,
                      String titleKey, String helpKey) {
        SccButton button = new SccButton(id, () -> { }).bounds(x, y, TAB_W, TAB_H);
        button.tabStyle = true;
        button.glyph(glyph);
        button.selected = id.equals(this.open);

        for (Entry entry : entries) {
            if (entry.alert) {
                button.alert = true;
            }
        }

        if (RADIO.equals(id)) {
            for (Entry entry : entries) {
                if (entry.selected && !"pick".equals(entry.id) && !"pickorder".equals(entry.id)) {
                    button.selected = true;
                }
            }
        }

        ArrayList<Component> tip = new ArrayList<>(3);
        tip.add(Component.translatable(titleKey).withStyle(ChatFormatting.WHITE));
        tip.add(Component.translatable(helpKey).withStyle(ChatFormatting.GRAY));
        button.tipLines = tip;
        this.buttons.add(button);
        this.groupOf.put(button, id);
        this.buttonOf.put(id, button);
        return TAB_H + GAP;
    }

    private List<Component> tip(Entry entry, boolean withTitle) {
        ArrayList<Component> lines = new ArrayList<>(4);
        if (withTitle) {
            lines.add(entry.title.copy().withStyle(ChatFormatting.WHITE));
            if (entry.state != null) {
                lines.add(entry.state.copy().withStyle(entry.selected ? ChatFormatting.GOLD : ChatFormatting.AQUA));
            }
        }

        if (entry.help != null && !entry.help.getString().isEmpty()) {
            lines.add(entry.help.copy().withStyle(ChatFormatting.GRAY));
        }

        boolean unpin = withTitle || this.overflow.contains(entry.id);
        lines.add(Component.translatable(unpin
                ? "scc.gui.terminal.bar.unpinhint"
                : "scc.gui.terminal.bar.pinhint").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    public boolean isOpen() {
        return this.open != null;
    }

    public void close() {
        if (this.open != null) {
            this.open = null;
            this.rebuild.run();
        }
    }

    private List<Entry> menuList() {
        if (MORE.equals(this.open)) {
            return this.moreMenu;
        } else {
            return RADIO.equals(this.open) ? this.radioMenu : List.of();
        }
    }

    private boolean measure() {
        if (this.open != null && this.font != null) {
            SccButton button = this.buttonOf.get(this.open);
            List<Entry> entries = this.menuList();
            if (button != null && !entries.isEmpty()) {
                int width = Math.max(MIN_W, this.font.width(Component.translatable("scc.gui.terminal.bar.pinhint")) + 8);

                for (Entry entry : entries) {
                    int needed = 21 + this.font.width(entry.title) + 6;
                    if (entry.state != null) {
                        needed += 10 + this.font.width(entry.state);
                    }

                    width = Math.max(width, needed);
                }

                width = Math.min(width, Math.max(MIN_W, this.screenW - 4));
                int height = entries.size() * ROW + 4 + FOOT;
                int x = button.x + button.w + 1;
                if (x + width > this.screenW - 2) {
                    x = Math.max(2, this.screenW - 2 - width);
                }

                int y = button.y - 2;
                if (y + height > this.screenH - 2) {
                    y = this.screenH - 2 - height;
                }

                y = Math.max(2, y);
                this.menuX = x;
                this.menuY = y;
                this.menuW = width;
                this.menuH = height;
                return true;
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    private int rowAt(double mouseX, double mouseY) {
        if (!this.measure()) {
            return -1;
        } else if (mouseX < this.menuX || mouseX >= this.menuX + this.menuW) {
            return -1;
        } else {
            int row = (int) Math.floor((mouseY - this.menuY - 2.0) / ROW);
            return mouseY >= this.menuY + 2 && row >= 0 && row < this.menuList().size() ? row : -1;
        }
    }

    private boolean overMenu(double mouseX, double mouseY) {
        return this.measure() && mouseX >= this.menuX && mouseX < this.menuX + this.menuW
                && mouseY >= this.menuY && mouseY < this.menuY + this.menuH;
    }

    public void renderMenu(GuiGraphics graphics, int mouseX, int mouseY) {
        if (this.measure()) {
            List<Entry> entries = this.menuList();
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 420.0F);
            SccGui.panel(graphics, this.menuX, this.menuY, this.menuW, this.menuH, SccGui.PANEL);
            int hovered = this.rowAt(mouseX, mouseY);

            for (int index = 0; index < entries.size(); index++) {
                Entry entry = entries.get(index);
                int rowY = this.menuY + 2 + index * ROW;
                if (index == hovered && entry.active) {
                    graphics.fill(this.menuX + 1, rowY, this.menuX + this.menuW - 1, rowY + ROW,
                            SccGui.ROW_HOVER);
                }

                if (entry.selected) {
                    graphics.fill(this.menuX + 1, rowY, this.menuX + this.menuW - 1, rowY + ROW,
                            SccGui.ROW_SELECTED);
                    graphics.fill(this.menuX + 1, rowY + 2, this.menuX + 3, rowY + ROW - 2,
                            SccGui.ACCENT);
                }

                int color = !entry.active ? SccGui.MUTED
                        : (entry.alert ? SccGui.BAD : (entry.selected ? SccGui.ACCENT : SccGui.TEXT));
                SccGui.glyph(graphics, entry.glyph, this.menuX + 4, rowY, TAB_W, TAB_H, color);
                int stateWidth = entry.state == null ? 0 : this.font.width(entry.state);
                int textX = this.menuX + 4 + TAB_W + 3;
                int textWidth = this.menuW - (textX - this.menuX) - 6 - (stateWidth > 0 ? stateWidth + 10 : 0);
                String title = this.font.plainSubstrByWidth(entry.title.getString(), Math.max(10, textWidth));
                graphics.drawString(this.font, title, textX, rowY + 3,
                        entry.active ? SccGui.TEXT : SccGui.MUTED, false);
                if (entry.state != null) {
                    graphics.drawString(this.font, entry.state, this.menuX + this.menuW - 5 - stateWidth,
                            rowY + 3, entry.selected ? SccGui.ACCENT : SccGui.MUTED, false);
                }

                if (this.overflow.contains(entry.id)) {
                    graphics.fill(this.menuX + 2, rowY + 6, this.menuX + 4, rowY + 8, SccGui.ACCENT);
                }
            }

            int footerY = this.menuY + 2 + entries.size() * ROW + 1;
            graphics.fill(this.menuX + 3, footerY, this.menuX + this.menuW - 3, footerY + 1, SccGui.BORDER);
            String hint = this.font.plainSubstrByWidth(
                    Component.translatable("scc.gui.terminal.bar.pinhint").getString(), this.menuW - 8);
            graphics.drawString(this.font, hint, this.menuX + 4, footerY + 2, SccGui.MUTED, false);
            if (hovered >= 0) {
                SccGui.tooltip(graphics, this.font, this.tip(entries.get(hovered), false), mouseX, mouseY);
            }

            graphics.pose().popPose();
        }
    }

    @Nullable
    private SccButton buttonAt(double mouseX, double mouseY) {
        for (SccButton button : this.buttons) {
            if (button.isOver(mouseX, mouseY)) {
                return button;
            }
        }

        return null;
    }

    public boolean isOver(double mouseX, double mouseY) {
        return this.buttonAt(mouseX, mouseY) != null || this.open != null && this.overMenu(mouseX, mouseY);
    }

    public boolean tooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (this.open != null) {
            return false;
        }

        SccButton button = this.buttonAt(mouseX, mouseY);
        if (button != null && button.tipLines != null) {
            SccGui.tooltip(graphics, this.font, button.tipLines, mouseX, mouseY);
            return true;
        } else {
            return false;
        }
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.open != null) {
            if (this.overMenu(mouseX, mouseY)) {
                int row = this.rowAt(mouseX, mouseY);
                if (row < 0) {
                    return true;
                }

                Entry entry = this.menuList().get(row);
                if (button == 1) {
                    this.togglePin(entry);
                } else if (button == 0 && entry.active) {
                    SccButton.clickSound();
                    if (!entry.keepOpen) {
                        this.open = null;
                    }

                    entry.action.run();
                    this.rebuild.run();
                }

                return true;
            } else {
                SccButton clicked = this.buttonAt(mouseX, mouseY);
                String previous = this.open;
                this.open = null;
                String group = clicked == null ? null : this.groupOf.get(clicked);
                if (group != null && !group.equals(previous) && button == 0) {
                    SccButton.clickSound();
                    this.open = group;
                }

                this.rebuild.run();
                return true;
            }
        } else {
            SccButton clicked = this.buttonAt(mouseX, mouseY);
            if (clicked == null) {
                return false;
            }

            String group = this.groupOf.get(clicked);
            if (group != null) {
                if (button == 0) {
                    SccButton.clickSound();
                    this.open = group;
                    this.rebuild.run();
                }

                return true;
            } else {
                Entry entry = this.entryOf.get(clicked);
                if (entry == null) {
                    return true;
                }

                if (button == 1) {
                    this.togglePin(entry);
                } else if (button == 0 && entry.active) {
                    SccButton.clickSound();
                    entry.action.run();
                }

                return true;
            }
        }
    }

    private void togglePin(Entry entry) {
        ArrayList<String> pinned = new ArrayList<>(pinnedIds());
        if (!pinned.remove(entry.id)) {
            pinned.add(entry.id);
        }

        SccConfig.get().terminalBar = pinned;
        SccConfig.save();
        SccButton.clickSound();
        this.rebuild.run();
    }

    @Nullable
    public Rect2i menuArea() {
        return !this.measure() ? null : new Rect2i(this.menuX, this.menuY, this.menuW, this.menuH);
    }

    @Nullable
    public int[] devCenter(String id) {
        SccButton button = this.buttonOf.get(id);
        if (button != null) {
            return new int[]{button.x + button.w / 2, button.y + button.h / 2};
        }

        if (!this.measure()) {
            return null;
        }

        List<Entry> entries = this.menuList();

        for (int index = 0; index < entries.size(); index++) {
            if (entries.get(index).id.equals(id)) {
                return new int[]{this.menuX + this.menuW / 2, this.menuY + 2 + index * ROW + 7};
            }
        }

        return null;
    }

    public String devState() {
        StringBuilder text = new StringBuilder("bar=[");

        for (SccButton button : this.buttons) {
            String id = this.groupOf.containsKey(button) ? this.groupOf.get(button)
                    : (this.entryOf.get(button) == null ? "?" : this.entryOf.get(button).id);
            Entry entry = this.entryOf.get(button);
            text.append(id)
                    .append('@')
                    .append(button.x)
                    .append(',')
                    .append(button.y)
                    .append(button.selected ? "*" : "")
                    .append(button.alert ? "!" : "")
                    .append(entry != null && entry.state != null ? "(" + entry.state.getString() + ")" : "")
                    .append(' ');
        }

        text.append("] open=").append(this.open).append(" menu=[");

        for (Entry entry : this.menuList()) {
            text.append(entry.id)
                    .append(entry.selected ? "*" : "")
                    .append(entry.active ? "" : "-")
                    .append(entry.state != null ? "(" + entry.state.getString() + ")" : "")
                    .append(' ');
        }

        text.append("] overflow=").append(this.overflow);
        return text.toString();
    }

    public static final class Entry {
        final String id;
        final String glyph;
        final Component title;
        final Runnable action;
        @Nullable
        Component state;
        @Nullable
        Component help;
        boolean selected;
        boolean active = true;
        boolean alert;
        boolean keepOpen;
        boolean radio;

        Entry(String id, String glyph, Component title, Runnable action) {
            this.id = id;
            this.glyph = glyph;
            this.title = title;
            this.action = action;
        }

        public Entry state(@Nullable Component state) {
            this.state = state;
            return this;
        }

        public Entry help(@Nullable Component help) {
            this.help = help;
            return this;
        }

        public Entry selected(boolean selected) {
            this.selected = selected;
            return this;
        }

        public Entry active(boolean active) {
            this.active = active;
            return this;
        }

        public Entry alert(boolean alert) {
            this.alert = alert;
            return this;
        }

        public Entry keepOpen() {
            this.keepOpen = true;
            return this;
        }

        public Entry radio() {
            this.radio = true;
            return this;
        }
    }
}
