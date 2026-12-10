package de.scc.calculator.client.screen;

import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.CalculatorMonitorMenu;
import de.scc.calculator.network.payload.ReportRequestPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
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
 * <p>Layout, widgets, states, tooltips and interactions follow the original.
 * Only the following points were adapted to the Fabric port:</p>
 * <ul>
 *   <li>The original resolved the monitor BlockEntity directly on the client
 *       through {@code SccParts.at(level, pos, side)} and read
 *       {@code report()} from it. In the Fabric port a monitor can be a hosted
 *       Cable Bus part whose client BlockEntity is only a shell, so the report
 *       snapshot is read from {@link CalculatorMonitorMenu} data slots
 *       ({@code hasMonitor()}/{@code report()}).</li>
 *   <li>NeoForge's {@code PacketDistributor.sendToServer} is replaced with
 *       {@link PlatformNetworkClient#sendToServer}.</li>
 *   <li>The "chemicals without an item source" notice, and the click action
 *       that listed them in {@code NetworkReportScreen}, are omitted: this
 *       port's {@code ViewerRecipeSource} exposes no unresolved-chemical
 *       tracking and {@code NetworkReportScreen} is not part of the port. The
 *       click action now asks the server for the network report, which is the
 *       available equivalent.</li>
 * </ul>
 */
public class CalculatorMonitorScreen extends SccContainerScreen<CalculatorMonitorMenu> {
    private static final int LIST_Y = 30;
    private static final int ROW_H = 18;
    private static final int ROWS = 9;
    private static final int NOTICE_H = 14;
    private static final int NOTICE_MAX = 3;

    private final List<Notice> notices = new ArrayList<>();
    private long noticeRevision;
    private final List<Entry> entries = new ArrayList<>();
    @Nullable private SccButton reportButton;
    private String parsed = "\u0000";
    private int scroll;
    private final List<Notice> shownNotices = new ArrayList<>();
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
        reportButton = new SccButton(Component.translatable("scc.gui.monitor.report").getString(), this::askReport)
                .bounds(leftPos + imageWidth - 116, topPos + 2, 96, 12)
                .icon("chart")
                .tooltip(Component.translatable("scc.gui.monitor.report.tip").getString());
    }

    private void askReport() {
        PlatformNetworkClient.sendToServer(new ReportRequestPayload(menu.pos()));
    }

    /** Re-parses the report snapshot published by {@link CalculatorMonitorMenu}. */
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
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, leftPos, topPos, imageWidth, imageHeight, SccGui.BG);
        SccGui.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccGui.inset(graphics, leftPos + 5, topPos + LIST_Y - 2, imageWidth - 10, 165);
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        refresh();
        if (reportButton != null) {
            reportButton.render(graphics, font, mouseX, mouseY);
            if (reportButton.tooltip != null && reportButton.isOver(mouseX, mouseY)) {
                SccGui.tooltip(graphics, font, reportButton.tooltip, mouseX, mouseY);
            }
        }

        if (entries.isEmpty()) {
            graphics.drawString(font, Component.translatable("scc.gui.monitor.empty").getString(),
                    leftPos + 8, topPos + LIST_Y, SccGui.MUTED, false);
            renderNotices(graphics, mouseX, mouseY);
        } else {
            int busy = 0;
            for (Entry entry : entries) {
                if ("busy".equals(entry.status())) busy++;
            }

            StarFx.statusDot(graphics, leftPos + 8, topPos + 19,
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
    }

    private void renderNotices(GuiGraphics graphics, int mouseX, int mouseY) {
        List<Notice> list = allNotices();
        int y = topPos + LIST_Y + 162 + 6;
        StarFx.section(graphics, font, "", leftPos + 6, y - 7, leftPos + imageWidth - 10, frameRgb());
        if (list.isEmpty()) {
            graphics.drawString(font, Component.translatable("scc.gui.monitor.clean").getString(),
                    leftPos + 10, y + 3, SccGui.MUTED, false);
        } else {
            for (int index = 0; index < Math.min(NOTICE_MAX, list.size()); index++) {
                Notice notice = list.get(index);
                int noticeY = y + index * NOTICE_H;
                boolean over = mouseX >= leftPos + 6 && mouseX < leftPos + imageWidth - 10
                        && mouseY >= noticeY && mouseY < noticeY + NOTICE_H;
                if (over) {
                    graphics.fill(leftPos + 6, noticeY, leftPos + imageWidth - 10,
                            noticeY + NOTICE_H, SccGui.ROW_HOVER);
                }

                StarFx.statusDot(graphics, leftPos + 6, noticeY + 3,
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
    }

    private List<Notice> allNotices() {
        if (shownRevision != noticeRevision) {
            shownRevision = noticeRevision;
            shownNotices.clear();
            shownNotices.addAll(notices);
        }
        return shownNotices;
    }

    private void renderRow(GuiGraphics graphics, Entry entry, int y, int row) {
        if (row % 2 == 1) {
            graphics.fill(leftPos + 6, y, leftPos + imageWidth - 10, y + ROW_H - 1, SccGui.ROW_ALT);
        }

        StarFx.statusDot(graphics, leftPos + 7, y + 6, colorOf(entry.status()) & 0xFFFFFF,
                "busy".equals(entry.status()));
        ItemStack icon = entry.icon();
        if (!icon.isEmpty()) graphics.renderItem(icon, leftPos + 14, y);

        int nameColor = "cold".equals(entry.status()) ? SccGui.MUTED : SccGui.TEXT;
        String name = entry.name();
        int barX = leftPos + 152;
        int barWidth = 36;
        String percent = entry.load() + "%";
        int percentX = leftPos + imageWidth - 14 - font.width(percent);
        int nameWidth = Math.max(20, barX - (leftPos + 32) - 4);
        SccGui.fitted(graphics, font, name, leftPos + 32, y + 5, nameWidth, nameColor);
        StarFx.glassBar(graphics, barX, y + 4, barWidth, 9,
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
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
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

        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    private void explain(Notice notice) {
        // The original listed unresolved chemical names and opened
        // NetworkReportScreen. Neither is available in this port, so the
        // closest equivalent is the server-built network report.
        if ("chem".equals(notice.kind()) && minecraft != null) askReport();
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, entries.size() - ROWS);
        if (max <= 0) return true;

        scroll -= (int) Math.signum(scrollY);
        scroll = Math.max(0, Math.min(scroll, max));
        return true;
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        drawTitle(graphics);
    }

    private record Entry(ResourceLocation block, String tier, String status, int load,
                         int busySlots, int capacity, String machine, String where,
                         String name, ItemStack icon) { }

    private record Notice(String kind, String subject, int count, String where) { }
}
