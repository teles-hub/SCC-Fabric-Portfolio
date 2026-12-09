package de.scc.calculator.client.screen;

import de.scc.calculator.network.NetworkUpgrade;
import de.scc.calculator.network.SccTier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Group order/toggle panel for a network upgrade, adapted from the original
 * {@code UpgradePriorityPanel}. It allocates an unlimited budget so the player
 * can see what each order would upgrade before starting.
 */
final class UpgradePriorityPanel {
    static final int WIDTH = 210;
    private static final int ROW_H = 22;
    private static final int FOOT = 34;

    interface Host {
        List<NetworkUpgrade.Group> order();
        Set<NetworkUpgrade.Group> off();
        Map<NetworkUpgrade.Group, int[]> counts();
        SccTier target();
        int blocks();
        long[] budget();
        void changed();
        void closePriority();
    }

    private final Host host;
    private int x;
    private int y;
    private int height;
    private int visible;
    private int scroll;
    private List<Hit> hits = List.of();

    UpgradePriorityPanel(Host host) {
        this.host = host;
    }

    private List<NetworkUpgrade.Group> present() {
        List<NetworkUpgrade.Group> result = new ArrayList<>();
        for (NetworkUpgrade.Group group : host.order()) {
            if (host.counts().containsKey(group)) result.add(group);
        }
        return result;
    }

    private List<NetworkUpgrade.Group> activeOrder() {
        List<NetworkUpgrade.Group> result = new ArrayList<>();
        for (NetworkUpgrade.Group group : present()) {
            if (!host.off().contains(group)) result.add(group);
        }
        return result;
    }

    private long[] budget() {
        return host.budget();
    }

    private Map<NetworkUpgrade.Group, int[]> allotment() {
        return NetworkUpgrade.allot(host.counts(), activeOrder(), host.target(), budget());
    }

    private int allottedOf(NetworkUpgrade.Group group) {
        int[] row = allotment().get(group);
        return row == null ? 0 : total(row);
    }

    private int chosen() {
        return NetworkUpgrade.total(allotment());
    }

    void layout(int panelWidth, int panelHeight, int x, int y, int width, int height) {
        int rows = Math.max(1, present().size());
        int available = Math.max(ROW_H, height - FOOT - 40);
        visible = Math.max(1, Math.min(rows, available / ROW_H));
        this.height = 40 + visible * ROW_H + FOOT;
        this.x = x;
        this.y = Math.max(4, y + (height - this.height) / 2);
        scroll = Math.max(0, Math.min(scroll, rows - visible));
    }

    boolean contains(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + WIDTH && mouseY >= y && mouseY < y + height;
    }

    void render(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        List<Hit> newHits = new ArrayList<>();
        SccGui.panel(graphics, x, y, WIDTH, height, SccGui.BG);
        SccGui.header(graphics, x + 1, y + 1, WIDTH - 2, 14);
        SccGui.clipped(graphics, font, Component.translatable("scc.gui.upgrade.priority.title").getString(),
                x + 6, y + 4, WIDTH - 12, SccGui.ACCENT);
        SccGui.clipped(graphics, font,
                Component.translatable("scc.gui.upgrade.priority.intro",
                        NetworkUpgrade.max(host.counts(), host.target(), budget()),
                        host.blocks()).getString(),
                x + 8, y + 19, WIDTH - 16, SccGui.MUTED);
        SccGui.hLine(graphics, x + 8, y + 31, WIDTH - 16, SccGui.BORDER);

        List<NetworkUpgrade.Group> groups = present();
        for (int index = 0; index < visible && index + scroll < groups.size(); index++) {
            NetworkUpgrade.Group group = groups.get(index + scroll);
            int rowY = y + 36 + index * ROW_H;
            boolean off = host.off().contains(group);
            boolean hovered = over(mouseX, mouseY, x + 4, rowY, WIDTH - 8, ROW_H);
            if (hovered) graphics.fill(x + 4, rowY, x + WIDTH - 4, rowY + ROW_H, SccGui.ROW_HOVER);
            SccGui.inset(graphics, x + 7, rowY + 6, 10, 10);
            if (!off) SccGui.glyph(graphics, "check", x + 8, rowY + 7, 8, 8, SccGui.GOOD);
            newHits.add(new Hit(x + 4, rowY, WIDTH - 8, ROW_H, group, 0));
            SccGui.clipped(graphics, font, (index + scroll + 1) + ". "
                            + Component.translatable("scc.gui.upgrade.group." + group.id()).getString(),
                    x + 23, rowY + 3, WIDTH - 80, off ? SccGui.MUTED : SccGui.TEXT);
            int count = total(host.counts().get(group));
            int will = off ? 0 : allottedOf(group);
            SccGui.clipped(graphics, font,
                    Component.translatable(off ? "scc.gui.upgrade.priority.row.off"
                                    : "scc.gui.upgrade.priority.row.will", will, count).getString(),
                    x + 23, rowY + 12, WIDTH - 80,
                    off ? SccGui.MUTED : will >= count ? SccGui.GOOD : will > 0 ? SccGui.WARN : SccGui.BAD);
            int arrowX = x + WIDTH - 32;
            triangle(graphics, arrowX, rowY + 5, true,
                    over(mouseX, mouseY, arrowX - 1, rowY, 9, ROW_H) ? SccGui.ACCENT : SccGui.GLYPH);
            triangle(graphics, arrowX + 10, rowY + 5, false,
                    over(mouseX, mouseY, arrowX + 9, rowY, 9, ROW_H) ? SccGui.ACCENT : SccGui.GLYPH);
            newHits.add(new Hit(arrowX - 1, rowY, 10, ROW_H, group, -1));
            newHits.add(new Hit(arrowX + 9, rowY, 10, ROW_H, group, 1));
        }
        hits = newHits;
        if (groups.size() > visible) {
            SccGui.verticalScrollbar(graphics, x + WIDTH - 6, y + 36, visible * ROW_H,
                    groups.size(), 1, visible, scroll);
        }

        int footY = y + height - 22;
        SccGui.hLine(graphics, x + 8, footY - 8, WIDTH - 16, SccGui.BORDER);
        SccGui.clipped(graphics, font,
                Component.translatable("scc.gui.upgrade.priority.total", chosen(), host.blocks()).getString(),
                x + 8, footY - 5, WIDTH - 16,
                chosen() >= host.blocks() ? SccGui.GOOD : chosen() > 0 ? SccGui.WARN : SccGui.BAD);
        button(graphics, font, x + 8, footY, 70, Component.translatable("scc.gui.upgrade.priority.reset").getString(),
                over(mouseX, mouseY, x + 8, footY, 70, 16));
        button(graphics, font, x + WIDTH - 68, footY, 60,
                Component.translatable("scc.gui.upgrade.priority.done").getString(),
                over(mouseX, mouseY, x + WIDTH - 68, footY, 60, 16));
    }

    private static void button(GuiGraphics graphics, Font font, int x, int y, int width,
                               String label, boolean hovered) {
        SccUiTheme.button(graphics, x, y, width, 16, hovered);
        graphics.drawString(font, label, x + 4, y + 4, SccUiTheme.TEXT, false);
    }

    boolean mouseClicked(double mouseX, double mouseY) {
        if (!contains(mouseX, mouseY)) return false;
        int footY = y + height - 22;
        if (over(mouseX, mouseY, x + 8, footY, 70, 16)) {
            host.order().clear();
            host.order().addAll(NetworkUpgrade.Group.defaults());
            host.off().clear();
            host.changed();
            return true;
        }
        if (over(mouseX, mouseY, x + WIDTH - 68, footY, 60, 16)) {
            host.closePriority();
            return true;
        }
        for (Hit hit : hits) {
            if (!over(mouseX, mouseY, hit.x(), hit.y(), hit.w(), hit.h())) continue;
            if (hit.action() == 0) {
                if (!host.off().remove(hit.group())) host.off().add(hit.group());
            } else {
                move(hit.group(), hit.action());
            }
            host.changed();
            return true;
        }
        return true;
    }

    boolean mouseScrolled(double delta) {
        int rows = present().size();
        scroll = Math.max(0, Math.min(rows - visible, scroll - (int) Math.signum(delta)));
        return true;
    }

    private void move(NetworkUpgrade.Group group, int direction) {
        List<NetworkUpgrade.Group> shown = present();
        int index = shown.indexOf(group);
        int target = index + direction;
        if (index < 0 || target < 0 || target >= shown.size()) return;
        List<NetworkUpgrade.Group> order = host.order();
        int first = order.indexOf(group);
        int second = order.indexOf(shown.get(target));
        if (first < 0 || second < 0) return;
        order.set(first, shown.get(target));
        order.set(second, group);
    }

    private static int total(int[] row) {
        if (row == null) return 0;
        int result = 0;
        for (int value : row) result += value;
        return result;
    }

    private static void triangle(GuiGraphics graphics, int x, int y, boolean up, int color) {
        for (int row = 0; row < 4; row++) {
            int rowY = up ? y + 1 + row : y + 4 - row;
            graphics.fill(x + 3 - row, rowY, x + 4 + row, rowY + 1, color);
        }
    }

    private static boolean over(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    private record Hit(int x, int y, int w, int h, NetworkUpgrade.Group group, int action) { }
}
