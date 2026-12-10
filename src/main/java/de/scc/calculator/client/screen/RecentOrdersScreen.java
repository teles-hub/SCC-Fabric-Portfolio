package de.scc.calculator.client.screen;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.client.RecentOrdersClient;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * "Recently ordered" window, ported from SCC 1.6.5
 * {@code client.screen.RecentOrdersScreen}.
 *
 * <p>The layout, the 22 px rows, the 10-row counter, the hover tooltip, the
 * right-click forget, the dev hooks and the parent reorder on click are
 * unchanged.</p>
 */
public class RecentOrdersScreen extends SccPanelScreen {
    private static final int ROW = 22;
    private static final int HEAD = 24;
    private static final int FOOT = 34;
    private final SccNetworkTerminalScreen<?> parent;
    private final List<SccButton> buttons = new ArrayList<>();
    private int listX;
    private int listY;
    private int listW;
    private int listH;

    public RecentOrdersScreen(SccNetworkTerminalScreen<?> parent) {
        super(Component.translatable("scc.gui.recent.title"));
        this.parent = parent;
    }

    public static void open(SccNetworkTerminalScreen<?> parent) {
        RecentOrdersClient.request();
        Minecraft.getInstance().setScreen(new RecentOrdersScreen(parent));
    }

    @Override
    protected void sccInit() {
        this.panelW = Math.min(this.width - 16, 240);
        this.panelH = Math.min(this.height - 16, 284);
        this.left = (this.width - this.panelW) / 2;
        this.top = (this.height - this.panelH) / 2;
        this.listX = this.left + 6;
        this.listY = this.top + 24 + 2;
        this.listW = this.panelW - 12;
        this.listH = this.panelH - 24 - 34 - 2;
        this.buttons.clear();
        this.buttons.add(
                new SccButton(Component.translatable("gui.done").getString(), this::onClose)
                        .bounds(this.left + this.panelW - 68, this.top + this.panelH - 20, 60, 16));
    }

    private static List<RecentOrdersClient.Line> lines() {
        return RecentOrdersClient.lines();
    }

    private int rowAt(double mouseX, double mouseY) {
        if (mouseX < this.listX || mouseX >= this.listX + this.listW
                || mouseY < this.listY || mouseY >= this.listY + this.listH) {
            return -1;
        }
        int row = (int) ((mouseY - this.listY) / 22.0);
        return row >= 0 && row < lines().size() ? row : -1;
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
        SccGui.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 20);
        graphics.drawString(this.font, Component.translatable("scc.gui.recent.title").getString(),
                this.left + 8, this.top + 7, SccGui.ACCENT, false);
        String counter = lines().size() + " / 10";
        graphics.drawString(this.font, counter,
                this.left + this.panelW - 8 - this.font.width(counter), this.top + 7, SccGui.MUTED, false);
        SccGui.inset(graphics, this.listX, this.listY - 2, this.listW, this.listH + 4);
        List<RecentOrdersClient.Line> rows = lines();
        if (rows.isEmpty()) {
            int y = this.listY + 8;
            for (FormattedCharSequence line : this.font.split(
                    Component.translatable("scc.gui.recent.empty"), this.listW - 16)) {
                graphics.drawString(this.font, line, this.listX + 8, y, SccGui.MUTED, false);
                y += 10;
            }
        }

        int hovered = this.rowAt(mouseX, mouseY);
        graphics.enableScissor(this.listX, this.listY, this.listX + this.listW, this.listY + this.listH);
        for (int index = 0; index < rows.size(); index++) {
            int rowY = this.listY + index * 22;
            if (rowY > this.listY + this.listH) {
                break;
            }

            RecentOrdersClient.Line line = rows.get(index);
            if (index == hovered) {
                graphics.fill(this.listX + 1, rowY, this.listX + this.listW - 1, rowY + 22, SccGui.ROW_HOVER);
            }

            graphics.renderItem(line.item().display(), this.listX + 4, rowY + 3);
            String amount = "×" + SccGui.num(line.amount());
            int amountWidth = this.font.width(amount);
            graphics.drawString(this.font, amount,
                    this.listX + this.listW - 6 - amountWidth, rowY + 7, SccGui.ACCENT, false);
            SccGui.clipped(graphics, this.font, line.item().display().getHoverName().getString(),
                    this.listX + 24, rowY + 7, this.listW - 24 - amountWidth - 12, SccGui.TEXT);
        }

        graphics.disableScissor();
        int helpY = this.top + this.panelH - 34 + 5;
        for (FormattedCharSequence line : this.font.split(
                Component.translatable("scc.gui.recent.help"), this.panelW - 84)) {
            if (helpY > this.top + this.panelH - 12) {
                break;
            }

            graphics.drawString(this.font, line, this.left + 8, helpY, SccGui.MUTED, false);
            helpY += 10;
        }

        SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
        if (hovered >= 0) {
            RecentOrdersClient.Line line = rows.get(hovered);
            List<Component> tip = new ArrayList<>(4);
            tip.add(line.item().display().getHoverName());
            tip.add(Component.translatable("scc.gui.recent.amount", SccGui.num(line.amount()))
                    .withStyle(ChatFormatting.AQUA));
            tip.add(Component.translatable("scc.gui.recent.shift").withStyle(ChatFormatting.GRAY));
            tip.add(Component.translatable("scc.gui.terminal.recent.remove").withStyle(ChatFormatting.DARK_GRAY));
            SccGui.tooltip(graphics, this.font, tip, mouseX, mouseY);
        }
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton widget : this.buttons) {
            if (widget.click(mouseX, mouseY)) {
                return true;
            }
        }

        int row = this.rowAt(mouseX, mouseY);
        if (row >= 0) {
            RecentOrdersClient.Line line = lines().get(row);
            SccButton.clickSound();
            if (button == 1) {
                RecentOrdersClient.forget(line.item());
            } else {
                this.pick(line, hasShiftDown());
            }
            return true;
        }
        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    /**
     * Returns to the terminal that opened this window and reopens the order.
     *
     * <p>The original also called {@code NetworkTerminalScreen.reorder(item, amount, shift)}
     * right after restoring the parent (original {@code RecentOrdersScreen.java:157}):
     * a plain click refilled the order dialog with the remembered amount and Shift
     * placed the order again immediately. The port's
     * {@link SccNetworkTerminalScreen#reorder} keeps both branches.</p>
     */
    private void pick(RecentOrdersClient.Line line, boolean shift) {
        Minecraft.getInstance().setScreen(this.parent);
        this.parent.reorder(line.item(), line.amount(), shift);
        SuperCoolCalculator.LOGGER.info("[ui] recent orders: {} x{} {}", new Object[]{
                line.item().display().getHoverName().getString(), line.amount(),
                shift ? "ordered again" : "opened in the order window"});
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    public static void dev(String command) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof RecentOrdersScreen screen) {
            String[] parts = command.split(",");
            int row = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            switch (parts[0]) {
                case "row" -> {
                    if (row < lines().size()) {
                        screen.pick(lines().get(row), false);
                    }
                }
                case "shiftrow" -> {
                    if (row < lines().size()) {
                        screen.pick(lines().get(row), true);
                    }
                }
                default -> {
                    StringBuilder text = new StringBuilder();
                    for (RecentOrdersClient.Line line : lines()) {
                        text.append(line.item().display().getHoverName().getString())
                                .append(" x").append(line.amount()).append(" | ");
                    }
                    SuperCoolCalculator.LOGGER.info("[ui] recent log: {}", text);
                }
            }
        } else {
            StringBuilder text = new StringBuilder();
            for (RecentOrdersClient.Line line : RecentOrdersClient.lines()) {
                text.append(line.item().display().getHoverName().getString())
                        .append(" x").append(line.amount()).append(" | ");
            }
            SuperCoolCalculator.LOGGER.info("[ui] recent {}: window not open, list = {}", command, text);
        }
    }
}
