package de.scc.calculator.client.screen;

import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.CalculatorMonitorMenu;
import de.scc.calculator.network.payload.ReportRequestPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Calculator monitor screen, ported from SCC 1.6.5.
 *
 * <p>The original read the monitor BlockEntity directly on the client. In the
 * Fabric port the monitor may be a hosted Cable Bus part whose client
 * BlockEntity is only a shell, so every value comes from
 * {@link CalculatorMonitorMenu} data slots instead.</p>
 */
public final class CalculatorMonitorScreen extends AbstractContainerScreen<CalculatorMonitorMenu> {
    private static final int LIST_Y = 30;
    private static final int ROW_H = 18;
    private static final int ROWS = 9;
    private static final int NOTICE_H = 14;
    private static final int NOTICE_MAX = 3;

    private final List<Notice> notices = new ArrayList<>();
    private final List<Notice> shownNotices = new ArrayList<>();
    private final List<Entry> entries = new ArrayList<>();
    @Nullable private SccButton reportButton;
    private String parsed = "\u0000";
    private int scroll;
    private long noticeRevision;
    private long shownRevision = -1L;

    public CalculatorMonitorScreen(CalculatorMonitorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 230;
        imageHeight = 250;
        titleLabelX = 8;
        titleLabelY = 4;
    }

    @Override
    protected void init() {
        super.init();
        reportButton = new SccButton(
                Component.translatable("scc.gui.monitor.report").getString(), this::askReport)
                .bounds(leftPos + imageWidth - 116, topPos + 2, 96, 12)
                .icon("chart")
                .tooltip(Component.translatable("scc.gui.monitor.report.tip").getString());
    }

    private void askReport() {
        if (minecraft == null || minecraft.player == null || minecraft.gameMode == null) return;
        PlatformNetworkClient.sendToServer(new ReportRequestPayload(menu.pos()));
    }

    /** Re-parses the server snapshot; the client never touches the BlockEntity. */
    private void refresh() {
        String report = menu.hasMonitor() ? menu.report() : "";
        if (report.equals(parsed)) return;
        parsed = report;
        noticeRevision++;
        entries.clear();
        notices.clear();
        for (String line : report.split("\n")) {
            if (line.isBlank()) continue;
            String[] fields = line.split("\\|", -1);
            if (fields.length >= 4 && "!void".equals(fields[0])) {
                notices.add(new Notice("void", fields[1], parseInt(fields[2]), fields[3]));
            } else if (fields.length >= 8) {
                ResourceLocation block = ResourceLocation.tryParse(fields[0]);
                if (block == null) continue;
                entries.add(new Entry(block, fields[1], fields[2], parseInt(fields[3]),
                        parseInt(fields[4]), parseInt(fields[5]), fields[6], fields[7],
                        nameOf(block, fields[6]), iconOf(block)));
            }
        }
        entries.sort((left, right) -> Integer.compare(right.load(), left.load()));
        scroll = Math.max(0, Math.min(scroll, Math.max(0, entries.size() - ROWS)));
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception ignored) {
            return 0;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        renderBg(graphics, partialTick, mouseX, mouseY);
        graphics.pose().pushPose();
        graphics.pose().translate(leftPos, topPos, 0);
        renderLabels(graphics, mouseX, mouseY);
        graphics.pose().popPose();

        refresh();
        if (reportButton != null) reportButton.render(graphics, font, mouseX, mouseY);

        if (entries.isEmpty()) {
            graphics.drawString(font, Component.translatable("scc.gui.monitor.empty").getString(),
                    leftPos + 8, topPos + LIST_Y, SccGui.MUTED, false);
            renderNotices(graphics, mouseX, mouseY);
        } else {
            int busy = 0;
            for (Entry entry : entries) {
                if ("busy".equals(entry.status())) busy++;
            }
            statusDot(graphics, leftPos + 8, topPos + 19,
                    (busy > 0 ? SccGui.GOOD : SccGui.MUTED) & 0xFFFFFF, busy > 0);
            graphics.drawString(font, Component.translatable("scc.gui.monitor.summary",
                    entries.size(), busy).getString(), leftPos + 18, topPos + 18, SccGui.MUTED, false);

            for (int row = 0; row < ROWS; row++) {
                int index = scroll + row;
                if (index >= entries.size()) break;
                renderRow(graphics, entries.get(index), topPos + LIST_Y + row * ROW_H, row);
            }
            if (entries.size() > ROWS) {
                SccGui.verticalScrollbar(graphics, leftPos + imageWidth - 8, topPos + LIST_Y,
                        162, entries.size(), 1, ROWS, scroll);
            }
            renderRowTooltip(graphics, mouseX, mouseY);
            renderNotices(graphics, mouseX, mouseY);
        }

        if (reportButton != null && reportButton.tooltip != null
                && reportButton.isOver(mouseX, mouseY)) {
            SccGui.tooltip(graphics, font, reportButton.tooltip, mouseX, mouseY);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, leftPos, topPos, imageWidth, imageHeight, SccGui.BG);
        SccGui.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccGui.inset(graphics, leftPos + 5, topPos + LIST_Y - 2, imageWidth - 10, 165);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // Original: ACCENT title, clipped to the panel width.
        SccGui.clipped(graphics, font, title.getString(), titleLabelX, titleLabelY,
                imageWidth - 16, SccGui.ACCENT);
    }

    private void renderNotices(GuiGraphics graphics, int mouseX, int mouseY) {
        List<Notice> list = allNotices();
        int y = topPos + LIST_Y + 162 + 6;
        section(graphics, leftPos + 6, y - 7, leftPos + imageWidth - 10);
        if (list.isEmpty()) {
            graphics.drawString(font, Component.translatable("scc.gui.monitor.clean").getString(),
                    leftPos + 10, y + 3, SccGui.MUTED, false);
            return;
        }
        for (int index = 0; index < Math.min(NOTICE_MAX, list.size()); index++) {
            Notice notice = list.get(index);
            int noticeY = y + index * NOTICE_H;
            boolean over = mouseX >= leftPos + 6 && mouseX < leftPos + imageWidth - 10
                    && mouseY >= noticeY && mouseY < noticeY + NOTICE_H;
            if (over) {
                graphics.fill(leftPos + 6, noticeY, leftPos + imageWidth - 10,
                        noticeY + NOTICE_H, SccGui.ROW_HOVER);
            }
            statusDot(graphics, leftPos + 6, noticeY + 3,
                    ("void".equals(notice.kind()) ? SccGui.BAD : SccGui.WARN) & 0xFFFFFF, false);
            String text = "void".equals(notice.kind())
                    ? Component.translatable("scc.gui.monitor.voiding",
                            notice.subject(), notice.count()).getString()
                    : Component.translatable("scc.gui.monitor.nochemical",
                            notice.count()).getString();
            graphics.drawString(font, font.plainSubstrByWidth(text, imageWidth - 24),
                    leftPos + 14, noticeY + 3, SccGui.TEXT, false);
        }
    }

    private List<Notice> allNotices() {
        if (shownRevision != noticeRevision) {
            shownRevision = noticeRevision;
            shownNotices.clear();
            shownNotices.addAll(notices);
            // The original appended a "chem" notice from
            // ViewerRecipeSource.unresolvedCount(). The port's ViewerRecipeSource
            // only exposes the analysis deadline, so that notice is omitted.
        }
        return shownNotices;
    }

    private void renderRow(GuiGraphics graphics, Entry entry, int y, int row) {
        if (row % 2 == 1) {
            graphics.fill(leftPos + 6, y, leftPos + imageWidth - 10, y + ROW_H - 1, SccGui.ROW_ALT);
        }
        statusDot(graphics, leftPos + 7, y + 6, colorOf(entry.status()) & 0xFFFFFF,
                "busy".equals(entry.status()));
        ItemStack icon = entry.icon();
        if (!icon.isEmpty()) graphics.renderItem(icon, leftPos + 14, y);

        int nameColor = "cold".equals(entry.status()) ? SccGui.MUTED : SccGui.TEXT;
        int barX = leftPos + 152;
        int barWidth = 36;
        String percent = entry.load() + "%";
        int percentX = leftPos + imageWidth - 14 - font.width(percent);
        int nameWidth = Math.max(20, barX - (leftPos + 32) - 4);
        SccGui.fitted(graphics, font, entry.name(), leftPos + 32, y + 5, nameWidth, nameColor);
        glassBar(graphics, barX, y + 4, barWidth, 9,
                Math.max(0, Math.min(100, entry.load())) / 100.0F, loadColor(entry.load()) & 0xFFFFFF);
        graphics.drawString(font, percent, percentX, y + 5, SccGui.MUTED, false);
    }

    private static String nameOf(ResourceLocation blockId, String machine) {
        String name = BuiltInRegistries.BLOCK.containsKey(blockId)
                ? BuiltInRegistries.BLOCK.get(blockId).getName().getString()
                : blockId.toString();
        if (machine != null && !machine.isEmpty() && !"-".equals(machine)) {
            ResourceLocation machineId = ResourceLocation.tryParse(machine);
            if (machineId != null && BuiltInRegistries.BLOCK.containsKey(machineId)
                    && BuiltInRegistries.BLOCK.get(machineId) != Blocks.AIR) {
                return BuiltInRegistries.BLOCK.get(machineId).getName().getString();
            }
        }
        return name;
    }

    private static ItemStack iconOf(ResourceLocation blockId) {
        return BuiltInRegistries.BLOCK.containsKey(blockId)
                ? new ItemStack((ItemLike) BuiltInRegistries.BLOCK.get(blockId)) : ItemStack.EMPTY;
    }

    private static int colorOf(String status) {
        return switch (status) {
            case "busy" -> SccGui.GOOD;
            case "nomachine" -> SccGui.BAD;
            case "cold" -> SccGui.BORDER;
            default -> SccGui.WARN;
        };
    }

    private static int loadColor(int load) {
        if (load >= 80) return SccGui.BAD;
        return load >= 40 ? SccGui.WARN : SccGui.GOOD;
    }

    private void renderRowTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        int row = rowAt(mouseX, mouseY);
        if (row < 0 || row >= entries.size()) return;
        Entry entry = entries.get(row);
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(entry.name()));
        lines.add(Component.translatable("scc.gui.monitor.status." + entry.status())
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("scc.gui.monitor.load", entry.load())
                .withStyle(ChatFormatting.GRAY));
        if (entry.capacity() > 0) {
            lines.add(Component.translatable("scc.gui.monitor.slots",
                    entry.busySlots(), entry.capacity()).withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.translatable("scc.gui.monitor.tier",
                Component.translatable("scc.tier." + entry.tier())).withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Component.translatable("scc.gui.monitor.where", entry.where())
                .withStyle(ChatFormatting.DARK_GRAY));
        SccGui.tooltip(graphics, font, lines, mouseX, mouseY);
    }

    private int rowAt(double mouseX, double mouseY) {
        if (mouseX < leftPos + 6 || mouseX >= leftPos + imageWidth - 10) return -1;
        int offset = (int) (mouseY - (topPos + LIST_Y));
        return offset >= 0 && offset < 162 ? scroll + offset / ROW_H : -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (reportButton != null && reportButton.click(mouseX, mouseY)) return true;
        List<Notice> list = allNotices();
        int y = topPos + LIST_Y + 162 + 6;
        for (int index = 0; index < Math.min(NOTICE_MAX, list.size()); index++) {
            int noticeY = y + index * NOTICE_H;
            if (mouseY >= noticeY && mouseY < noticeY + NOTICE_H
                    && mouseX >= leftPos + 6 && mouseX < leftPos + imageWidth - 10) {
                explain(list.get(index));
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void explain(Notice notice) {
        // The original opened a report window for the "chem" notice. The port has
        // no viewer recipe source yet, so the closest action is the full report.
        if ("chem".equals(notice.kind())) askReport();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, entries.size() - ROWS);
        if (max <= 0) return true;
        scroll -= (int) Math.signum(scrollY);
        scroll = Math.max(0, Math.min(scroll, max));
        return true;
    }

    // ---- drawing helpers mirroring the original StarFx primitives -----------

    private static void statusDot(GuiGraphics graphics, int x, int y, int color, boolean pulsing) {
        int alpha = pulsing
                ? (int) (160 + 95 * (0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 250.0)))
                : 255;
        int tinted = (alpha << 24) | (color & 0xFFFFFF);
        graphics.fill(x, y + 1, x + 5, y + 4, tinted);
        graphics.fill(x + 1, y, x + 4, y + 5, tinted);
    }

    private static void glassBar(GuiGraphics graphics, int x, int y, int width, int height,
                                 float fraction, int color) {
        graphics.fill(x, y, x + width, y + height, SccGui.BAR_BG);
        int filled = Math.round(width * Math.max(0.0F, Math.min(1.0F, fraction)));
        if (filled <= 0) return;
        graphics.fill(x + 1, y + 1, x + filled, y + height - 1, color);
        graphics.fill(x + 1, y + 1, x + filled, y + 2, lighten(color));
        if (filled > 4) {
            // Animated sheen; StarFx is not ported, so this is the degraded approximation.
            float phase = (Util.getMillis() % 1800L) / 1800.0F;
            int glint = Math.max(2, Math.min(6, filled / 4));
            int glintX = x + 1 + Math.round((filled + glint) * phase) - glint;
            int from = Math.max(x + 1, glintX);
            int to = Math.min(x + filled, glintX + glint);
            if (to > from) graphics.fill(from, y + 1, to, y + height - 1, lighten(color));
        }
    }

    private static void section(GuiGraphics graphics, int x, int y, int right) {
        // Original frameRgb() is tier-coloured; the monitor BE carries no tier,
        // so the accent colour is the safe degradation.
        graphics.fill(x, y, right, y + 1, SccGui.ACCENT);
    }

    private static int lighten(int color) {
        int result = color & 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            int channel = (color >> shift) & 0xFF;
            result |= Math.min(255, Math.round(channel + (255 - channel) * 0.35F)) << shift;
        }
        return result;
    }

    private record Entry(ResourceLocation block, String tier, String status, int load,
                         int busySlots, int capacity, String machine, String where,
                         String name, ItemStack icon) { }

    private record Notice(String kind, String subject, int count, String where) { }
}
